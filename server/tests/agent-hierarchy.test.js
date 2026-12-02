'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const express=require('express');
const jwt=require('jsonwebtoken');
const {Op}=require('sequelize');

process.env.JWT_SECRET='agent-hierarchy-test-secret-long-enough';
const users=[
 {id:1,role:'admin',is_active:true},
 {id:2,role:'upline',is_active:true},
 {id:3,role:'upline',is_active:true},
 {id:4,role:'downline',is_active:true},
 {id:5,role:'downline',is_active:true},
 {id:6,role:'downline',is_active:false},
 {id:7,role:'upline',is_active:false}
].map(u=>({...u,name:`Agent ${u.id}`,agent_code:`AG-${u.id}`,password:'secret',fcm_token:'secret'}));
let relations;
let failInsert=false;
let lockedUplines=0;
let queue=Promise.resolve();
const match=(row,where={})=>Object.entries(where).every(([key,value])=>
 value&&typeof value==='object'&&value[Op.in]?value[Op.in].includes(row[key]):row[key]===value);
const database={
 transaction(options,callback){
  const fn=typeof options==='function'?options:callback;
  const work=queue.then(async()=>{
   const snapshot=relations.map(r=>({...r}));
   try{return await fn({LOCK:{UPDATE:'UPDATE'}});}
   catch(error){relations=snapshot;throw error;}
  });
  queue=work.catch(()=>{});
  return work;
 }
};
const User={
 findByPk:async userId=>users.find(u=>u.id===Number(userId))||null,
 create:async values=>{
  const user={...values,id:users.length+1};
  users.push(user);
  return user;
 },
 findAll:async options=>{
  if(options.where.role==='upline'&&options.lock==='UPDATE')lockedUplines++;
  const rows=users.filter(u=>match(u,options.where)).sort((a,b)=>a.id-b.id);
  return options.limit?rows.slice(options.offset,options.offset+options.limit):rows;
 }
};
const AgentHierarchy={
 findAll:async options=>relations.filter(r=>match(r,options.where)),
 findOne:async options=>relations.find(r=>match(r,options.where))||null,
 destroy:async options=>{relations=relations.filter(r=>!match(r,options.where));},
 create:async row=>{relations.push({...row});},
 bulkCreate:async rows=>{
  if(failInsert)throw new Error('injected insertion failure');
  relations.push(...rows.map(r=>({...r})));
 }
};
for(const [path,exports] of [['../src/models',{User,AgentHierarchy}],['../src/config/database',database]]){
 const resolved=require.resolve(path);
 require.cache[resolved]={id:resolved,filename:resolved,loaded:true,exports};
}
const app=express();
app.use(express.json());
app.use('/api/agents',require('../src/routes/agentRoute'));
app.use((error,req,res,next)=>res.status(error.status||500).json({error:error.message}));
let server,base;
const token=userId=>jwt.sign({sub:String(userId)},process.env.JWT_SECRET);
const request=(path,{user=1,...options}={})=>fetch(base+path,{
 ...options,headers:{'Content-Type':'application/json',...(user?{Authorization:`Bearer ${token(user)}`}:{})}
});
const put=(path,body,user=1)=>request(path,{user,method:'PUT',body:JSON.stringify(body)});
const reset=()=>{while(users.length>7)users.pop();relations=[
 {upline_id:2,downline_id:4,depth:1},
 {upline_id:3,downline_id:5,depth:1},
 {upline_id:2,downline_id:6,depth:1}
 ];failInsert=false;lockedUplines=0;};
test.before(async()=>{
 server=await new Promise(resolve=>{const listener=app.listen(0,'127.0.0.1',()=>resolve(listener));});
 base=`http://127.0.0.1:${server.address().port}/api/agents`;
});
test.after(async()=>new Promise(resolve=>server.close(resolve)));
test.beforeEach(reset);

test('admin reads paginated agents with downline assignments without exposing secrets',async()=>{
 const response=await request('/?role=downline&limit=2&offset=1');
 assert.equal(response.status,200);
 const data=await response.json();
 assert.deepEqual(data.map(x=>[x.id,x.uplineId]),[[5,3],[6,2]]);
 assert.equal(JSON.stringify(data).includes('secret'),false);
 const all=await (await request('/')).json();
 assert.equal(all.find(x=>x.id===2).uplineId,undefined);
 assert.equal(all.find(x=>x.id===4).uplineId,2);
 relations=relations.filter(r=>r.downline_id!==4);
 assert.equal((await (await request('/?role=downline')).json())[0].uplineId,null);
 assert.equal((await request('/',{user:2})).status,403);
 assert.equal((await request('/',{user:0})).status,401);
});

