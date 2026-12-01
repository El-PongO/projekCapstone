'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const express=require('express');
const jwt=require('jsonwebtoken');
const bcrypt=require('bcryptjs');

process.env.JWT_SECRET='profile-password-test-secret-that-is-long-enough';
let updates=0;
const user={
 id:1,is_active:true,password:'',
 update:async values=>{updates++;Object.assign(user,values);}
};
const modelsPath=require.resolve('../src/models');
require.cache[modelsPath]={
 id:modelsPath,filename:modelsPath,loaded:true,
 exports:{User:{findByPk:async id=>Number(id)===1?user:null}}
};

const app=express();
app.use(express.json());
app.use('/api/profile',require('../src/routes/profileRoute'));
app.use((error,req,res,next)=>res.status(error.status||500).json({error:error.message}));
let server,base;
const token=jwt.sign({sub:'1'},process.env.JWT_SECRET);
const change=(oldPassword,newPassword)=>fetch(base+'/change-password',{
 method:'POST',
 headers:{Authorization:`Bearer ${token}`,'Content-Type':'application/json'},
 body:JSON.stringify({oldPassword,newPassword})
});

test.before(async()=>{
 server=await new Promise(resolve=>{
  const listener=app.listen(0,'127.0.0.1',()=>resolve(listener));
 });
 base=`http://127.0.0.1:${server.address().port}/api/profile`;
});
test.after(async()=>new Promise(resolve=>server.close(resolve)));

test('rejects the current password and saves a different one',async()=>{
 user.password=await bcrypt.hash('original-password',4);
 updates=0;
 let response=await change('original-password','original-password');
 assert.equal(response.status,400);
 assert.match((await response.json()).error,/different/i);
 assert.equal(updates,0);

 response=await change('wrong-password','different-password');
 assert.equal(response.status,401);
 assert.equal(updates,0);

 response=await change('original-password','different-password');
 assert.equal(response.status,200);
 assert.equal(updates,1);
 assert.equal(await bcrypt.compare('different-password',user.password),true);
 assert.equal(await bcrypt.compare('original-password',user.password),false);
});

test('rejects a different string that bcrypt treats as the current password',async()=>{
 const prefix='é'.repeat(36);
 user.password=await bcrypt.hash(prefix+'old',4);
 updates=0;
 const response=await change(prefix+'old',prefix+'new');
 assert.equal(response.status,400);
 assert.equal(updates,0);
});
