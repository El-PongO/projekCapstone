'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const crypto=require('node:crypto');
const {Sequelize}=require('sequelize');

test('MySQL serializes plans and receipts and rolls back a failed schedule', {
 skip:process.env.INVOICE_MYSQL_INTEGRATION!=='1'&&'set INVOICE_MYSQL_INTEGRATION=1 to create an isolated test database'
},async()=>{
 require('dotenv').config();
 const name=`integra_installment_test_${crypto.randomBytes(8).toString('hex')}`;
 const admin=new Sequelize(process.env.DB_NAME||'integra_agency_db',process.env.DB_USER||'root',process.env.DB_PASS||'',{
  host:process.env.DB_HOST||'127.0.0.1',port:Number(process.env.DB_PORT||3306),dialect:'mysql',logging:false
 });
 let db,server,created=false;
 try{
  await admin.query(`CREATE DATABASE \`${name}\``);created=true;
  process.env.DB_NAME=name;
  db=require('../src/config/database');
  await db.query(`CREATE TABLE invoices (
   id BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT, invoice_number VARCHAR(50), project_id BIGINT UNSIGNED,
   created_by BIGINT UNSIGNED, invoice_type VARCHAR(10), total_amount DECIMAL(15,2),
   invoice_date DATE, due_date DATE, status VARCHAR(10), notes TEXT, created_at DATETIME, updated_at DATETIME
  ) ENGINE=InnoDB`);
  await db.query(`CREATE TABLE payments (
   id BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT, project_id BIGINT UNSIGNED, invoice_id BIGINT UNSIGNED,
   payment_receipt_no VARCHAR(50), amount_paid DECIMAL(15,2), payment_date DATE,
   payment_method VARCHAR(50), payment_status VARCHAR(10), due_date DATE, created_at DATETIME
  ) ENGINE=InnoDB`);
  await db.query('CREATE TABLE projects (id BIGINT UNSIGNED PRIMARY KEY, project_code VARCHAR(50), status VARCHAR(20)) ENGINE=InnoDB');
  await db.query("INSERT INTO projects VALUES (1,'P-1','deal')");
  const migration=fs.readFileSync(path.join(__dirname,'..','db','upgrade_invoice_installments.sql'),'utf8');
  for(const statement of migration.split(';').filter(s=>s.trim()))await db.query(statement);
  await db.query("INSERT INTO invoices (id,project_id,total_amount,due_date,status) VALUES (1,1,1.00,'2024-01-31','unpaid'),(2,1,1.00,'2026-01-31','unpaid'),(3,1,1.00,'2026-01-31','unpaid')");
  const cache=(name,exports)=>{const file=require.resolve(name);require.cache[file]={id:file,filename:file,loaded:true,exports};};
  cache('../src/middleware/auth',{auth:(req,res,next)=>{req.user={id:1,role:'admin'};next();},roles:()=> (req,res,next)=>next()});
  cache('../src/services/access',{findProject:async()=>({id:1})});
  cache('../src/services/notify',{});
  const express=require('express'),app=express(),routes=require('../src/routes/financeRoute');
  app.use(express.json());app.use('/invoices',routes.invoices);app.use('/payments',routes.payments);
  app.use('/reports',require('../src/routes/reportRoute'));
  app.use((error,req,res,next)=>res.status(error.status||500).json({error:error.message}));
  server=await new Promise(resolve=>{const s=app.listen(0,'127.0.0.1',()=>resolve(s));});
  const base=`http://127.0.0.1:${server.address().port}`;
  const post=(route,body)=>fetch(base+route,{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify(body)});
  const plan=()=>post('/invoices/1/installment-plan',{months:3});
  assert.deepEqual((await Promise.all([plan(),plan()])).map(r=>r.status).sort(),[201,409]);
  const pay=()=>post('/payments',{invoiceId:1,amountPaid:0.75,paymentMethod:'Cash'});
  assert.deepEqual((await Promise.all([pay(),pay()])).map(r=>r.status).sort(),[201,409]);
  const detail=await (await fetch(base+'/invoices/1')).json();
  assert.deepEqual(detail.installmentPlan.installments.map(x=>x.paid_amount),['0.34','0.33','0.08']);
  const simultaneous=await Promise.all([
   post('/invoices/3/installment-plan',{months:2}),
   post('/payments',{invoiceId:3,amountPaid:0.25,paymentMethod:'Cash'})
  ]);
  assert.deepEqual(simultaneous.map(r=>r.status),[201,201]);
  const other=await (await fetch(base+'/invoices/3')).json();
  const scheduled=other.installmentPlan.installments.reduce((sum,row)=>sum+Math.round(Number(row.amount)*100),0);
  const allocated=other.installmentPlan.installments.reduce((sum,row)=>sum+Math.round(Number(row.paid_amount)*100),0);
  assert.ok((scheduled===75&&allocated===0)||(scheduled===100&&allocated===25));
  await db.query(`INSERT INTO invoices (id,invoice_number,project_id,total_amount,invoice_date,due_date,status) VALUES
   (10,'PLAN',1,100,'2024-01-01','2024-01-31','partial'),
   (11,'PLAIN',1,80,'2024-01-01','2024-01-31','partial'),
   (12,'FUTURE-BASELINE',1,200,'2024-01-01','2024-01-31','partial')`);
  await db.query(`INSERT INTO payments (invoice_id,amount_paid,payment_date) VALUES
   (10,10,'2024-01-05'),(10,30,'2024-02-01'),(10,15,'2024-02-10'),(10,20,'2024-03-01'),
   (11,30,'2024-01-05'),(12,100,'2024-03-01')`);
  await db.query(`INSERT INTO installment_plans (id,invoice_id,months,paid_before_plan,created_at) VALUES
   (100,10,3,10,'2024-01-15 12:00:00'),(101,12,2,100,'2024-01-15 12:00:00')`);
  await db.query(`INSERT INTO installments (installment_plan_id,installment_number,due_date,amount) VALUES
   (100,1,'2024-01-31',30),(100,2,'2024-02-29',30),(100,3,'2024-03-31',30),
   (101,1,'2024-01-31',50),(101,2,'2024-02-29',50)`);
  const report=async query=>{
   const response=await fetch(base+'/reports/aging-payment?'+query);
   assert.equal(response.status,200,await response.clone().text());
   return response.json();
  };
  let aging=await report('asOf=2024-01-10');
  let planRows=aging.data.filter(row=>row.invoice==='PLAN');
  assert.equal(planRows.length,1);
  assert.equal(Number(planRows[0].outstanding),90);
  assert.equal(planRows[0].due_date,'2024-01-31');
  aging=await report('asOf=2024-02-15');
  planRows=aging.data.filter(row=>row.invoice==='PLAN');
  assert.deepEqual(planRows.map(row=>[row.due_date,Number(row.paid_amount),Number(row.outstanding),row.aging_bucket]),[
   ['2024-02-29',15,15,'Belum jatuh tempo'],['2024-03-31',0,30,'Belum jatuh tempo']
  ]);
  assert.equal(aging.summary.invoices,3);
  assert.equal(aging.data.filter(row=>row.invoice==='PLAIN')[0].aging_bucket,'1-30 hari');
  const baseline=aging.data.filter(row=>row.invoice==='FUTURE-BASELINE');
  assert.equal(baseline.reduce((sum,row)=>sum+Number(row.outstanding),0),200);
  assert.equal(baseline.filter(row=>row.aging_bucket!=='Belum jatuh tempo').reduce((sum,row)=>sum+Number(row.outstanding),0),150);
  aging=await report('asOf=2024-02-29');
  planRows=aging.data.filter(row=>row.invoice==='PLAN');
  assert.deepEqual(planRows.map(row=>[row.due_date,Number(row.outstanding),row.aging_bucket]),[
   ['2024-02-29',15,'Belum jatuh tempo'],['2024-03-31',30,'Belum jatuh tempo']
  ]);
  aging=await report('asOf=2024-03-01');
  planRows=aging.data.filter(row=>row.invoice==='PLAN');
  assert.deepEqual(planRows.map(row=>[row.due_date,Number(row.outstanding),row.aging_bucket]),[['2024-03-31',25,'Belum jatuh tempo']]);
  aging=await report('asOf=2024-03-10&from=2024-03-01&to=2024-03-31');
  planRows=aging.data.filter(row=>row.invoice==='PLAN');
  assert.deepEqual(planRows.map(row=>[row.due_date,Number(row.outstanding),row.aging_bucket]),[['2024-03-31',25,'Belum jatuh tempo']]);
  await db.query("INSERT INTO payments (invoice_id,amount_paid,payment_date) VALUES (10,25,'2024-03-20')");
  aging=await report('asOf=2024-03-20');
  assert.equal(aging.data.filter(row=>row.invoice==='PLAN').length,0);
  await db.query('CREATE TRIGGER reject_installment BEFORE INSERT ON installments FOR EACH ROW SIGNAL SQLSTATE \'45000\' SET MESSAGE_TEXT = \'test rollback\'');
  assert.equal((await post('/invoices/2/installment-plan',{months:2})).status,500);
  const [rows]=await db.query('SELECT COUNT(*) AS count FROM installment_plans WHERE invoice_id=2');
  assert.equal(Number(rows[0].count),0);
 }finally{
  if(server)await new Promise(resolve=>server.close(resolve));
  if(db)await db.close();
  if(created)await admin.query(`DROP DATABASE \`${name}\``);
  await admin.close();
 }
});
