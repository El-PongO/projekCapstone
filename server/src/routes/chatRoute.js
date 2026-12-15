const express = require('express');
const { QueryTypes } = require('sequelize');
const db = require('../config/database');
const { auth } = require('../middleware/auth');
const { fail, wrap } = require('../utils/common');

const router = express.Router();
const PAGE_SIZE = 50;
const MAX_ID = 18446744073709551615n;
const select = (sql, replacements, transaction) =>
  db.query(sql, { replacements, transaction, type: QueryTypes.SELECT });

function positiveId(value) {
  if ((typeof value !== 'string' && typeof value !== 'number') ||
      (typeof value === 'number' && !Number.isSafeInteger(value)) ||
      !/^[1-9]\d{0,19}$/.test(String(value)) || BigInt(value) > MAX_ID) {
    throw fail(400, 'ID tidak valid');
  }
  return String(value);
}

function exactObject(value, key) {
  if (!value || typeof value !== 'object' || Array.isArray(value) ||
      Object.keys(value).length !== 1 || !Object.hasOwn(value, key)) {
    throw fail(400, 'Payload tidak valid');
  }
}

function cursor(value) { return value === '0' ? 0 : value; }
function message(row) {
  return { id: row.id, senderId: row.senderId, body: row.body, createdAt: row.createdAt };
}

// Lock current account and hierarchy rows until the operation commits.
async function authorize(me, other, transaction) {
  const users = await select(`SELECT CAST(id AS CHAR) AS id, role, is_active FROM users
    WHERE id IN (CAST(:me AS UNSIGNED), CAST(:other AS UNSIGNED))
    ORDER BY id FOR UPDATE`, { me, other }, transaction);
  const self = users.find(user => user.id === me);
  const peer = users.find(user => user.id === other);
  if (!self || !self.is_active) throw fail(401, 'Akun tidak aktif atau tidak ditemukan');
  if (!peer || !peer.is_active || me === other) throw fail(404, 'Kontak tidak ditemukan');
  if ((self.role === 'admin' && peer.role === 'upline') ||
      (self.role === 'upline' && peer.role === 'admin')) return;
  if (!((self.role === 'upline' && peer.role === 'downline') ||
        (self.role === 'downline' && peer.role === 'upline'))) {
    throw fail(404, 'Kontak tidak ditemukan');
  }
  const upline = self.role === 'upline' ? me : other;
  const downline = self.role === 'downline' ? me : other;
  const hierarchy = await select(`SELECT id FROM agent_hierarchies
    WHERE upline_id = CAST(:upline AS UNSIGNED) AND downline_id = CAST(:downline AS UNSIGNED)
      AND depth = 1 FOR UPDATE`, { upline, downline }, transaction);
  if (!hierarchy.length) throw fail(404, 'Kontak tidak ditemukan');
}

function pair(me, other) {
  return BigInt(me) < BigInt(other) ? { low: me, high: other } : { low: other, high: me };
}

async function conversation(me, other, transaction, create) {
  const ids = pair(me, other);
  if (create) {
    await db.query(`INSERT INTO chat_conversations (user_low_id, user_high_id)
      VALUES (CAST(:low AS UNSIGNED), CAST(:high AS UNSIGNED))
      ON DUPLICATE KEY UPDATE id = id`, { replacements: ids, transaction });
  }
  const rows = await select(`SELECT CAST(id AS CHAR) AS id,
    CAST(low_read_message_id AS CHAR) AS lowCursor, CAST(high_read_message_id AS CHAR) AS highCursor
    FROM chat_conversations WHERE user_low_id = CAST(:low AS UNSIGNED)
    AND user_high_id = CAST(:high AS UNSIGNED) FOR UPDATE`, ids, transaction);
  return rows[0] || null;
}

function currentCursor(chat, me, other) {
  if (!chat) return 0;
  return cursor(BigInt(me) < BigInt(other) ? chat.lowCursor : chat.highCursor);
}

function partnerCursor(chat, me, other) {
  if (!chat) return 0;
  return cursor(BigInt(me) < BigInt(other) ? chat.highCursor : chat.lowCursor);
}

router.use(auth);

