'use strict';
require('dotenv').config();
const db=require('../config/database');
const {User,Client,Item,Project,ProjectItem,Commission,Invoice,Payment}=require('../models');
const {dateWib}=require('../utils/common');

async function main(){
 if(process.env.NODE_ENV==='production')throw new Error('Seeder dilarang di production');
 await db.authenticate();
 const [admin,upline,downline,client,item]=await Promise.all([
  User.findOne({where:{agent_code:'ADM-001'}}),
  User.findOne({where:{agent_code:'UPL-001'}}),
  User.findOne({where:{agent_code:'DNL-001'}}),
  Client.findOne({where:{client_code:'CL-001'}}),
  Item.findOne({where:{item_code:'ITM-001'}})
 ]);
 if(!admin||!upline||!downline||!client||!item)throw new Error('Jalankan npm run seed terlebih dahulu untuk membuat data demo dasar');
 const today=dateWib();
 const [year,month]=today.split('-').map(Number);
 await db.transaction(async transaction=>{
  for(let offset=2;offset>=0;offset--){
   const first=new Date(Date.UTC(year,month-1-offset,1));
   const period=first.toISOString().slice(0,7);
   const day=`${period}-01`;
   const due=`${period}-15`;
   const timestamp=new Date(`${day}T10:00:00+07:00`);
   for(const [suffix,status,owner] of [['DEAL','deal',downline],['FOLLOW','follow_up',upline],['CANCEL','cancelled',downline]]){
    const projectCode=`PRJ-REPORT-${period}-${suffix}`;
    const [project]=await Project.findOrCreate({
     where:{project_code:projectCode},
     defaults:{agent_id:owner.id,client_id:client.id,client_name:client.client_name,client_phone:client.phone_number||null,
      client_email:client.email,status,execution_stage:status==='deal'?'implementation':'negotiation',
      deal_date:status==='deal'?day:null,deal_value:15000000,cancel_reason:status==='cancelled'?'Contoh analisis pembatalan':null,
      created_at:timestamp,updated_at:timestamp},transaction
    });
    await ProjectItem.findOrCreate({where:{project_id:project.id,item_id:item.id},defaults:{quantity:1,price:15000000},transaction});
    if(status!=='deal')continue;
    await Commission.findOrCreate({where:{project_id:project.id,agent_id:downline.id},
     defaults:{agent_type:'external',commission_rate_percent:10,total_commission_amount:1500000,payout_status:'pending',created_at:timestamp},transaction});
    const [invoice]=await Invoice.findOrCreate({where:{invoice_number:`INV-REPORT-${period}`},
     defaults:{project_id:project.id,created_by:admin.id,invoice_type:'full',total_amount:15000000,
      invoice_date:day,due_date:due,status:'partial',notes:'Data demo laporan',created_at:timestamp,updated_at:timestamp},transaction});
    await Payment.findOrCreate({where:{payment_receipt_no:`PAY-REPORT-${period}`},
     defaults:{project_id:project.id,invoice_id:invoice.id,amount_paid:5000000,payment_date:day,
      payment_method:'transfer',payment_status:'partial',due_date:due,created_at:timestamp},transaction});
   }
  }
 });
 console.log('Data demo laporan tiga bulan dibuat; data yang sudah ada tidak ditimpa.');
}
if(require.main===module)main().catch(error=>{console.error('Seed laporan gagal:',error.message);process.exitCode=1;}).finally(()=>db.close());
module.exports={main};
