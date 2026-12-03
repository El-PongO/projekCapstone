'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const cache=(name,exports)=>{
 const path=require.resolve(name);
 require.cache[path]={id:path,filename:path,loaded:true,exports};
};
const sent=[];
let milestones=[];
let plans=[],installments=[],payments=[{invoice_id:1,amount_paid:40}];
const invoice={id:1,project_id:10,invoice_number:'INV-1',total_amount:100,due_date:'2020-01-01',status:'partial'};
cache('../src/config/database',{authenticate:async()=>{},transaction:async (options,fn)=>fn({})});
cache('../src/models',{
 FollowUpTask:{findAll:async()=>[]},Meeting:{findAll:async()=>[]},
 ProjectMilestone:{findAll:async()=>milestones},
 Notification:{findOne:async()=>null},
 Invoice:{findAll:async()=>[invoice]},
 Payment:{findAll:async()=>payments},
 InstallmentPlan:{findAll:async()=>plans},
 Installment:{findAll:async()=>installments},
 Project:{findAll:async()=>[{id:10,agent_id:3,project_code:'PRJ-10',status:'deal',execution_stage:'implementation'}]},
 User:{findAll:async({where})=>where.role==='admin'?[{id:1},{id:2}]:[{id:3}]}
});
cache('../src/services/notify',{
 initFirebase:()=>{},notify:async(userId,title,message)=>sent.push({userId,title,message}),push:async()=>true
});
const {run}=require('../src/jobs/reminders');
const {invoiceState}=require('../src/services/capstoneFinance');

test('overdue partial invoice alerts each admin and the active project owner with the balance',async()=>{
 sent.length=0;milestones=[];
 await run();
 assert.deepEqual(sent.map(x=>x.userId),[1,2,3]);
 assert.ok(sent.every(x=>x.title==='Invoice Lewat Jatuh Tempo' && x.message.includes('sisa tagihan 60.00')));
});

test('unfinished overdue milestones remind the active project owner',async()=>{
 sent.length=0;
 milestones=[{id:7,project_id:10,title:'Review design',due_date:'2020-01-01',status:'pending'}];
 await run();
 const reminders=sent.filter(x=>x.title==='Milestone Lewat Jatuh Tempo');
 assert.equal(reminders.length,1);assert.equal(reminders[0].userId,3);
 assert.match(reminders[0].message,/PRJ-10.*Review design/);
});

test('installment reminders use earliest unpaid date and only amounts already overdue',async()=>{
 sent.length=0;milestones=[];
 plans=[{id:1,invoice_id:1,paid_before_plan:'10.00'}];
 installments=[
  {id:1,installment_plan_id:1,installment_number:1,due_date:'2020-01-01',amount:'30.00'},
  {id:2,installment_plan_id:1,installment_number:2,due_date:'2020-02-01',amount:'30.00'},
  {id:3,installment_plan_id:1,installment_number:3,due_date:'9999-12-01',amount:'30.00'}
 ];
 payments=[{invoice_id:1,amount_paid:'50.00'}];
 await run();
 assert.equal(sent.length,3);
 assert.ok(sent.every(x=>x.title==='Invoice Lewat Jatuh Tempo'&&x.message.includes('2020-02-01')&&x.message.includes('sisa cicilan jatuh tempo 20.00')));
 payments=[{invoice_id:1,amount_paid:'70.00'}];sent.length=0;
 await run();
 assert.equal(sent.length,0);
 plans=[];installments=[];payments=[{invoice_id:1,amount_paid:40}];
});

test('installment reminder distinguishes upcoming, due today and partially overdue amounts',()=>{
 const plan={id:1,paid_before_plan:'10.00'};
 const rows=[
  {id:1,installment_number:1,due_date:'2024-01-31',amount:'30.00'},
  {id:2,installment_number:2,due_date:'2024-02-29',amount:'30.00'},
  {id:3,installment_number:3,due_date:'2024-03-31',amount:'30.00'}
 ];
 let state=invoiceState(invoice,'2024-02-25','40.00',3,plan,rows);
 assert.equal(state.state,'ongoing');
 state=invoiceState(invoice,'2024-02-26','40.00',3,plan,rows);
 assert.equal(state.state,'due_soon');assert.equal(state.remaining,30);
 state=invoiceState(invoice,'2024-02-29','55.00',3,plan,rows);
 assert.equal(state.state,'due_soon');assert.equal(state.remaining,15);
 state=invoiceState(invoice,'2024-03-01','55.00',3,plan,rows);
 assert.equal(state.state,'overdue');assert.equal(state.remaining,15);assert.equal(state.dueDate,'2024-02-29');
 state=invoiceState(invoice,'2024-03-01','100.00',3,plan,rows);
 assert.equal(state.state,'paid');
});