router.get('/contacts', wrap(async (req, res) => {
  const me = positiveId(req.user.id);
  const rows = await select(`SELECT CAST(u.id AS CHAR) AS userId, u.name, u.role,
    (SELECT CAST(COUNT(*) AS CHAR) FROM chat_messages m WHERE m.conversation_id = c.id
      AND m.sender_id <> me.id AND m.id > IF(me.id = c.user_low_id, c.low_read_message_id, c.high_read_message_id)) AS unreadCount,
    (SELECT m.body FROM chat_messages m WHERE m.conversation_id = c.id ORDER BY m.id DESC LIMIT 1) AS lastMessage,
    (SELECT m.created_at FROM chat_messages m WHERE m.conversation_id = c.id ORDER BY m.id DESC LIMIT 1) AS lastMessageAt
    FROM users me JOIN users u ON u.id <> me.id AND u.is_active = 1
    LEFT JOIN chat_conversations c ON c.user_low_id = LEAST(me.id, u.id) AND c.user_high_id = GREATEST(me.id, u.id)
    WHERE me.id = CAST(:me AS UNSIGNED) AND me.is_active = 1 AND (
      (me.role = 'admin' AND u.role = 'upline') OR
      (me.role = 'upline' AND u.role = 'admin') OR
      (me.role = 'upline' AND u.role = 'downline' AND EXISTS
        (SELECT 1 FROM agent_hierarchies h WHERE h.upline_id = me.id AND h.downline_id = u.id AND h.depth = 1)) OR
      (me.role = 'downline' AND u.role = 'upline' AND EXISTS
        (SELECT 1 FROM agent_hierarchies h WHERE h.upline_id = u.id AND h.downline_id = me.id AND h.depth = 1))
    ) ORDER BY u.name, u.id`, { me });
  res.json({ contacts: rows.map(row => ({ ...row,
    unreadCount: BigInt(row.unreadCount) <= BigInt(Number.MAX_SAFE_INTEGER)
      ? Number(row.unreadCount) : row.unreadCount })) });
}));

router.get('/contacts/:userId/messages', wrap(async (req, res) => {
  if (Object.keys(req.query).some(key => key !== 'beforeId')) throw fail(400, 'Query tidak valid');
  const me = positiveId(req.user.id), other = positiveId(req.params.userId);
  const before = req.query.beforeId === undefined ? null : positiveId(req.query.beforeId);
  const result = await db.transaction(async transaction => {
    await authorize(me, other, transaction);
    const chat = await conversation(me, other, transaction, false);
    if (!chat) return { messages: [], lastReadMessageId: 0, partnerLastReadMessageId: 0, hasMore: false };
    const rows = await select(`SELECT CAST(id AS CHAR) AS id, CAST(sender_id AS CHAR) AS senderId, body, created_at AS createdAt
      FROM chat_messages WHERE conversation_id = CAST(:chat AS UNSIGNED)
      ${before ? 'AND id < CAST(:before AS UNSIGNED)' : ''}
      ORDER BY id DESC LIMIT ${PAGE_SIZE + 1}`, { chat: chat.id, before }, transaction);
    return { messages: rows.slice(0, PAGE_SIZE).map(message),
      lastReadMessageId: currentCursor(chat, me, other),
      partnerLastReadMessageId: partnerCursor(chat, me, other),
      hasMore: rows.length > PAGE_SIZE };
  });
  res.json(result);
}));

router.post('/contacts/:userId/messages', wrap(async (req, res) => {
  exactObject(req.body, 'body');
  if (typeof req.body.body !== 'string' || !req.body.body.trim() ||
      [...req.body.body].length > 4000) throw fail(400, 'Pesan harus berisi 1-4000 karakter');
  const me = positiveId(req.user.id), other = positiveId(req.params.userId);
  const result = await db.transaction(async transaction => {
    await authorize(me, other, transaction);
    const chat = await conversation(me, other, transaction, true);
    await db.query(`INSERT INTO chat_messages (conversation_id, sender_id, body)
      VALUES (CAST(:chat AS UNSIGNED), CAST(:me AS UNSIGNED), :body)`,
    { replacements: { chat: chat.id, me, body: req.body.body }, transaction });
    const rows = await select(`SELECT CAST(id AS CHAR) AS id, CAST(sender_id AS CHAR) AS senderId, body, created_at AS createdAt
      FROM chat_messages WHERE id = LAST_INSERT_ID()`, {}, transaction);
    return message(rows[0]);
  });
  res.status(201).json(result);
}));

router.post('/contacts/:userId/read', wrap(async (req, res) => {
  exactObject(req.body, 'throughMessageId');
  const through = positiveId(req.body.throughMessageId);
  const me = positiveId(req.user.id), other = positiveId(req.params.userId);
  const lastReadMessageId = await db.transaction(async transaction => {
    await authorize(me, other, transaction);
    const chat = await conversation(me, other, transaction, false);
    if (!chat) throw fail(404, 'Pesan tidak ditemukan');
    const rows = await select(`SELECT id FROM chat_messages WHERE conversation_id = CAST(:chat AS UNSIGNED)
      AND id = CAST(:through AS UNSIGNED)`, { chat: chat.id, through }, transaction);
    if (!rows.length) throw fail(404, 'Pesan tidak ditemukan');
    const column = BigInt(me) < BigInt(other) ? 'low_read_message_id' : 'high_read_message_id';
    await db.query(`UPDATE chat_conversations SET ${column} = GREATEST(${column}, CAST(:through AS UNSIGNED))
      WHERE id = CAST(:chat AS UNSIGNED)`, { replacements: { through, chat: chat.id }, transaction });
    const old = currentCursor(chat, me, other);
    return BigInt(old) > BigInt(through) ? old : through;
  });
  res.json({ lastReadMessageId });
}));

module.exports = router;
