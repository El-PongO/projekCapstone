'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const express=require('express');
const {assertLetterheadOnEveryPage,pageContents,pageText}=require('./pdf-assertions');
const cache=(name,exports)=>{
 const path=require.resolve(name);
 require.cache[path]={id:path,filename:path,loaded:true,exports};
};
const invoice={id:5,invoice_number:'INV-5',project_id:9,total_amount:1000,invoice_date:'2026-01-01'};
cache('../src/models',{
 Invoice:{findByPk:async()=>invoice},
 Payment:{findAll:async()=>[{amount_paid:400}]},
 Project:{findByPk:async()=>({project_code:'PRJ-9',client_name:'PT Contoh'})}
});
cache('../src/config/database',{});
cache('../src/middleware/auth',{auth:(req,res,next)=>{req.user={id:1,role:'admin'};next();},roles:()=> (req,res,next)=>next()});
cache('../src/services/access',{});
cache('../src/services/notify',{});
const app=express();
app.use('/invoices',require('../src/routes/financeRoute').invoices);
app.use((error,req,res,next)=>res.status(error.status||500).json({error:error.message}));
let server,base;
test.before(async()=>{server=await new Promise(resolve=>{const s=app.listen(0,'127.0.0.1',()=>resolve(s));});base=`http://127.0.0.1:${server.address().port}`;});
test.after(async()=>new Promise(resolve=>server.close(resolve)));

test('installment agreement returns a PDF for the remaining balance',async()=>{
 const response=await fetch(`${base}/invoices/5/installment-agreement?installments=3&firstDueDate=2026-02-01`);
 assert.equal(response.status,200);
 assert.equal(response.headers.get('content-type'),'application/pdf');
 const bytes=Buffer.from(await response.arrayBuffer());
 assert.equal(bytes.subarray(0,4).toString(),'%PDF');
 assert.equal(assertLetterheadOnEveryPage(bytes),1);
});

test('long installment agreements repeat the letterhead on every page',async()=>{
 const original=invoice.invoice_number;
 invoice.invoice_number='INV-'+('LONG '.repeat(400));
 try{
  const response=await fetch(`${base}/invoices/5/installment-agreement?installments=12&firstDueDate=2026-02-01`);
  assert.equal(response.status,200);
  const bytes=Buffer.from(await response.arrayBuffer());
  assert.ok(assertLetterheadOnEveryPage(bytes)>1);
  const text=pageContents(bytes).map(pageText).join('');
  assert.ok(text.includes('2027-01-01'));
  assert.ok(text.includes('Authorized signatory'));
  assert.ok(text.includes('Remaining balance'));
 }finally{invoice.invoice_number=original;}
});

test('installment agreement validates installment count and due date',async()=>{
 assert.equal((await fetch(`${base}/invoices/5/installment-agreement?installments=1&firstDueDate=2026-02-01`)).status,400);
 assert.equal((await fetch(`${base}/invoices/5/installment-agreement?installments=3&firstDueDate=bad`)).status,400);
});
