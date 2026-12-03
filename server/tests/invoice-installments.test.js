'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const express=require('express');
const {schedule,cents}=require('../src/services/installments');

test('schedule uses exact cents and anchored monthly dates including leap years',()=>{
 assert.deepEqual(schedule(4,10001n,'2024-01-31').map(x=>[x.due_date,x.amount]),[
  ['2024-01-31','25.01'],['2024-02-29','25.00'],['2024-03-31','25.00'],['2024-04-30','25.00']
 ]);
 assert.equal(schedule(2,2n,'2025-01-31')[1].due_date,'2025-02-28');
 assert.equal(schedule(121,121n,'2026-01-01').length,121);
 for(const months of [0,1,-1,1.5,'3',10001,Number.MAX_SAFE_INTEGER+1])
  assert.throws(()=>schedule(months,100000n,'2026-01-31'),/Jumlah bulan/);
 assert.throws(()=>schedule(3,2n,'2026-01-31'),/tidak boleh nol/);
 assert.throws(()=>schedule(2,2n,'9999-12-01'),/rentang/);
 assert.throws(()=>cents('0.001'),/desimal/);
});

const cache=(name,exports)=>{
 const path=require.resolve(name);
 require.cache[path]={id:path,filename:path,loaded:true,exports};
};
const invoices=new Map([
 [1,{id:1,project_id:10,total_amount:'100.01',due_date:'2024-01-31',status:'partial'}],
 [2,{id:2,project_id:10,total_amount:'1.00',due_date:'2026-01-31',status:'unpaid'}],
 [3,{id:3,project_id:10,total_amount:'10.00',due_date:'2026-01-31',status:'unpaid'}]
]);
for(const invoice of invoices.values())invoice.update=async values=>Object.assign(invoice,values);
const payments=[{id:1,invoice_id:1,amount_paid:'10.00',payment_date:'2024-01-01'}];
const plans=[],installments=[];
let nextPayment=2,nextPlan=1,nextInstallment=1,queue=Promise.resolve();
cache('../src/config/database',{transaction:async fn=>{
 let release;const prior=queue;queue=new Promise(resolve=>{release=resolve;});
 await prior;try{return await fn({LOCK:{UPDATE:'UPDATE'}});}finally{release();}
}});
cache('../src/models',{
 Invoice:{findByPk:async id=>invoices.get(id)||null},
 Payment:{
  findAll:async ({where})=>payments.filter(x=>x.invoice_id===where.invoice_id),
  create:async values=>{const row={id:nextPayment++,...values};payments.push(row);return row;}
 },
 InstallmentPlan:{
  findOne:async ({where})=>plans.find(x=>x.invoice_id===where.invoice_id)||null,
  create:async values=>{const row={id:nextPlan++,...values};plans.push(row);return row;}
 },
 Installment:{
  bulkCreate:async rows=>{for(const row of rows)installments.push({id:nextInstallment++,...row});},
  findAll:async ({where})=>installments.filter(x=>x.installment_plan_id===where.installment_plan_id)
 }
});
cache('../src/middleware/auth',{
 auth:(req,res,next)=>{req.user={id:1,role:req.get('x-role')||'admin'};next();},
 roles:role=>(req,res,next)=>req.user.role===role?next():res.status(403).json({error:'Forbidden'})
});
cache('../src/services/access',{findProject:async()=>({id:10})});
cache('../src/services/notify',{});
const routes=require('../src/routes/financeRoute');
const app=express();app.use(express.json());app.use('/invoices',routes.invoices);app.use('/payments',routes.payments);
app.use((error,req,res,next)=>res.status(error.status||500).json({error:error.message}));
let server,base;
test.before(async()=>{server=await new Promise(resolve=>{const s=app.listen(0,'127.0.0.1',()=>resolve(s));});base=`http://127.0.0.1:${server.address().port}`;});
test.after(async()=>new Promise(resolve=>server.close(resolve)));
const post=(path,body,role='admin')=>fetch(`${base}${path}`,{method:'POST',headers:{'content-type':'application/json','x-role':role},body:JSON.stringify(body)});
const get=async id=>{const response=await fetch(`${base}/invoices/${id}`);assert.equal(response.status,200);return response.json();};
const pay=(id,value)=>post('/payments',{invoiceId:id,amountPaid:value,paymentMethod:'Transfer Bank'});

test('partially paid invoice schedules remainder and allocates new receipts in order',async()=>{
 assert.equal((await get(1)).installmentPlan,null);
 assert.equal((await post('/invoices/1/installment-plan',{months:3},'upline')).status,403);
 const response=await post('/invoices/1/installment-plan',{months:3});
 assert.equal(response.status,201);
 const plan=await response.json();
 assert.deepEqual(Object.keys(plan).sort(),['id','installments','months']);
 assert.equal(plan.id,1);assert.equal(plan.months,3);
 assert.deepEqual(Object.keys(plan.installments[0]).sort(),['amount','due_date','id','installment_number','paid_amount','status']);
 assert.deepEqual(plan.installments.map(x=>[x.amount,x.paid_amount,x.status,x.due_date]),[
  ['30.01','0.00','unpaid','2024-01-31'],['30.00','0.00','unpaid','2024-02-29'],['30.00','0.00','unpaid','2024-03-31']
 ]);
 assert.equal((await post('/invoices/1/installment-plan',{months:3})).status,409);
 assert.equal((await pay(1,35.02)).status,201);
 let result=await get(1);
 assert.equal(result.paidAmount,45.02);
 assert.deepEqual(result.installmentPlan.installments.map(x=>[x.paid_amount,x.status]),[
  ['30.01','paid'],['5.01','partial'],['0.00','unpaid']
 ]);
 assert.equal((await pay(1,54.99)).status,201);
 result=await get(1);
 assert.equal(result.invoice.status,'paid');
 assert.deepEqual(result.installmentPlan.installments.map(x=>[x.paid_amount,x.status]),[
  ['30.01','paid'],['30.00','paid'],['30.00','paid']
 ]);
 assert.equal((await pay(1,0.01)).status,409);
});

test('concurrent requests serialize plan creation and receipts',async()=>{
 const create=()=>post('/invoices/2/installment-plan',{months:2});
 assert.deepEqual((await Promise.all([create(),create()])).map(x=>x.status).sort(),[201,409]);
 assert.deepEqual((await Promise.all([pay(2,0.75),pay(2,0.75)])).map(x=>x.status).sort(),[201,409]);
 let result=await get(2);
 assert.deepEqual(result.installmentPlan.installments.map(x=>[x.paid_amount,x.status]),[['0.50','paid'],['0.25','partial']]);
 assert.equal((await pay(2,0.25)).status,201);
 result=await get(2);
 assert.deepEqual(result.installmentPlan.installments.map(x=>x.status),['paid','paid']);
});

test('validation rejects invalid months, zero installments, excessive precision and paid invoices',async()=>{
 for(const months of [0,1,-1,1.5,'2',10001,1001])
  assert.equal((await post('/invoices/3/installment-plan',{months})).status,400);
 assert.equal(plans.some(plan=>plan.invoice_id===3),false);
 assert.equal((await pay(3,0.001)).status,400);
 assert.equal((await pay(3,10)).status,201);
 assert.equal((await post('/invoices/3/installment-plan',{months:2})).status,409);
 assert.equal((await post('/invoices/999/installment-plan',{months:2})).status,404);
});