test('batch saves entire set, transfers, deselects and clears; single update remains compatible',async()=>{
 let response=await put('/2/downlines',{downlineIds:[5,6]});
 assert.equal(response.status,200);
 assert.deepEqual(await response.json(),{ok:true,uplineId:2,downlineIds:[5,6]});
 assert.deepEqual(relations.map(x=>[x.upline_id,x.downline_id]).sort(),[[2,5],[2,6]]);
 response=await put('/4/upline',{uplineId:3});
 assert.deepEqual(await response.json(),{ok:true,downlineId:4,uplineId:3});
 response=await put('/4/upline',{uplineId:null});
 assert.equal(response.status,200);
 response=await put('/4/upline',{uplineId:3});
 assert.equal(response.status,200);
 response=await put('/2/downlines',{downlineIds:[]});
 assert.equal(response.status,200);
 assert.deepEqual(relations.map(x=>[x.upline_id,x.downline_id]),[[3,4]]);
 assert.equal(lockedUplines,5);
});

test('invalid input, nonexistent or wrong roles and authorization do not change relationships',async()=>{
 const before=JSON.stringify(relations);
 for(const [path,body,status] of [
  ['/2/downlines',{},400],['/2/downlines',{downlineIds:null},400],
  ['/2/downlines',{downlineIds:[4,4]},400],['/2/downlines',{downlineIds:[true]},400],
  ['/2/downlines',{downlineIds:['1e1']},400],['/2/downlines',{downlineIds:[4,999]},400],
  ['/2/downlines',{downlineIds:[4,3]},400],['/2/downlines',{downlineIds:[2]},400],
  ['/999/downlines',{downlineIds:[]},404],['/4/downlines',{downlineIds:[]},404],
  ['/7/downlines',{downlineIds:[4]},400],['/bad/downlines',{downlineIds:[]},400]
 ])assert.equal((await put(path,body)).status,status,`${path} ${JSON.stringify(body)}`);
 assert.equal((await put('/2/downlines',{downlineIds:[4]},2)).status,403);
 assert.equal((await put('/2/downlines',{downlineIds:[4]},0)).status,401);
 assert.equal(JSON.stringify(relations),before);
});

test('transaction rolls back deletions when insertion fails',async()=>{
 const before=JSON.stringify(relations);
 failInsert=true;
 assert.equal((await put('/2/downlines',{downlineIds:[5]})).status,500);
 assert.equal(JSON.stringify(relations),before);
});

test('concurrent batch and single reassignment use the shared serialization lock',async()=>{
 const responses=await Promise.all([
  put('/2/downlines',{downlineIds:[4,5]}),
  put('/5/upline',{uplineId:3})
 ]);
 assert.deepEqual(responses.map(r=>r.status),[200,200]);
 assert.equal(lockedUplines,2);
 assert.equal(relations.filter(r=>r.downline_id===5).length,1);
 assert.ok([2,3].includes(relations.find(r=>r.downline_id===5).upline_id));
});

test('creating a downline with an upline uses the same lock',async()=>{
 const response=await request('/',{method:'POST',body:JSON.stringify({
  role:'downline',agentCode:'NEW',name:'New agent',email:'new@example.com',
  password:'password123',uplineId:2
 })});
 assert.equal(response.status,201);
 assert.equal(lockedUplines,1);
 assert.ok(relations.some(r=>r.upline_id===2&&r.downline_id===8));
});

test('agent codes are allocated sequentially per role and cannot be supplied by clients',async()=>{
 for(const [role,expected] of [['upline','UPL-001'],['downline','DNL-001'],['upline','UPL-002']]){
  const response=await request('/',{method:'POST',body:JSON.stringify({
   role,agentCode:'CLIENT-OVERRIDE',name:'New agent',email:`${expected}@example.com`,password:'password123'
  })});
  assert.equal(response.status,201);
  assert.equal((await response.json()).agentCode,expected);
 }
});

test('deactivation requires a reason and reactivation clears it',async()=>{
 const user=users.find(u=>u.id===4);
 user.is_active=true;user.deactivation_reason=null;
 user.update=async values=>Object.assign(user,values);
 const patch=body=>request('/4',{method:'PATCH',body:JSON.stringify(body)});
 assert.equal((await patch({isActive:false})).status,400);
 let response=await patch({isActive:false,deactivationReason:'Contract ended'});
 assert.equal(response.status,200);
 assert.equal((await response.json()).deactivationReason,'Contract ended');
 response=await patch({isActive:true});
 assert.equal(response.status,200);
 assert.equal((await response.json()).deactivationReason,null);
 delete user.update;user.is_active=true;user.deactivation_reason=null;
});
