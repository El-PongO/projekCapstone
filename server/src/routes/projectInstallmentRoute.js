const {Router}=require('express');
const db=require('../config/database');
const {User,Project,Invoice,ProjectInstallmentRequest,ProjectInstallmentTerm}=require('../models');
const {auth,roles}=require('../middleware/auth');
const {wrap,fail,id,date,dateWib,optional,code,Op}=require('../utils/common');
const {cents,decimal}=require('../services/installments');
const {makeMonthlyTerms}=require('../services/projectInstallmentCalculator');
const {notify,push}=require('../services/notify');
const router=Router();
router.use(auth);
const money=v=>Number(decimal(cents(v)));
function canOwn(req,project){
 if(!project)throw fail(404,'Proyek tidak ditemukan');
 if(req.user.role!=='admin'&&Number(project.agent_id)!==Number(req.user.id))
  throw fail(404,'Proyek tidak ditemukan atau tidak diizinkan');
}
async function shape(request,project,transaction){
 const terms=await ProjectInstallmentTerm.findAll({where:{request_id:request.id},order:[['installment_number','ASC']],transaction});
 const byNumber=new Map();
 for(const row of terms){
  const inv=await Invoice.findByPk(row.invoice_id,{transaction});
  byNumber.set(Number(row.installment_number),{invoiceId:inv?.id||null,invoiceNumber:inv?.invoice_number||null,invoiceStatus:inv?.status||'unpaid'});
 }
 const periods=makeMonthlyTerms(Number(request.months),request.total_amount,request.first_due_date);
 return {
  id:Number(request.id),projectId:Number(project.id),projectCode:project.project_code,
  agentCode:null,totalAmount:money(request.total_amount),months:Number(request.months),
  firstDueDate:request.first_due_date,status:request.status,notes:request.notes||'',
  rejectionReason:request.rejection_reason||null,
  installments:periods.map(r=>({number:r.installment_number,dueDate:r.due_date,amount:Number(r.amount),...(byNumber.get(r.installment_number)||{invoiceId:null,invoiceNumber:null,invoiceStatus:null})}))
 };
}
// Hanya agen PEMILIK proyek boleh mengusulkan; tidak boleh untuk proyek anggota tim lain.
router.post('/projects/:projectId',roles('upline','downline'),wrap(async(req,res)=>{
 const projectId=id(req.params.projectId);
 const months=req.body.months,first=date(req.body.firstDueDate),notes=optional(req.body.notes,500);
 if(first<dateWib())throw fail(400,'Tanggal cicilan pertama tidak boleh di masa lalu');
 const state=await db.transaction(async transaction=>{
  const project=await Project.findByPk(projectId,{transaction,lock:transaction.LOCK.UPDATE});
  canOwn(req,project);
  if(project.status!=='deal')throw fail(409,'Rencana cicilan hanya untuk proyek yang sudah Deal');
  const rows=makeMonthlyTerms(months,project.deal_value,first);
  const existingInvoices=await Invoice.findAll({where:{project_id:project.id},transaction});
  if(existingInvoices.length)throw fail(409,'Proyek sudah memiliki invoice; hindari tagihan ganda');
  let request=await ProjectInstallmentRequest.findOne({where:{project_id:project.id},transaction,lock:transaction.LOCK.UPDATE});
  if(request&&request.status!=='rejected')throw fail(409,'Proyek sudah memiliki pengajuan cicilan aktif/disetujui');
  if(request)await request.update({requested_by:req.user.id,months,first_due_date:first,total_amount:decimal(cents(project.deal_value)),notes,status:'pending',reviewed_by:null,reviewed_at:null,rejection_reason:null,updated_at:new Date()},{transaction});
  else request=await ProjectInstallmentRequest.create({project_id:project.id,requested_by:req.user.id,months,first_due_date:first,total_amount:decimal(cents(project.deal_value)),notes,status:'pending'},{transaction});
  const admins=await User.findAll({where:{role:'admin',is_active:true},attributes:['id'],transaction});
  const title='Pengajuan Cicilan Proyek';const body=`${project.project_code}: ${months} cicilan, total Rp${project.deal_value}. Menunggu persetujuan Admin.`;
  for(const admin of admins)await notify(admin.id,title,body,'system',transaction);
  return {request,project,admins:admins.map(x=>x.id),title,body};
 });
 await Promise.allSettled(state.admins.map(adminId=>push(adminId,state.title,state.body)));
 res.status(201).json(await shape(state.request,state.project));
}));
router.get('/pending',roles('admin'),wrap(async(req,res)=>{
 const rows=await ProjectInstallmentRequest.findAll({where:{status:'pending'},order:[['created_at','ASC'],['id','ASC']],limit:100});
 const response=[];
 for(const request of rows){
  const project=await Project.findByPk(request.project_id);if(!project)continue;
  const row=await shape(request,project);
  const agent=await User.findByPk(project.agent_id);
  row.agentCode=agent?.agent_code||`ID-${project.agent_id}`;
  response.push(row);
 }
 res.json(response);
}));
router.get('/projects/:projectId',wrap(async(req,res)=>{
 const project=await Project.findByPk(id(req.params.projectId));canOwn(req,project);
 const request=await ProjectInstallmentRequest.findOne({where:{project_id:project.id}});
 if(!request)return res.status(204).end();
 res.json(await shape(request,project));
}));
router.post('/:requestId/review',roles('admin'),wrap(async(req,res)=>{
 const requestId=id(req.params.requestId);
 const decision=req.body.decision;
 if(!['approve','reject'].includes(decision))throw fail(400,'Keputusan harus approve atau reject');
 const reason=decision==='reject'?(optional(req.body.reason,500)||'Rencana cicilan perlu direvisi'):null;
 const state=await db.transaction(async transaction=>{
  const request=await ProjectInstallmentRequest.findByPk(requestId,{transaction,lock:transaction.LOCK.UPDATE});
  if(!request)throw fail(404,'Pengajuan tidak ditemukan');
  const project=await Project.findByPk(request.project_id,{transaction,lock:transaction.LOCK.UPDATE});
  if(!project||project.status!=='deal')throw fail(409,'Proyek bukan lagi Deal');
  if(request.status!=='pending')throw fail(409,'Pengajuan sudah diproses');
  const rows=makeMonthlyTerms(Number(request.months),request.total_amount,request.first_due_date);
  if(decision==='approve'&&rows.some(row=>row.due_date<dateWib()))throw fail(409,'Tanggal cicilan pertama telah lewat; tolak rencana ini agar agen dapat mengajukan jadwal baru');
  if(cents(project.deal_value)!==cents(request.total_amount))throw fail(409,'Nilai Deal berubah sejak pengajuan; agen perlu mengajukan ulang');
  if(decision==='approve'){
   const invoices=await Invoice.findAll({where:{project_id:project.id},transaction});
   if(invoices.length)throw fail(409,'Proyek sudah memiliki invoice; tidak boleh membuat tagihan ganda');
   for(const row of rows){
    const invoice=await Invoice.create({invoice_number:code('INV'),project_id:project.id,created_by:req.user.id,
     invoice_type:'termin',total_amount:row.amount,invoice_date:dateWib(),due_date:row.due_date,status:'unpaid',
     notes:`Cicilan ${row.installment_number}/${request.months} proyek ${project.project_code} (rencana #${request.id})`},{transaction});
    await ProjectInstallmentTerm.create({request_id:request.id,invoice_id:invoice.id,installment_number:row.installment_number,due_date:row.due_date,amount:row.amount},{transaction});
   }
  }
  await request.update({status:decision==='approve'?'approved':'rejected',reviewed_by:req.user.id,reviewed_at:new Date(),rejection_reason:reason,updated_at:new Date()},{transaction});
  const title=decision==='approve'?'Cicilan Disetujui':'Cicilan Ditolak';
  const body=decision==='approve'?`Jadwal ${request.months} cicilan proyek ${project.project_code} disetujui. Invoice bulanan telah dibuat.`:`Rencana cicilan ${project.project_code} ditolak: ${reason}`;
  await notify(request.requested_by,title,body,'system',transaction);
  return {request,project,title,body};
 });
 await push(state.request.requested_by,state.title,state.body).catch(()=>{});
 res.json(await shape(state.request,state.project));
}));
module.exports=router;
