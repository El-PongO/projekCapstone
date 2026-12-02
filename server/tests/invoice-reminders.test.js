'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const cache=(name,exports)=>{
 const path=require.resolve(name);
 require.cache[path]={id:path,filename:path,loaded:true,exports};
};
const sent=[];
let milestones=[];
const invoice={id:1,project_id:10,invoice_number:'INV-1',total_amount:100,due_date:'2020-01-01',status:'partial'};
cache('../src/config/database',{authenticate:async()=>{}});
cache('../src/models',{
 FollowUpTask:{findAll:async()=>[]},Meeting:{findAll:async()=>[]},
 ProjectMilestone:{findAll:async()=>milestones},
 Notification:{findOne:async()=>null},
 Invoice:{findAll:async()=>[invoice]},
 Payment:{findAll:async()=>[{invoice_id:1,amount_paid:40}]},
 Project:{findAll:async()=>[{id:10,agent_id:3,project_code:'PRJ-10',status:'deal',execution_stage:'implementation'}]},
 User:{findAll:async({where})=>where.role==='admin'?[{id:1},{id:2}]:[{id:3}]}
});
cache('../src/services/notify',{
 initFirebase:()=>{},notify:async(userId,title,message)=>sent.push({userId,title,message}),push:async()=>true
});
const {run}=require('../src/jobs/reminders');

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
