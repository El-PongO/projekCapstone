const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const vm=require('node:vm');

async function runSeed(existingPhone){
 const calls={};
 const client={id:8,client_name:'PT Demo Sejahtera',phone_number:existingPhone,email:'demo@example.com'};
 const user={id:2};
 const models={
  User:{findOne:async()=>user,create:async()=>{}},
  AgentHierarchy:{findOrCreate:async()=>[{}]},
  Category:{findOrCreate:async()=>[{id:1}]},
  Item:{findOrCreate:async()=>[{}]},
  Client:{findOrCreate:async options=>{calls.client=options;return [client];}},
  Project:{findOrCreate:async options=>{calls.project=options;return [{id:1}];}},
  FollowUpTask:{findOrCreate:async()=>[{}]}
 };
 let finish;
 const closed=new Promise(resolve=>{finish=resolve;});
 const db={authenticate:async()=>{},close:finish};
 const processStub={env:{},exitCode:0};
 const modules={
  dotenv:{config(){}},
  bcryptjs:{hash:async()=>''},
  '../config/database':db,
  '../models':models
 };
 const source=fs.readFileSync(path.join(__dirname,'..','src','seeders','seed.js'),'utf8');
 vm.runInNewContext(source,{require:name=>modules[name],process:processStub,console:{log(){},error(...args){calls.error=args;}}});
 await closed;
 assert.equal(processStub.exitCode,0,calls.error&&String(calls.error[1]));
 return calls;
}

test('seed menyertakan nomor klien untuk proyek demo',async()=>{
 const calls=await runSeed('081111111111');
 assert.equal(calls.project.defaults.client_phone,'081111111111');
 assert.equal(calls.client.defaults.phone_number,'081234567890');
});

test('seed tetap berhasil jika klien demo lama tidak memiliki nomor',async()=>{
 const calls=await runSeed(null);
 assert.equal(calls.project.defaults.client_phone,'081234567890');
});
