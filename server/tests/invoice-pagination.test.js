'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const express=require('express');
const cache=(name,exports)=>{
 const path=require.resolve(name);
 require.cache[path]={id:path,filename:path,loaded:true,exports};
};
const rows=Array.from({length:53},(_,index)=>({id:53-index,invoice_date:'2026-01-01'}));
const calls=[];
cache('../src/models',{Invoice:{findAll:async options=>{
 calls.push(options);
 return rows.slice(options.offset,options.offset+options.limit);
}}});
cache('../src/config/database',{});
cache('../src/middleware/auth',{auth:(req,res,next)=>{req.user={id:1,role:'admin'};next();},roles:()=> (req,res,next)=>next()});
cache('../src/services/access',{});
cache('../src/services/notify',{});
const app=express();
app.use('/invoices',require('../src/routes/financeRoute').invoices);
app.use((error,req,res,next)=>res.status(error.status||500).json({error:error.message}));
let server,base;
test.before(async()=>{server=await new Promise(resolve=>{const s=app.listen(0,'127.0.0.1',()=>resolve(s));});base=`http://127.0.0.1:${server.address().port}`;});
test.after(async()=>new Promise(resolve=>server.close(resolve)));

test('invoice pages retain deterministic date and ID ordering',async()=>{
 const pages=[];
 for(const offset of [0,25,50]){
  const response=await fetch(`${base}/invoices?limit=25&offset=${offset}`);
  assert.equal(response.status,200);
  pages.push(await response.json());
 }
 assert.deepEqual(pages.map(page=>page.length),[25,25,3]);
 assert.deepEqual(pages.flat().map(row=>row.id),rows.map(row=>row.id));
 for(const [index,options] of calls.entries()){
  assert.equal(options.limit,25);
  assert.equal(options.offset,index*25);
  assert.deepEqual(options.order,[['invoice_date','DESC'],['id','DESC']]);
 }
});
