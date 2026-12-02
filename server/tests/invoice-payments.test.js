'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const express=require('express');
const cache=(name,exports)=>{
 const path=require.resolve(name);
 require.cache[path]={id:path,filename:path,loaded:true,exports};
};
const records=[];
const invoice={
 id:1,project_id:10,total_amount:'100.00',due_date:'2026-12-31',status:'unpaid',
 update:async values=>Object.assign(invoice,values)
};
cache('../src/models',{
 Invoice:{findByPk:async invoiceId=>invoiceId===1?invoice:null},
 Payment:{
  findAll:async()=>records,
  create:async values=>{records.push(values);return values;}
 }
});
cache('../src/config/database',{transaction:async fn=>fn({LOCK:{UPDATE:'UPDATE'}})});
cache('../src/middleware/auth',{
 auth:(req,res,next)=>{req.user={id:1,role:req.get('x-role')||'admin'};next();},
 roles:(role)=>(req,res,next)=>req.user.role===role?next():res.status(403).json({error:'Forbidden'})
});
cache('../src/services/access',{});
cache('../src/services/notify',{});
const app=express();app.use(express.json());
app.use('/payments',require('../src/routes/financeRoute').payments);
app.use((error,req,res,next)=>res.status(error.status||500).json({error:error.message}));
let server,base;
test.before(async()=>{server=await new Promise(resolve=>{const s=app.listen(0,'127.0.0.1',()=>resolve(s));});base=`http://127.0.0.1:${server.address().port}`;});
test.after(async()=>new Promise(resolve=>server.close(resolve)));

test('admin can record partial and remaining invoice payments without exceeding balance',async()=>{
 const pay=(amount,role='admin')=>fetch(`${base}/payments`,{
  method:'POST',headers:{'content-type':'application/json','x-role':role},
  body:JSON.stringify({invoiceId:1,amountPaid:amount,paymentMethod:'Transfer Bank'})
 });
 assert.equal((await pay(10,'upline')).status,403);
 assert.equal((await pay(0)).status,400);
 assert.equal((await pay(35.25)).status,201);
 assert.equal(invoice.status,'partial');
 assert.equal(records[0].amount_paid,35.25);
 assert.equal((await pay(64.76)).status,409);
 assert.equal(records.length,1);
 assert.equal((await pay(64.75)).status,201);
 assert.equal(invoice.status,'paid');
 assert.equal(records.length,2);
 assert.equal((await pay(0.01)).status,409);
});
