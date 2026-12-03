'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const express=require('express');
const fs=require('node:fs');
const path=require('node:path');

const cache=(name,exports)=>{
 const filename=require.resolve(name);
 require.cache[filename]={id:filename,filename,loaded:true,exports};
};
const uploadDir=path.resolve(__dirname,'../uploads/documents');
const project={id:10,agent_id:3,status:'follow_up',project_code:'PRJ-10',update:async values=>Object.assign(project,values)};
const data={milestones:[],tasks:[],meetings:[],documents:[]};
let nextId=1,failCommit=false,onLock=null,locks=0;
const transaction={LOCK:{UPDATE:'UPDATE'}};
function model(name){
 const rows=data[name];
 return {
  findByPk:async id=>rows.find(row=>Number(row.id)===Number(id))||null,
  findAll:async options=>rows.filter(row=>!options?.where?.project_id||Number(row.project_id)===Number(options.where.project_id)),
  create:async(fields,options)=>{
   assert.equal(options.transaction,transaction);
   const row={...fields,id:nextId++,update:async(values,opts)=>{assert.equal(opts.transaction,transaction);Object.assign(row,values);},destroy:async opts=>{assert.equal(opts.transaction,transaction);rows.splice(rows.indexOf(row),1);}};
   rows.push(row);return row;
  }
 };
}
const milestones=model('milestones'),tasks=model('tasks'),meetings=model('meetings'),documents=model('documents');
cache('../src/models',{
 Project:{findByPk:async(id,options)=>{
  assert.equal(options.transaction,transaction);assert.equal(options.lock,'UPDATE');locks++;
  if(onLock){const fn=onLock;onLock=null;fn();}
  return Number(id)===project.id?project:null;
 }},
 ProjectMilestone:milestones,FollowUpTask:tasks,Meeting:meetings,ProjectDocument:documents
});
cache('../src/config/database',{transaction:async fn=>{
 const snapshots=Object.fromEntries(Object.entries(data).map(([name,rows])=>[name,rows.slice()]));
 try{const result=await fn(transaction);if(failCommit){failCommit=false;throw new Error('commit failed');}return result;}
 catch(error){for(const [name,rows] of Object.entries(snapshots))data[name].splice(0,data[name].length,...rows);throw error;}
}});
cache('../src/middleware/auth',{
 auth:(req,res,next)=>{req.user={id:Number(req.headers['x-user-id']||3),role:req.headers['x-user-role']||'downline'};next();},
 roles:()=>((req,res,next)=>next())
});
cache('../src/services/access',{
 findProject:async(user,id,editable)=>{
  if(Number(id)!==project.id||editable&&user.role!=='admin'&&user.id!==project.agent_id){
   const error=new Error('Proyek tidak ditemukan atau tidak diizinkan');error.status=404;throw error;
  }
  return project;
 },
 projectScope:async()=>({})
});
cache('../src/services/projectNotifications',{recordProjectUpdate:async()=>[],pushProjectUpdate:async()=>{}});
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
const admin={'x-user-id':'1','x-user-role':'admin'};
const other={'x-user-id':'4','x-user-role':'upline'};
const json=(url,method,body,headers={})=>fetch(base+url,{method,headers:{'Content-Type':'application/json',...headers},body:body===undefined?undefined:JSON.stringify(body)});
const upload=(headers={},content='%PDF-test',documentType='other')=>{
 const form=new FormData();
 form.append('documentType',documentType);
 form.append('file',new Blob([content],{type:'application/pdf'}),'test.pdf');
 return fetch(base+'/projects/10/documents',{method:'POST',headers,body:form});
};
const files=()=>new Set(fs.readdirSync(uploadDir));
const noNewFiles=before=>assert.deepEqual([...files()].filter(name=>!before.has(name)),[]);
const bodies={
 task:{title:'Task',dueAt:'2026-12-10T10:00:00Z'},
 meeting:{meetingTitle:'Meeting',meetingAt:'2026-12-10T10:00:00Z'},
 milestone:{title:'Milestone'}
};

