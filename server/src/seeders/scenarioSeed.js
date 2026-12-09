'use strict';
require('dotenv').config();
const db = require('../config/database');
const models = require('../models');
const {dateWib, round} = require('../utils/common');

function shiftDate(today, days) {
 const value = new Date(`${today}T00:00:00Z`);
 value.setUTCDate(value.getUTCDate() + days);
 return value.toISOString().slice(0, 10);
}

function scenarios(today) {
 return Array.from({length:20}, (_, index) => {
  const number = index + 1;
  const status = number <= 12 ? 'deal' : number <= 16 ? 'follow_up' : number <= 18 ? 'no_deal' : 'cancelled';
  const payment = status === 'deal' ? ['overdue', 'upcoming', 'partial', 'paid'][(number - 1) % 4] : null;
  return {
   number, status, payment,
   amount: 8000000 + number * 1250000,
   invoiceDate: shiftDate(today, -60),
   dueDate: shiftDate(today, payment === 'overdue' ? -15 : payment === 'partial' ? -5 : payment === 'paid' ? -10 : 20)
  };
 });
}

async function seedScenarios({database = db, tables = models, today = dateWib(), environment = process.env.NODE_ENV} = {}) {
 if (environment === 'production') throw new Error('Seeder dilarang di production');
 const {User, Client, Item, Project, ProjectItem, Invoice, Payment, Commission} = tables;
 await database.authenticate();
 const [admin, upline, downline, client, item] = await Promise.all([
  User.findOne({where:{agent_code:'ADM-001'}}),
  User.findOne({where:{agent_code:'UPL-001'}}),
  User.findOne({where:{agent_code:'DNL-001'}}),
  Client.findOne({where:{client_code:'CL-001'}}),
  Item.findOne({where:{item_code:'ITM-001'}})
 ]);
 if (!admin || !upline || !downline || !client || !item)
  throw new Error('Jalankan npm run seed terlebih dahulu untuk membuat data demo dasar');
 await database.transaction(async transaction => {
  for (const entry of scenarios(today)) {
   const suffix = String(entry.number).padStart(3, '0');
   const owner = entry.number % 2 ? upline : downline;
   const [project, created] = await Project.findOrCreate({
    where:{project_code:`PRJ-SCENARIO-${suffix}`},
    defaults:{agent_id:owner.id, client_id:client.id, client_name:client.client_name,
     client_phone:client.phone_number || null, client_email:client.email || null,
     status:entry.status, execution_stage:entry.status === 'deal' ? 'implementation' : 'negotiation',
     deal_date:entry.status === 'deal' ? entry.invoiceDate : null, deal_value:entry.amount,
     cancel_reason:entry.status === 'cancelled' ? 'Contoh pembatalan demo' : null},
    transaction
   });
   if (!created) continue;
   await ProjectItem.create({project_id:project.id, item_id:item.id, quantity:1, price:entry.amount}, {transaction});
   if (entry.status !== 'deal') continue;
   const rate = owner.agent_type === 'internal' ? 0 : Number(owner.rate_value_percent);
   if (!Number.isFinite(rate) || rate < 0 || rate > 100)
    throw new Error(`Rate agen demo tidak valid: ${owner.agent_code}`);
   await Commission.create({project_id:project.id, agent_id:owner.id, agent_type:owner.agent_type,
    commission_rate_percent:rate, total_commission_amount:round(entry.amount * rate / 100), payout_status:'pending'}, {transaction});
   const [invoice, invoiceCreated] = await Invoice.findOrCreate({
    where:{invoice_number:`INV-SCENARIO-${suffix}`},
    defaults:{project_id:project.id, created_by:admin.id, invoice_type:'full', total_amount:entry.amount,
     invoice_date:entry.invoiceDate, due_date:entry.dueDate,
     status:entry.payment === 'partial' ? 'partial' : entry.payment === 'paid' ? 'paid' : 'unpaid',
     notes:'Data demo skenario'}, transaction
   });
   if (!invoiceCreated) throw new Error(`Nomor invoice demo sudah digunakan: INV-SCENARIO-${suffix}`);
   if (entry.payment === 'partial' || entry.payment === 'paid') {
    const [, paymentCreated] = await Payment.findOrCreate({
     where:{payment_receipt_no:`PAY-SCENARIO-${suffix}`},
     defaults:{project_id:project.id, invoice_id:invoice.id,
      amount_paid:entry.payment === 'paid' ? entry.amount : entry.amount / 2,
      payment_date:entry.invoiceDate, payment_method:'transfer', payment_status:entry.payment,
      due_date:entry.dueDate}, transaction
    });
    if (!paymentCreated) throw new Error(`Nomor pembayaran demo sudah digunakan: PAY-SCENARIO-${suffix}`);
   }
  }
 });
}

if (require.main === module) seedScenarios()
 .then(() => console.log('Data demo skenario dibuat; proyek yang sudah ada tidak diubah.'))
 .catch(error => { console.error('Seed skenario gagal:', error.message); process.exitCode = 1; })
 .finally(() => db.close());
module.exports = {scenarios, seedScenarios};
