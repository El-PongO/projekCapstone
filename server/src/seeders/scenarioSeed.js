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
 const cases = [];
 let num = 1;

 const projectStates = [
  { status: 'follow_up', stages: ['negotiation', 'proposal_sent'] },
  { status: 'no_deal', stages: ['negotiation', 'proposal_sent'] },
  { status: 'cancelled', stages: ['negotiation', 'proposal_sent', 'app_creation'] },
  { status: 'deal', stages: ['app_creation', 'implementation', 'completed'] }
 ];

 const invoiceStates = [
  { type: 'full', statuses: ['unpaid', 'partial', 'paid'] },
  { type: 'dp', statuses: ['unpaid', 'partial', 'paid'] },
  { type: 'termin', statuses: ['unpaid', 'partial', 'paid'] },
  { type: 'final', statuses: ['unpaid', 'partial', 'paid'] }
 ];

 // 1. Projects without invoices (follow_up, no_deal, cancelled)
 for (const p of projectStates) {
  if (p.status !== 'deal') {
   for (const stage of p.stages) {
    cases.push({
     number: num++,
     status: p.status,
     stage: stage,
     hasInvoice: false,
     amount: 5000000 + (num * 1000000),
     invoiceDate: shiftDate(today, -30),
     dueDate: shiftDate(today, 10)
    });
   }
  }
 }

 // 2. Projects with Deal and Invoices (Comprehensive Matrix)
 const dealState = projectStates.find(x => x.status === 'deal');
 for (const stage of dealState.stages) {
  for (const inv of invoiceStates) {
   for (const invStatus of inv.statuses) {
    cases.push({
     number: num++,
     status: 'deal',
     stage: stage,
     hasInvoice: true,
     invoiceType: inv.type,
     invoiceStatus: invStatus,
     amount: 10000000 + (num * 1000000),
     invoiceDate: shiftDate(today, invStatus === 'unpaid' ? -5 : -40),
     dueDate: shiftDate(today, invStatus === 'unpaid' ? 10 : -10)
    });
   }
  }
 }

 return cases;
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

 const generatedScenarios = scenarios(today);
 console.log(`Generating ${generatedScenarios.length} comprehensive test scenarios...`);

 await database.transaction(async transaction => {
  for (const entry of generatedScenarios) {
   const suffix = String(entry.number).padStart(3, '0');
   const owner = entry.number % 2 ? upline : downline;
   const [project, created] = await Project.findOrCreate({
    where:{project_code:`PRJ-SCEN-${suffix}`},
    defaults:{agent_id:owner.id, client_id:client.id, client_name:client.client_name,
     client_phone:client.phone_number || null, client_email:client.email || null,
     status:entry.status, execution_stage:entry.stage,
     deal_date:entry.status === 'deal' ? entry.invoiceDate : null, deal_value:entry.amount,
     cancel_reason:entry.status === 'cancelled' ? 'Contoh pembatalan demo matrix' : null},
    transaction
   });
   if (!created) continue;

   await ProjectItem.create({project_id:project.id, item_id:item.id, quantity:1, price:entry.amount}, {transaction});

   if (entry.status !== 'deal' || !entry.hasInvoice) continue;

   const rate = owner.agent_type === 'internal' ? 0 : Number(owner.rate_value_percent);
   if (!Number.isFinite(rate) || rate < 0 || rate > 100)
    throw new Error(`Rate agen demo tidak valid: ${owner.agent_code}`);

   // Commission is paid when invoice is paid, otherwise pending/approved
   const commissionStatus = entry.invoiceStatus === 'paid' ? 'paid' : (entry.invoiceStatus === 'partial' ? 'approved' : 'pending');
   await Commission.create({project_id:project.id, agent_id:owner.id, agent_type:owner.agent_type,
    commission_rate_percent:rate, total_commission_amount:round(entry.amount * rate / 100), payout_status:commissionStatus}, {transaction});

   const [invoice, invoiceCreated] = await Invoice.findOrCreate({
    where:{invoice_number:`INV-SCEN-${suffix}`},
    defaults:{project_id:project.id, created_by:admin.id, invoice_type:entry.invoiceType, total_amount:entry.amount,
     invoice_date:entry.invoiceDate, due_date:entry.dueDate,
     status:entry.invoiceStatus,
     notes:`Data demo matrix: ${entry.invoiceType} - ${entry.invoiceStatus}`}, transaction
   });

   if (!invoiceCreated) throw new Error(`Nomor invoice demo sudah digunakan: INV-SCEN-${suffix}`);

   if (entry.invoiceStatus === 'partial' || entry.invoiceStatus === 'paid') {
    const [, paymentCreated] = await Payment.findOrCreate({
     where:{payment_receipt_no:`PAY-SCEN-${suffix}`},
     defaults:{project_id:project.id, invoice_id:invoice.id,
      amount_paid:entry.invoiceStatus === 'paid' ? entry.amount : entry.amount / 2,
      payment_date:entry.invoiceDate, payment_method:'transfer', payment_status:entry.invoiceStatus,
      due_date:entry.dueDate}, transaction
    });
    if (!paymentCreated) throw new Error(`Nomor pembayaran demo sudah digunakan: PAY-SCEN-${suffix}`);
   }
  }
 });
}

if (require.main === module) seedScenarios()
 .then(() => console.log('Data demo matrix skenario berhasil dibuat.'))
 .catch(error => { console.error('Seed matrix gagal:', error.message); process.exitCode = 1; })
 .finally(() => db.close());
module.exports = {scenarios, seedScenarios};
