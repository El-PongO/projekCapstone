'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const {Sequelize} = require('sequelize');

test('isolated MySQL migrations, receipt review, payments and scenario seed', {
 skip:process.env.INVOICE_MYSQL_INTEGRATION !== '1' && 'set INVOICE_MYSQL_INTEGRATION=1 to create an isolated test database'
}, async () => {
 require('dotenv').config();
 const name = `integra_receipt_test_${crypto.randomBytes(8).toString('hex')}`;
 const admin = new Sequelize(process.env.DB_NAME || 'integra_agency_db', process.env.DB_USER || 'root', process.env.DB_PASS || '', {
  host:process.env.DB_HOST || '127.0.0.1', port:Number(process.env.DB_PORT || 3306), dialect:'mysql', logging:false
 });
 let db, server, created = false;
 const uploaded = [];
 try {
  await admin.query(`CREATE DATABASE \`${name}\``);
  created = true;
  process.env.DB_NAME = name;
  process.env.JWT_SECRET = 'isolated-receipt-test-secret-32-characters';
  db = require('../src/config/database');
  const models = require('../src/models');
  const freshSchema = fs.readFileSync(path.join(__dirname, '..', 'integradb.sql'), 'utf8');
  for (const table of ['users','categories','clients','items','projects','project_items','invoices','payments','commissions']) {
   const definition = freshSchema.match(new RegExp(`CREATE TABLE \`${table}\` \\([\\s\\S]*?\\) ENGINE=InnoDB[^;]*;`));
   assert.ok(definition, `Missing fresh-install table ${table}`);
   await db.query(definition[0]);
  }
  for (const migrationName of ['upgrade_project_installment_requests.sql','upgrade_installment_receipts.sql']) {
   const migration = fs.readFileSync(path.join(__dirname, '..', 'db', migrationName), 'utf8');
   const sql = migration.split(/\r?\n/).filter(line => !line.trimStart().startsWith('--')).join('\n');
   for (const statement of sql.split(';').filter(s => s.trim())) {
    const table = statement.match(/CREATE TABLE IF NOT EXISTS (\w+)/i)[1];
    const fresh = freshSchema.match(new RegExp(`CREATE TABLE IF NOT EXISTS ${table} \\([\\s\\S]*?\\) ENGINE=InnoDB[^;]*;`));
    assert.ok(fresh, `Missing fresh-install table ${table}`);
    const normalize = value => value.replace(/;\s*$/, '').replace(/\s+/g, ' ').trim();
    assert.equal(normalize(fresh[0]), normalize(statement), `Fresh schema differs for ${table}`);
    await db.query(statement);
   }
  }
  const [adminUser, owner, other] = await Promise.all([
   models.User.create({agent_code:'ADM-001', name:'Admin', email:'admin@example.invalid', password:'not-a-login', role:'admin', agent_type:'internal', rate_value_percent:0, is_active:true}),
   models.User.create({agent_code:'UPL-001', name:'Upline', email:'upline@example.invalid', password:'not-a-login', role:'upline', agent_type:'external', rate_value_percent:5, is_active:true}),
   models.User.create({agent_code:'DNL-001', name:'Downline', email:'downline@example.invalid', password:'not-a-login', role:'downline', agent_type:'external', rate_value_percent:10, is_active:true})
  ]);
  const category = await models.Category.create({category_name:'Demo'});
  await models.Client.create({client_code:'CL-001', client_name:'Demo', created_by:owner.id});
  await models.Item.create({item_code:'ITM-001', item_name:'Website', category_id:category.id});
  const project = await models.Project.create({project_code:'PRJ-RECEIPT-TEST', agent_id:owner.id,
   client_name:'Demo', status:'deal', execution_stage:'implementation', deal_value:'1000.00'});
  const invoice = await models.Invoice.create({invoice_number:'INV-RECEIPT-TEST', project_id:project.id,
   created_by:adminUser.id, invoice_type:'termin', total_amount:'1000.00',
   invoice_date:'2026-01-01', due_date:'2026-02-01', status:'unpaid'});
  const plan = await models.ProjectInstallmentRequest.create({project_id:project.id, requested_by:owner.id,
   months:2, first_due_date:'2026-02-01', total_amount:'2000.00', status:'approved'});
  await models.ProjectInstallmentTerm.create({request_id:plan.id, invoice_id:invoice.id,
   installment_number:1, due_date:'2026-02-01', amount:'1000.00'});
  const notifyPath = require.resolve('../src/services/notify');
  require.cache[notifyPath] = {id:notifyPath, filename:notifyPath, loaded:true, exports:{notify:async () => {}, push:async () => {}}};
  const express = require('express'), jwt = require('jsonwebtoken'), app = express();
  app.use(express.json());
  app.use('/installments', require('../src/routes/projectInstallmentRoute'));
  app.use('/payments', require('../src/routes/financeRoute').payments);
  app.use((error, req, res, next) => res.status(error.name === 'MulterError' ? 400 : error.status || 500).json({error:error.message}));
  server = await new Promise(resolve => {const s = app.listen(0, '127.0.0.1', () => resolve(s));});
  const base = `http://127.0.0.1:${server.address().port}`;
  const headers = user => ({Authorization:`Bearer ${jwt.sign({sub:String(user.id)}, process.env.JWT_SECRET)}`});
  const upload = user => {
   const form = new FormData();
   form.append('file', new Blob(['%PDF-proof'], {type:'application/pdf'}), 'proof.pdf');
   return fetch(`${base}/installments/invoices/${invoice.id}/receipts`, {method:'POST', headers:headers(user), body:form});
  };
  assert.equal((await upload(other)).status, 404);
  const response = await upload(owner);
  assert.equal(response.status, 201, await response.clone().text());
  const receipt = await response.json();
  const persisted = await models.InstallmentReceipt.findByPk(receipt.id);
  uploaded.push(path.join(__dirname, '..', 'uploads', 'receipts', path.basename(persisted.file_path)));
  assert.equal(Number(persisted.invoice_id), Number(invoice.id));
  assert.equal((await models.Payment.count({where:{invoice_id:invoice.id}})), 0);
  for (const user of [owner, adminUser]) {
   const download = await fetch(`${base}/installments/receipts/${receipt.id}/download`, {headers:headers(user)});
   assert.equal(download.status, 200);
   assert.equal(await download.text(), '%PDF-proof');
  }
  assert.equal((await fetch(`${base}/installments/receipts/${receipt.id}/download`, {headers:headers(other)})).status, 404);
  const planResponse = await fetch(`${base}/installments/projects/${project.id}`, {headers:headers(adminUser)});
  assert.equal(planResponse.status, 200);
  assert.equal((await planResponse.json()).installments[0].receipts[0].id, receipt.id);
  const pay = user => fetch(`${base}/payments`, {method:'POST',
   headers:{...headers(user), 'content-type':'application/json'},
   body:JSON.stringify({invoiceId:Number(invoice.id), amountPaid:1000, paymentMethod:'transfer'})});
  assert.equal((await pay(owner)).status, 403);
  assert.equal((await pay(adminUser)).status, 201);
  assert.equal((await invoice.reload()).status, 'paid');
  assert.equal((await upload(owner)).status, 409);

  const {seedScenarios} = require('../src/seeders/scenarioSeed');
  await seedScenarios({database:db, tables:models, today:'2026-12-10', environment:'test'});
  await seedScenarios({database:db, tables:models, today:'2027-01-10', environment:'test'});
  const {Op} = require('sequelize');
  const seeded = await models.Project.findAll({where:{project_code:{[Op.like]:'PRJ-SCENARIO-%'}}});
  assert.equal(seeded.length, 20);
  const bills = await models.Invoice.findAll({where:{invoice_number:{[Op.like]:'INV-SCENARIO-%'}}});
  assert.equal(bills.length, 12);
  assert.deepEqual(bills.reduce((result, bill) => {
   result[bill.status] = (result[bill.status] || 0) + 1;
   return result;
  }, {}), {unpaid:6, partial:3, paid:3});
  assert.equal(await models.Payment.count({where:{payment_receipt_no:{[Op.like]:'PAY-SCENARIO-%'}}}), 6);
 } finally {
  if (server) await new Promise(resolve => server.close(resolve));
  for (const file of uploaded) fs.rmSync(file, {force:true});
  if (db) await db.close();
  if (created) await admin.query(`DROP DATABASE \`${name}\``);
  await admin.close();
 }
});
