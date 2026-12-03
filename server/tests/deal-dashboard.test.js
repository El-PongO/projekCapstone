'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const express=require('express');
const {Op}=require('sequelize');
const cache=(name,exports)=>{
 const path=require.resolve(name);
 require.cache[path]={id:path,filename:path,loaded:true,exports};
};
const projects=[
 {id:10,agent_id:2,client_name:'Trans Nusa',status:'follow_up',execution_stage:'negotiation',deal_value:100},
 {id:11,agent_id:3,client_name:'Private client',status:'deal',execution_stage:'implementation',deal_value:200},
 {id:12,agent_id:3,client_name:'Finished',status:'deal',execution_stage:'completed',deal_value:300}
];
let pending=[{project_id:10}];
cache('../src/models',{
 Project:{findAll:async({where})=>{
  const ids=where.agent_id?.[Op.in]||[where.agent_id];
  return projects.filter(p=>ids.map(Number).includes(p.agent_id));
 }},
 ProjectApproval:{findAll:async()=>pending},
 Commission:{findAll:async()=>[]},FollowUpTask:{findAll:async()=>[]},
 AgentHierarchy:{findOne:async()=>({upline_id:2})},
 User:{findByPk:async()=>({agent_code:'UPL-1',name:'Upline'}),findAll:async()=>[{id:3,agent_code:'DNL-1'}]},
 ProjectActivityLog:{findAll:async()=>[]}
});
cache('../src/config/database',{});
cache('../src/middleware/auth',{
 auth:(req,res,next)=>{req.user={id:Number(req.headers['x-user-id']),role:req.headers['x-user-role'],agent_code:'TEST'};next();},
 roles:(...allowed)=>(req,res,next)=>allowed.includes(req.user.role)?next():res.sendStatus(403)
});
cache('../src/services/access',{
 children:async()=>[3],
 publicProject:(p,user,code)=>({id:p.id,clientName:p.agent_id===user.id?p.client_name:`Proyek ${code}`,dealValue:p.deal_value})
});
cache('../src/services/notify',{});
const app=express();
app.use('/upline',require('../src/routes/uplineRoute'));
app.use('/downline',require('../src/routes/downlineRoute'));
app.use((err,req,res,next)=>res.status(err.status||500).json({error:err.message}));
let server,base;
test.before(async()=>{server=await new Promise(resolve=>{const s=app.listen(0,'127.0.0.1',()=>resolve(s));});base=`http://127.0.0.1:${server.address().port}`;});
test.after(async()=>new Promise(resolve=>server.close(resolve)));
const dashboard=async(role,id)=>{
 const res=await fetch(`${base}/${role}/dashboard`,{headers:{'x-user-id':String(id),'x-user-role':role}});
 assert.equal(res.status,200);return res.json();
};

test('upline sees pending and approved team deals without exposing downline client',async()=>{
 const data=await dashboard('upline',2);
 assert.deepEqual(data.activeDeals.map(d=>[d.id,d.status,d.approvalPending,d.canManage]),[
  [10,'follow_up',true,true],[11,'deal',false,false]
 ]);
 assert.equal(data.activeDeals[0].clientName,'Trans Nusa');
 assert.equal(data.activeDeals[1].clientName,'Proyek DNL-1');
});

test('approval updates dashboard and completed projects leave active list',async()=>{
 projects[0].status='deal';projects[0].execution_stage='implementation';pending=[];
 try {
  const data=await dashboard('upline',2);
  assert.equal(data.activeDeals[0].status,'deal');
  assert.equal(data.activeDeals[0].approvalPending,false);
  const downline=await dashboard('downline',3);
  assert.deepEqual(downline.activeDeals.map(d=>[d.id,d.status,d.clientName]),[[11,'deal','Private client']]);
 } finally {projects[0].status='follow_up';projects[0].execution_stage='negotiation';pending=[{project_id:10}];}
});

test('downline sees its own pending request and approved status',async()=>{
 projects[1].status='follow_up';projects[1].execution_stage='negotiation';pending=[{project_id:11}];
 try {
  let data=await dashboard('downline',3);
  assert.equal(data.activeDeals[0].approvalPending,true);
  assert.equal(data.activeDeals[0].clientName,'Private client');
  projects[1].status='deal';pending=[];
  data=await dashboard('downline',3);
  assert.equal(data.activeDeals[0].status,'deal');
  assert.equal(data.activeDeals[0].approvalPending,false);
 } finally {projects[1].status='deal';projects[1].execution_stage='implementation';pending=[{project_id:10}];}
});
