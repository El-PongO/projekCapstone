'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const express=require('express');
const cache=(name,exports)=>{
 const path=require.resolve(name);
 require.cache[path]={id:path,filename:path,loaded:true,exports};
};
const project={id:10,status:'follow_up',deal_value:100,project_code:'PRJ-10'};
const approvals=[],notices=[];
cache('../src/models',{
 Project:{findByPk:async()=>project},
 ProjectApproval:{
  count:async()=>approvals.filter(a=>a.status==='pending').length,
  create:async data=>{const row={id:approvals.length+1,...data};approvals.push(row);return row;}
 },
 User:{findAll:async()=>[{id:1}]},
 DealRateOffer:{destroy:async()=>{}}
});
cache('../src/config/database',{transaction:async fn=>fn({LOCK:{UPDATE:'UPDATE'}})});
cache('../src/middleware/auth',{
 auth:(req,res,next)=>{req.user={id:3,role:'downline'};next();},
 roles:()=>(req,res,next)=>next()
});
cache('../src/services/access',{findProject:async()=>project});
cache('../src/services/activity',{});
cache('../src/services/commission',{});
cache('../src/services/notify',{notify:async(...args)=>notices.push(args),push:async()=>{}});
const app=express();app.use(express.json());app.use('/approvals',require('../src/routes/approvalRoute'));
app.use((err,req,res,next)=>res.status(err.status||500).json({error:err.message}));
let server,base;
test.before(async()=>{server=await new Promise(resolve=>{const s=app.listen(0,'127.0.0.1',()=>resolve(s));});base=`http://127.0.0.1:${server.address().port}/approvals`;});
test.after(async()=>new Promise(resolve=>server.close(resolve)));
const submit=()=>fetch(`${base}/projects/10/request`,{method:'POST'});
test('duplicate pending and approved requests do not create extra admin notifications',async()=>{
 assert.equal((await submit()).status,201);
 assert.equal((await submit()).status,409);
 assert.equal(approvals.length,1);
 assert.equal(notices.length,1);
 project.status='deal';approvals[0].status='approved';
 assert.equal((await submit()).status,409);
 assert.equal(approvals.length,1);
 assert.equal(notices.length,1);
});
