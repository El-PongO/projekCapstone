'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { Sequelize } = require('sequelize');

test('chat enforces current relationships, paging and monotonic read cursors under concurrency', {
  skip: process.env.CHAT_MYSQL_INTEGRATION !== '1' && 'set CHAT_MYSQL_INTEGRATION=1 to create an isolated test database'
}, async () => {
  require('dotenv').config();
  const name = `integra_chat_test_${crypto.randomBytes(8).toString('hex')}`;
  const admin = new Sequelize(process.env.DB_NAME || 'integra_agency_db', process.env.DB_USER || 'root', process.env.DB_PASS || '', {
    host: process.env.DB_HOST || '127.0.0.1', port: Number(process.env.DB_PORT || 3306), dialect: 'mysql', logging: false
  });
  let db, server, created = false;
  try {
    await admin.query(`CREATE DATABASE \`${name}\``);
    created = true;
    process.env.DB_NAME = name;
    db = require('../src/config/database');
    await db.query(`CREATE TABLE users (
      id BIGINT UNSIGNED PRIMARY KEY, name VARCHAR(255) NOT NULL,
      role ENUM('admin','upline','downline') NOT NULL, is_active BOOLEAN NOT NULL,
      agent_code VARCHAR(20), email VARCHAR(255), password VARCHAR(255), phone_number VARCHAR(20),
      agent_type VARCHAR(20), rate_value_percent DECIMAL(5,2), fcm_token TEXT,
      deactivation_reason TEXT, created_at DATETIME, updated_at DATETIME
    ) ENGINE=InnoDB`);
    await db.query(`CREATE TABLE agent_hierarchies (
      id BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT, upline_id BIGINT UNSIGNED NOT NULL,
      downline_id BIGINT UNSIGNED NOT NULL UNIQUE, depth INT NOT NULL
    ) ENGINE=InnoDB`);
    const migration = fs.readFileSync(path.join(__dirname, '..', 'db', 'upgrade_general_chat.sql'), 'utf8');
    for (const statement of migration.split(';').filter(s => s.trim())) await db.query(statement);
    await db.query(`INSERT INTO users (id,name,role,is_active) VALUES
      (1,'Admin','admin',1),(2,'Upline','upline',1),(3,'Downline','downline',1),
      (4,'Other Upline','upline',1),(5,'Inactive','admin',0),(6,'Distant','downline',1)`);
    await db.query('INSERT INTO agent_hierarchies (upline_id,downline_id,depth) VALUES (2,3,1),(2,6,2)');
    process.env.JWT_SECRET = 'chat integration test secret at least 32 characters';
    const jwt = require('jsonwebtoken');
    const express = require('express');
    const app = express();
    app.use(express.json());
    app.use('/api/chat', require('../src/routes/chatRoute'));
    app.use((err, req, res, next) => res.status(err.status || 500).json({ error: err.message }));
    server = await new Promise(resolve => { const s = app.listen(0, '127.0.0.1', () => resolve(s)); });
    const base = `http://127.0.0.1:${server.address().port}/api/chat`;
    const request = (user, route, body) => fetch(base + route, {
      method: body === undefined ? 'GET' : 'POST',
      headers: { authorization: `Bearer ${jwt.sign({ sub: String(user) }, process.env.JWT_SECRET)}`, 'content-type': 'application/json' },
      ...(body === undefined ? {} : { body: JSON.stringify(body) })
    });
    const get = async (user, route) => { const r = await request(user, route); assert.equal(r.status, 200, await r.clone().text()); return r.json(); };
    const post = async (user, route, body) => { const r = await request(user, route, body); assert.equal(r.status, route.endsWith('/read') ? 200 : 201, await r.clone().text()); return r.json(); };
    const messages = id => `/contacts/${id}/messages`;
    const read = id => `/contacts/${id}/read`;

    assert.equal((await fetch(base + '/contacts')).status, 401);
    assert.equal((await request(5, '/contacts')).status, 401);
    assert.deepEqual((await get(1, '/contacts')).contacts.map(x => x.userId), ['4', '2']);
    assert.deepEqual((await get(3, '/contacts')).contacts.map(x => x.userId), ['2']);
    assert.deepEqual(await get(2, messages(3)), { messages: [], lastReadMessageId: 0, hasMore: false });
    for (const [user, peer] of [[1,3],[2,4],[2,6],[3,4],[1,5],[2,2]]) {
      assert.equal((await request(user, messages(peer))).status, 404);
      assert.equal((await request(user, messages(peer), { body: 'forbidden' })).status, 404);
      assert.equal((await request(user, read(peer), { throughMessageId: '1' })).status, 404);
    }
    for (const body of [{}, { body: ' ' }, { body: 'x', extra: 1 }, { body: 3 }, { body: 'a'.repeat(4001) }]) {
      assert.equal((await request(2, messages(3), body)).status, 400);
    }
    assert.equal((await request(2, messages(3)+'?beforeId=1e2')).status, 400);
    assert.equal((await request(2, read(3), { throughMessageId: 9007199254740992 })).status, 400);
    const both = await Promise.all([
      post(1, messages(4), { body: 'one' }),
      post(4, messages(1), { body: 'two' })
    ]);
    assert.equal(new Set(both.map(m => m.id)).size, 2);
    const [pairCount] = await db.query('SELECT COUNT(*) AS n FROM chat_conversations WHERE user_low_id = 1 AND user_high_id = 4');
    assert.equal(pairCount[0].n, 1);
    assert.equal((await get(1, '/contacts')).contacts.find(c => c.userId === '4').unreadCount, 1);
    await db.query('ALTER TABLE chat_messages AUTO_INCREMENT = 9007199254740993');
    const sent = await Promise.all(Array.from({ length: 55 }, (_, i) =>
      post(2, messages(3), { body: `message ${i}` })));
    assert.equal(new Set(sent.map(m => m.id)).size, 55);
    assert.ok(sent.every(m => BigInt(m.id) > 9007199254740992n && m.senderId === '2'));
    const page1 = await get(3, messages(2));
    assert.equal(page1.messages.length, 50);
    assert.equal(page1.hasMore, true);
    assert.equal(page1.lastReadMessageId, 0);
    const page2 = await get(3, `${messages(2)}?beforeId=${page1.messages[49].id}`);
    assert.equal(page2.messages.length, 5);
    assert.equal(page2.hasMore, false);
    const all = page1.messages.concat(page2.messages);
    assert.equal(new Set(all.map(m => m.id)).size, 55);
    assert.ok(all.every((m, i) => i === 0 || BigInt(all[i - 1].id) > BigInt(m.id)));
    assert.equal((await get(3, '/contacts')).contacts[0].unreadCount, 55);
    const [older, newer, incoming] = await Promise.all([
      post(3, read(2), { throughMessageId: all[20].id }),
      post(3, read(2), { throughMessageId: all[10].id }),
      post(2, messages(3), { body: 'after shown' })
    ]);
    assert.ok(BigInt(newer.lastReadMessageId) >= BigInt(all[10].id));
    assert.ok(BigInt(older.lastReadMessageId) >= BigInt(all[20].id));
    let history = await get(3, messages(2));
    assert.equal(history.lastReadMessageId, all[10].id);
    assert.ok(BigInt(incoming.id) > BigInt(history.lastReadMessageId));
    assert.equal((await get(3, '/contacts')).contacts[0].unreadCount, 11);
    assert.equal((await post(3, read(2), { throughMessageId: all[20].id })).lastReadMessageId, all[10].id);
    const adminMessage = await post(1, messages(2), { body: 'admin' });
    assert.equal((await request(3, read(2), { throughMessageId: adminMessage.id })).status, 404);
    await db.query('UPDATE agent_hierarchies SET upline_id = 4 WHERE downline_id = 3');
    assert.equal((await request(3, messages(2))).status, 404);
    assert.equal((await request(2, messages(3), { body: 'old assignment' })).status, 404);
    assert.equal((await request(3, read(2), { throughMessageId: all[10].id })).status, 404);
    assert.deepEqual((await get(3, '/contacts')).contacts.map(x => x.userId), ['4']);
    await db.query('UPDATE agent_hierarchies SET upline_id = 2 WHERE downline_id = 3');
    history = await get(3, messages(2));
    assert.equal(history.lastReadMessageId, all[10].id);
    await db.query('UPDATE users SET is_active = 0 WHERE id = 2');
    assert.equal((await request(3, messages(2))).status, 404);
    assert.deepEqual((await get(3, '/contacts')).contacts, []);
  } finally {
    if (server) await new Promise(resolve => server.close(resolve));
    if (db) await db.close();
    if (created) await admin.query(`DROP DATABASE \`${name}\``);
    await admin.close();
  }
});
