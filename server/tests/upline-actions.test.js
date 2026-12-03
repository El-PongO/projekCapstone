'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const express=require('express');
const {Op}=require('sequelize');
const cache=(name,exports)=>{
 const path=require.resolve(name);
 require.cache[path]={id:path,filename:path,loaded:true,exports};
};
const notices=[];
const payouts=[];
const project={id:10,agent_id:3,project_code:'PRJ-10'};
const commission={id:9,agent_id:3,project_id:10,payout_status:'pending',planned_payout_date:null,
 update:async values=>Object.assign(commission,values),
 toJSON(){return {id:this.id,agent_id:this.agent_id,project_id:this.project_id,payout_status:this.payout_status,planned_payout_date:this.planned_payout_date};}};
const users=[{id:1,role:'admin',is_active:true,agent_code:'ADM-001'},{id:2,role:'upline',is_active:true,agent_code:'UPL-001'},
 {id:3,role:'downline',is_active:true,agent_code:'DNL-001'},{id:4,role:'upline',is_active:true,agent_code:'UPL-002'}];
const models={
 User:{findByPk:async id=>users.find(u=>u.id===Number(id)),findAll:async()=>[users[0]]},
 AgentHierarchy:{findOne:async({where})=>Number(where.upline_id)===2&&Number(where.downline_id)===3?{upline_id:2,downline_id:3}:null},
 Project:{findByPk:async()=>project},
 Commission:{findByPk:async id=>Number(id)===9?commission:null,findAll:async({where})=>{
  if(where.agent_id&&typeof where.agent_id==='number'&&where.agent_id!==3)return [];
  if(where.agent_id&&where.agent_id[Op.in]&&!where.agent_id[Op.in].includes(3))return [];
  return [commission];
 }},
 CommissionPayout:{
  findAll:async()=>payouts,
  create:async values=>{payouts.push(values);return values;}
 }
};
cache('../src/models',models);
cache('../src/config/database',{transaction:async fn=>fn({LOCK:{UPDATE:'UPDATE'}})});
cache('../src/middleware/auth',{
 auth:(req,res,next)=>{req.user=users.find(u=>u.id===Number(req.headers['x-user-id']||2));next();},
 roles:(...allowed)=>(req,res,next)=>allowed.includes(req.user.role)?next():res.status(403).json({error:'forbidden'})
});
cache('../src/services/access',{
 findProject:async(user,id)=>{if(Number(id)!==10||user.id===4){const e=new Error('not found');e.status=404;throw e;}return project;},
 projectScope:async()=>({}),children:async()=>[3],publicProject:()=>({})
});
cache('../src/services/notify',{
 notify:async(...args)=>notices.push(args),push:async()=>true
});
const app=express();app.use(express.json());
app.use('/upline',require('../src/routes/uplineRoute'));
app.use('/commissions',require('../src/routes/financeRoute').commissions);
app.use('/commission-payouts',require('../src/routes/financeRoute').payouts);
app.use((error,req,res,next)=>res.status(error.status||500).json({error:error.message}));
let server,base;
test.before(async()=>{server=await new Promise(resolve=>{const s=app.listen(0,'127.0.0.1',()=>resolve(s));});base=`http://127.0.0.1:${server.address().port}`;});
test.after(async()=>new Promise(resolve=>server.close(resolve)));
const request=(path,method,body,user=2)=>fetch(base+path,{method,headers:{'Content-Type':'application/json','x-user-id':String(user)},body:body===undefined?undefined:JSON.stringify(body)});

test('only assigned upline can send a written report to admin',async()=>{
 notices.length=0;
 assert.equal((await request('/upline/downlines/3/reports','POST',{message:'Issue'},4)).status,404);
 assert.equal((await request('/upline/downlines/3/reports','POST',{message:' '},2)).status,400);
 assert.equal((await request('/upline/downlines/3/reports','POST',{message:'Missed follow-up'},2)).status,201);
 assert.equal(notices.length,1);assert.equal(notices[0][0],1);
 assert.match(notices[0][2],/UPL-001.*DNL-001.*Missed follow-up/);
});