test('workspace mutations require Deal for owner, preserve admin access and deny other agents',async()=>{
 for(const [role,id] of [['downline',3],['upline',3]]){
  const owner={'x-user-role':role,'x-user-id':String(id)};
  project.status='follow_up';
  const m=await (await json('/projects/10/milestones','POST',bodies.milestone,admin)).json();
  const t=await (await json('/projects/10/tasks','POST',bodies.task,admin)).json();
  const meeting=await (await json('/projects/10/meetings','POST',bodies.meeting,admin)).json();
  const uploaded=await upload(admin);assert.equal(uploaded.status,201);
  const d=await uploaded.json();
  const doc=data.documents.find(row=>row.id===d.id);
  const loc=path.join(uploadDir,path.basename(doc.file_path));
  assert.equal((await json('/tasks','GET',undefined,owner)).status,200);
  assert.equal((await json('/meetings','GET',undefined,owner)).status,200);
  assert.equal((await json('/schedule','GET',undefined,owner)).status,200);
  assert.equal((await json('/projects/10/milestones','GET',undefined,owner)).status,200);
  assert.equal((await json('/projects/10/documents','GET',undefined,owner)).status,200);
  assert.equal((await json(`/documents/${d.id}/download`,'GET',undefined,owner)).status,200);
  const mutations=[
   ['/projects/10/milestones','POST',bodies.milestone],
   [`/milestones/${m.id}`,'PATCH',{status:'completed'}],
   [`/milestones/${m.id}`,'DELETE'],
   ['/projects/10/tasks','POST',bodies.task],
   [`/tasks/${t.id}`,'PATCH',{status:'completed'}],
   ['/projects/10/meetings','POST',bodies.meeting],
   [`/meetings/${meeting.id}`,'PATCH',{status:'completed'}],
   [`/documents/${d.id}`,'DELETE']
  ];
  for(const [url,method,body] of mutations){
   assert.equal((await json(url,method,body,owner)).status,409,`${role} ${method} ${url}`);
   assert.equal((await json(url,method,body,other)).status,404,`other ${method} ${url}`);
  }
  const before=files();
  assert.equal((await upload(owner)).status,409);noNewFiles(before);
  assert.equal((await upload(other)).status,404);noNewFiles(before);
  assert.ok(fs.existsSync(loc));
  let overview=await (await json('/projects/10/overview','GET',undefined,owner)).json();
  assert.equal(overview.canEdit,true);assert.equal(overview.workspaceLocked,true);
  assert.ok(overview.documents.some(row=>row.id===d.id));
  overview=await (await json('/projects/10/overview','GET',undefined,other)).json();
  assert.equal(overview.canEdit,false);assert.equal(overview.workspaceLocked,false);
  assert.deepEqual(overview.documents,[]);assert.deepEqual(overview.milestones,[]);
  overview=await (await json('/projects/10/overview','GET',undefined,admin)).json();
  assert.equal(overview.workspaceLocked,false);
  assert.equal((await json(`/tasks/${t.id}`,'PATCH',{status:'completed'},admin)).status,200);
  assert.equal((await json(`/meetings/${meeting.id}`,'PATCH',{status:'completed'},admin)).status,200);
  assert.equal((await json(`/milestones/${m.id}`,'PATCH',{status:'completed'},admin)).status,200);
  project.status='deal';
  overview=await (await json('/projects/10/overview','GET',undefined,owner)).json();
  assert.equal(overview.workspaceLocked,false);
  for(const [url,method,body] of mutations){
   assert.equal((await json(url,method,body,other)).status,404,`other after Deal ${method} ${url}`);
   assert.equal((await json(url,method,body,{'x-user-id':'5','x-user-role':'downline'})).status,404,`other downline ${method} ${url}`);
  }
  assert.equal((await upload(other)).status,404);
  for(const [url,method,body] of mutations)assert.ok([200,201].includes((await json(url,method,body,owner)).status),`${role} ${method} ${url}`);
  assert.equal(fs.existsSync(loc),false);
  const response=await upload(owner);assert.equal(response.status,201);
  const newDoc=await response.json();
  assert.equal((await json(`/documents/${newDoc.id}`,'DELETE',undefined,owner)).status,200);
 }
 assert.ok(locks>0);
});

test('admin can delete milestones and documents before Deal',async()=>{
 project.status='follow_up';
 const m=await (await json('/projects/10/milestones','POST',bodies.milestone,admin)).json();
 const response=await upload(admin);assert.equal(response.status,201);
 const d=await response.json(),row=data.documents.find(x=>x.id===d.id);
 const loc=path.join(uploadDir,path.basename(row.file_path));
 assert.equal((await json(`/milestones/${m.id}`,'DELETE',undefined,admin)).status,200);
 assert.equal((await json(`/documents/${d.id}`,'DELETE',undefined,admin)).status,200);
 assert.equal(fs.existsSync(loc),false);
});

test('locked status is rechecked under project lock and failed uploads are removed',async()=>{
 project.status='deal';
 const m=await (await json('/projects/10/milestones','POST',bodies.milestone)).json();
 const t=await (await json('/projects/10/tasks','POST',bodies.task)).json();
 const meeting=await (await json('/projects/10/meetings','POST',bodies.meeting)).json();
 const initial=await upload();assert.equal(initial.status,201);
 const doc=await initial.json(),row=data.documents.find(x=>x.id===doc.id);
 const loc=path.join(uploadDir,path.basename(row.file_path));
 const mutations=[
  ['/projects/10/milestones','POST',bodies.milestone],
  [`/milestones/${m.id}`,'PATCH',{status:'completed'}],
  [`/milestones/${m.id}`,'DELETE'],
  ['/projects/10/tasks','POST',bodies.task],
  [`/tasks/${t.id}`,'PATCH',{status:'completed'}],
  ['/projects/10/meetings','POST',bodies.meeting],
  [`/meetings/${meeting.id}`,'PATCH',{status:'completed'}],
  [`/documents/${doc.id}`,'DELETE']
 ];
 for(const [url,method,body] of mutations){
  project.status='deal';onLock=()=>{project.status='cancelled';};
  assert.equal((await json(url,method,body)).status,409,`${method} ${url}`);
 }
 assert.ok(fs.existsSync(loc));
 project.status='deal';
 assert.equal((await json(`/documents/${doc.id}`,'DELETE')).status,200);
 project.status='deal';
 let before=files();
 onLock=()=>{project.status='cancelled';};
 assert.equal((await upload()).status,409);noNewFiles(before);
 project.status='deal';
 onLock=()=>{project.status='no_deal';};
 assert.equal((await json('/projects/10/tasks','POST',bodies.task)).status,409);
 project.status='deal';before=files();
 assert.equal((await upload({},'not a pdf')).status,400);noNewFiles(before);
 assert.equal((await upload({},'%PDF-test','x'.repeat(51))).status,400);noNewFiles(before);
 failCommit=true;
 assert.equal((await upload()).status,500);noNewFiles(before);
 const response=await upload();assert.equal(response.status,201);
 const d=await response.json(),newRow=data.documents.find(x=>x.id===d.id);
 const newLoc=path.join(uploadDir,path.basename(newRow.file_path));
 failCommit=true;
 assert.equal((await json(`/documents/${d.id}`,'DELETE')).status,500);
 assert.ok(fs.existsSync(newLoc));assert.ok(data.documents.includes(newRow));
 assert.equal((await json(`/documents/${d.id}`,'DELETE')).status,200);
});
