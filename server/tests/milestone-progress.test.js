'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const express=require('express');

const cache=(name,exports)=>{
 const path=require.resolve(name);
 require.cache[path]={id:path,filename:path,loaded:true,exports};
};
const rows=[];
const project={id:10,agent_id:3,status:'deal',project_code:'PRJ-10',progress_percent:0,
 update:async values=>Object.assign(project,values)};
let nextId=1;
const milestone={
 findByPk:async id=>rows.find(row=>row.id===Number(id))||null,
 findAll:async()=>rows,
 create:async fields=>{
  const row={...fields,id:nextId++,
   update:async values=>Object.assign(row,values),
   destroy:async()=>rows.splice(rows.indexOf(row),1)};
  rows.push(row);return row;
 }
};
const events=[];
cache('../src/models',{Project:{findByPk:async()=>project},ProjectMilestone:milestone});
cache('../src/config/database',{transaction:async fn=>fn({LOCK:{UPDATE:'UPDATE'}})});
cache('../src/middleware/auth',{
 auth:(req,res,next)=>{req.user={id:Number(req.headers['x-user-id']||3),role:req.headers['x-user-role']||'downline'};next();},
 roles:()=>((req,res,next)=>next())
});
cache('../src/services/access',{
 findProject:async(user,id,editable)=>{
  if(Number(id)!==10 || editable && user.role!=='admin' && user.id!==project.agent_id){
   const error=new Error('Proyek tidak ditemukan atau tidak diizinkan');error.status=404;throw error;
  }
  return project;
 },
 projectScope:async()=>({})
});
cache('../src/services/projectNotifications',{
 recordProjectUpdate:async(p,actor,title,message)=>{events.push({actor,message});return [1,2];},
 pushProjectUpdate:async()=>{}
});
const app=express();
app.use(express.json());
app.use('/productivity',require('../src/routes/productivityRoute'));
app.use((error,req,res,next)=>res.status(error.status||500).json({error:error.message}));
let server,base;
test.before(async()=>{
 server=await new Promise(resolve=>{const listener=app.listen(0,'127.0.0.1',()=>resolve(listener));});
 base=`http://127.0.0.1:${server.address().port}/productivity`;
});
test.after(async()=>new Promise(resolve=>server.close(resolve)));
const request=(path,method,body,headers={})=>fetch(base+path,{
 method,headers:{'Content-Type':'application/json',...headers},body:body===undefined?undefined:JSON.stringify(body)
});

test('milestone checklist recalculates and notifies on create, completion, undo and deletion',async()=>{
 let response=await request('/projects/10/milestones','POST',{title:'Design'});
 assert.equal(response.status,201);
 response=await request('/projects/10/milestones','POST',{title:'Build'});
 assert.equal(response.status,201);
 assert.equal(project.progress_percent,0);
 response=await request('/milestones/1','PATCH',{status:'completed'});
 assert.equal(response.status,200);
 assert.equal(project.progress_percent,50);
 assert.match(events.at(-1).message,/1\/2 milestone selesai \(50%\)/);
 response=await request('/milestones/2','PATCH',{status:'completed'});
 assert.equal(response.status,200);assert.equal(project.progress_percent,100);
 response=await request('/milestones/1','PATCH',{status:'pending'});
 assert.equal(response.status,200);assert.equal(project.progress_percent,50);
 response=await request('/milestones/1','DELETE');
 assert.equal(response.status,200);assert.equal(project.progress_percent,100);
 response=await request('/milestones/2','DELETE');
 assert.equal(response.status,200);assert.equal(project.progress_percent,0);
});

test('upline cannot change a downline checklist',async()=>{
 const response=await request('/projects/10/milestones','POST',{title:'Unauthorized'},{'x-user-id':'4','x-user-role':'upline'});
 assert.equal(response.status,404);
 assert.equal(rows.length,0);
});