test('commission plan can only be set by assigned upline and does not pay it',async()=>{
 notices.length=0;payouts.length=0;commission.payout_status='pending';commission.planned_payout_date=null;
 assert.equal((await request('/commissions/9/planned-date','PATCH',{plannedDate:'2026-12-10'},4)).status,403);
 assert.equal((await request('/commissions/9/planned-date','PATCH',{plannedDate:'2026-12-10'},3)).status,403);
 assert.equal((await request('/commissions/9/planned-date','PATCH',{plannedDate:'2026-12-10'},1)).status,403);
 assert.equal((await request('/commissions/9/planned-date','PATCH',{plannedDate:'not-a-date'},2)).status,400);
 assert.equal((await request('/commissions/9/planned-date','PATCH',{plannedDate:'2026-12-10'},2)).status,200);
 assert.equal(commission.planned_payout_date,'2026-12-10');
 assert.equal(commission.payout_status,'pending');
 assert.equal(payouts.length,0);
 assert.deepEqual(notices.map(x=>x[0]),[3,1]);
 const list=await (await request('/commissions?projectId=10','GET',undefined,2)).json();
 assert.equal(list[0].canSchedule,true);
 assert.equal(list[0].planned_payout_date,'2026-12-10');
 const own=await (await request('/commissions?projectId=10','GET',undefined,3)).json();
 assert.equal(own[0].planned_payout_date,'2026-12-10');
 assert.equal(own[0].canSchedule,false);
 const admin=await (await request('/commissions','GET',undefined,1)).json();
 assert.equal(admin[0].planned_payout_date,'2026-12-10');
 assert.equal(admin[0].canSchedule,false);
 assert.equal((await request('/commissions?projectId=10','GET',undefined,4)).status,404);
 assert.deepEqual(await (await request('/commissions','GET',undefined,4)).json(),[]);
 commission.payout_status='paid';
 assert.equal((await (await request('/commissions?projectId=10','GET',undefined,2)).json())[0].canSchedule,false);
 assert.equal((await request('/commissions/9/planned-date','PATCH',{plannedDate:'2026-12-11'},2)).status,409);
});

test('only admin records a commission payout',async()=>{
 payouts.length=0;commission.payout_status='approved';commission.total_commission_amount=100;
 const body={commissionId:9,amountPaid:100,payoutDate:'2026-12-10',paymentMethod:'bank'};
 assert.equal((await request('/commission-payouts','POST',body,2)).status,403);
 assert.equal((await request('/commission-payouts','POST',body,3)).status,403);
 assert.equal(payouts.length,0);
 assert.equal((await request('/commission-payouts','POST',body,1)).status,201);
 assert.equal(payouts.length,1);
 assert.equal(commission.payout_status,'paid');
 assert.equal(commission.planned_payout_date,'2026-12-10');
});

test('commission pages retain scoping and use a stable order',async()=>{
 const original=models.Commission.findAll;
 const calls=[];
 const rows=Array.from({length:101},(_,i)=>({
  toJSON:()=>({id:101-i,agent_id:3,project_id:10,planned_payout_date:'2026-12-10'}),
  agent_id:3,payout_status:'pending'
 }));
 models.Commission.findAll=async options=>{
  calls.push(options);
  return rows.slice(options.offset,options.offset+options.limit);
 };
 try {
  const first=await (await request('/commissions?limit=26&offset=0','GET',undefined,1)).json();
  const next=await (await request('/commissions?limit=26&offset=25','GET',undefined,1)).json();
  assert.equal(first.length,26);
  assert.equal(next[0].id,first[25].id);
  assert.deepEqual(calls[0].order,[['created_at','DESC'],['id','DESC']]);
  assert.equal(calls[1].offset,25);
  await request('/commissions?projectId=10&limit=26&offset=25','GET',undefined,2);
  assert.equal(calls[2].where.project_id,10);
  assert.deepEqual(calls[2].where.agent_id[Op.in],[2,3]);
  await request('/commissions?projectId=10&limit=26&offset=25','GET',undefined,3);
  assert.equal(calls[3].where.agent_id,3);
  assert.equal((await request('/commissions?projectId=10&limit=26&offset=25','GET',undefined,4)).status,404);
  assert.equal(calls.length,4);
 } finally { models.Commission.findAll=original; }
});

test('commission status filter is applied before pagination',async()=>{
 const original=models.Commission.findAll;
 let options;
 models.Commission.findAll=async query=>{options=query;return [];};
 try {
  const response=await request('/commissions?status=approved&limit=26&offset=25','GET',undefined,1);
  assert.equal(response.status,200);
  assert.equal(options.where.payout_status,'approved');
  assert.equal(options.limit,26);
  assert.equal(options.offset,25);
  assert.equal((await request('/commissions?status=invalid','GET',undefined,1)).status,400);
 } finally {models.Commission.findAll=original;}
});
