'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const express = require('express');

function cache(name, exports) {
 const filename = require.resolve(name);
 require.cache[filename] = {id:filename, filename, loaded:true, exports};
}

const receipts = [];
const project = {id:9, agent_id:2, project_code:'PRJ-9'};
const invoice = {id:5, invoice_number:'INV-5', status:'unpaid'};
let failInsert = false;
cache('../src/config/database', {
 transaction: async fn => fn({LOCK:{UPDATE:'UPDATE'}})
});
cache('../src/models', {
 User:{findAll:async () => [{id:1}]},
 Project:{findByPk:async id => Number(id) === 9 ? project : null},
 Invoice:{findByPk:async id => Number(id) === 5 ? invoice : null},
 ProjectInstallmentRequest:{findByPk:async () => ({id:7, project_id:9, months:2})},
 ProjectInstallmentTerm:{findOne:async ({where}) => Number(where.invoice_id) === 5 ? {invoice_id:5, request_id:7, installment_number:1} : null},
 InstallmentReceipt:{
  create:async values => {
   if (failInsert) throw new Error('insertion failed');
   const row = {id:receipts.length + 1, created_at:new Date(), ...values};
   receipts.push(row);
   return row;
  },
  findByPk:async id => receipts.find(row => row.id === Number(id))
 }
});
cache('../src/middleware/auth', {
 auth:(req,res,next) => {
  const actor = req.get('x-test-actor');
  if (!actor) return res.status(401).json({error:'Token diperlukan'});
  req.user = actor === 'admin' ? {id:1, role:'admin'} : {id:Number(actor), role:'downline'};
  next();
 },
 roles:() => (req,res,next) => next()
});
cache('../src/services/notify', {notify:async () => {}, push:async () => {}});

const app = express();
app.use('/api/project-installments', require('../src/routes/projectInstallmentRoute'));
app.use((err, req, res, next) => res.status(err.name === 'MulterError' ? 400 : err.status || 500).json({error:err.message}));
let server, base;
const uploadDir = path.resolve(__dirname, '../uploads/receipts');
const files = () => new Set(fs.readdirSync(uploadDir));
function upload(actor, content, type = 'application/pdf') {
 const form = new FormData();
 form.append('file', new Blob([content], {type}), 'proof.pdf');
 return fetch(`${base}/invoices/5/receipts`, {method:'POST', headers:{'x-test-actor':actor}, body:form});
}
test.before(async () => {
 server = await new Promise(resolve => { const s = app.listen(0, '127.0.0.1', () => resolve(s)); });
 base = `http://127.0.0.1:${server.address().port}/api/project-installments`;
});
test.after(async () => {
 await new Promise(resolve => server.close(resolve));
 for (const receipt of receipts) fs.rmSync(path.join(uploadDir, path.basename(receipt.file_path)), {force:true});
});

test('owner uploads and owner/admin download; another agent cannot read or upload', async () => {
 let response = await upload('2', '%PDF-example');
 assert.equal(response.status, 201);
 const receipt = await response.json();
 assert.equal(receipts[0].invoice_id, 5);
 assert.equal(invoice.status, 'unpaid');
 for (const actor of ['2', 'admin']) {
  response = await fetch(`${base}/receipts/${receipt.id}/download`, {headers:{'x-test-actor':actor}});
  assert.equal(response.status, 200);
  assert.equal(await response.text(), '%PDF-example');
 }
 assert.equal((await fetch(`${base}/receipts/${receipt.id}/download`, {headers:{'x-test-actor':'3'}})).status, 404);
 assert.equal((await upload('3', '%PDF-other')).status, 404);
 assert.equal((await fetch(`${base}/receipts/${receipt.id}/download`)).status, 401);
});

test('rejects invalid files, oversized files, paid invoices and persistence errors without leaving files', async () => {
 const before = files();
 assert.equal((await upload('2', 'not a pdf')).status, 400);
 assert.equal((await upload('2', 'text', 'text/plain')).status, 400);
 assert.equal((await upload('2', Buffer.alloc(5 * 1024 * 1024 + 1), 'application/pdf')).status, 400);
 invoice.status = 'paid';
 assert.equal((await upload('2', '%PDF-paid')).status, 409);
 invoice.status = 'unpaid';
 failInsert = true;
 assert.equal((await upload('2', '%PDF-error')).status, 500);
 failInsert = false;
 assert.deepEqual(files(), before);
});
