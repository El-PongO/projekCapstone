'use strict';
require('dotenv').config();
const { Op } = require('sequelize');
const db = require('../config/database');
const { FollowUpTask, Meeting, Notification, Invoice, Payment, Project, ProjectMilestone, User } = require('../models');
const { notify, push, initFirebase } = require('../services/notify');
const { dateWib } = require('../utils/common');
const { invoiceState } = require('../services/capstoneFinance');

// Jalankan per hari lewat Windows Task Scheduler / cron: npm run remind.
async function run() {
  await db.authenticate();
  initFirebase();
  const now = new Date();
  const next = new Date(now.getTime() + 24 * 3600000);
  const since = new Date(now.getTime() - 24 * 3600000);
  let sent = 0;
  async function sendOnce(userId, title, message, type = 'system') {
    const existing = await Notification.findOne({ where: { user_id: userId, title, message, created_at: { [Op.gte]: since } } });
    if (existing) return false;
    await notify(userId, title, message, type);
    await push(userId, title, message);
    sent++;
    return true;
  }
  const tasks = await FollowUpTask.findAll({ where: { status: 'pending', due_at: { [Op.between]: [now, next] } } });
  for (const t of tasks) {
    await sendOnce(t.agent_id, 'Pengingat Follow Up', `Follow-up #${t.id}: ${t.title} (jadwal ${new Date(t.due_at).toISOString()})`);
  }
  const meetings = await Meeting.findAll({ where: { status: 'scheduled', meeting_at: { [Op.between]: [now, next] } } });
  for (const m of meetings) {
    await sendOnce(m.agent_id, 'Pengingat Meeting', `Meeting #${m.id}: ${m.meeting_title} (jadwal ${new Date(m.meeting_at).toISOString()})`);
  }
  // Tagihan jatuh tempo: dihitung dari tanggal WIB (DATEONLY), bukan status UI.
  const noticeDays = Math.max(0, Math.min(30, Number.parseInt(process.env.INVOICE_REMINDER_DAYS || '3', 10) || 0));
  const today = dateWib(now);
  const milestoneDeadline = dateWib(new Date(now.getTime() + 3 * 86400000));
  const milestones = await ProjectMilestone.findAll({
    where: { status: { [Op.in]: ['pending','in_progress'] }, due_date: { [Op.lte]: milestoneDeadline } }
  });
  if (milestones.length) {
    const milestoneProjects = await Project.findAll({
      where: { id: { [Op.in]: milestones.map(x => x.project_id) } }, attributes: ['id','agent_id','project_code','status','execution_stage']
    });
    const projectById = new Map(milestoneProjects.map(project => [Number(project.id), project]));
    const owners = await User.findAll({ where: { id: { [Op.in]: milestoneProjects.map(x => x.agent_id) }, is_active: true }, attributes: ['id'] });
    const activeOwners = new Set(owners.map(x => Number(x.id)));
    for (const milestone of milestones) {
      const project = projectById.get(Number(milestone.project_id));
      if (!project || !activeOwners.has(Number(project.agent_id)) ||
          ['cancelled','no_deal'].includes(project.status) || project.execution_stage === 'completed') continue;
      const title = milestone.due_date < today ? 'Milestone Lewat Jatuh Tempo' : 'Pengingat Deadline Milestone';
      await sendOnce(project.agent_id, title, `Proyek ${project.project_code}: ${milestone.title} (jatuh tempo ${milestone.due_date})`);
    }
  }
  const [invoices, admins] = await Promise.all([
    Invoice.findAll({ where: { status: { [Op.in]: ['unpaid','partial'] } } }),
    User.findAll({ where: { role: 'admin', is_active: true }, attributes: ['id'] })
  ]);
  if (invoices.length) {
    const [payments, projects] = await Promise.all([
      Payment.findAll({ where: { invoice_id: { [Op.in]: invoices.map(x => x.id) } }, attributes: ['invoice_id','amount_paid'] }),
      Project.findAll({ where: { id: { [Op.in]: invoices.map(x => x.project_id) } }, attributes: ['id','agent_id'] })
    ]);
    const activeOwners = await User.findAll({ where: { id: { [Op.in]: projects.map(x => x.agent_id) }, is_active: true }, attributes: ['id'] });
    const activeOwnerIds = new Set(activeOwners.map(x => Number(x.id)));
    const projectOwners = new Map(projects.map(x => [Number(x.id), Number(x.agent_id)]));
    const paidByInvoice = new Map();
    for (const p of payments) paidByInvoice.set(Number(p.invoice_id), (paidByInvoice.get(Number(p.invoice_id)) || 0) + Number(p.amount_paid || 0));
    for (const invoice of invoices) {
      const state = invoiceState(invoice, today, paidByInvoice.get(Number(invoice.id)) || 0, noticeDays);
      if (state.state !== 'overdue' && state.state !== 'due_soon') continue;
      const title = state.state === 'overdue' ? 'Invoice Lewat Jatuh Tempo' : 'Invoice Mendekati Jatuh Tempo';
      const message = `Invoice ${invoice.invoice_number} (proyek #${invoice.project_id}), jatuh tempo ${state.dueDate}, sisa tagihan ${state.remaining.toFixed(2)}`;
      const recipients = new Set(admins.map(admin => Number(admin.id)));
      const ownerId = projectOwners.get(Number(invoice.project_id));
      if (activeOwnerIds.has(ownerId)) recipients.add(ownerId);
      for (const recipientId of recipients) await sendOnce(recipientId, title, message);
    }
  }
  console.log(`Pengingat baru: ${sent}`);
}
if (require.main === module) run().catch(e => { console.error('Reminder gagal:', e); process.exitCode = 1; }).finally(() => db.close());
module.exports = { run };
