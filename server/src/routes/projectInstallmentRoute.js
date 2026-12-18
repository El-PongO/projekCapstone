const {Router}=require('express');
const fs=require('fs'),path=require('path'),crypto=require('crypto'),multer=require('multer');
const db=require('../config/database');
const {User,Project,Invoice,ProjectInstallmentRequest,ProjectInstallmentTerm,InstallmentReceipt}=require('../models');
const {auth,roles}=require('../middleware/auth');
const {wrap,fail,id,date,dateWib,optional,code,Op}=require('../utils/common');
const {cents,decimal}=require('../services/installments');
const {makeMonthlyTerms}=require('../services/projectInstallmentCalculator');
const {notify,push}=require('../services/notify');
const {formatRupiah}=require('../services/moneyPresentation');
const router=Router();
router.use(auth);
const money=v=>Number(decimal(cents(v)));
// Bukti pembayaran cicilan: PDF/PNG/JPG maksimal 5MB, disimpan privat di uploads/receipts.
const uploadDir=path.resolve(__dirname,'../../uploads/receipts');fs.mkdirSync(uploadDir,{recursive:true});
const mimeExt={'application/pdf':'.pdf','image/png':'.png','image/jpeg':'.jpg'};
const upload=multer({storage:multer.diskStorage({destination:uploadDir,filename:(req,file,cb)=>cb(null,crypto.randomBytes(18).toString('hex')+mimeExt[file.mimetype])}),limits:{fileSize:5*1024*1024},fileFilter:(req,file,cb)=>mimeExt[file.mimetype]?cb(null,true):cb(fail(400,'File harus PDF/PNG/JPG'))});
function validContent(file){
 const header=Buffer.alloc(8);const fd=fs.openSync(file.path,'r');let got=0;
 try{got=fs.readSync(fd,header,0,8,0);}finally{fs.closeSync(fd);}
 const kind=file.mimetype;
 return (kind==='application/pdf'&&header.subarray(0,5).toString()==='%PDF-')||
  (kind==='image/png'&&header.subarray(0,8).equals(Buffer.from([137,80,78,71,13,10,26,10])))||
  (kind==='image/jpeg'&&got>=3&&header[0]===255&&header[1]===216&&header[2]===255);
}
const removeFile=file=>{try{fs.rmSync(file.path,{force:true});}catch(e){console.error('Gagal membersihkan upload:',e);}};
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
  const receipts=inv?await InstallmentReceipt.findAll({where:{invoice_id:inv.id},order:[['created_at','ASC'],['id','ASC']],transaction}):[];
  byNumber.set(Number(row.installment_number),{invoiceId:inv?.id||null,invoiceNumber:inv?.invoice_number||null,invoiceStatus:inv?.status||'unpaid',
   receipts:receipts.map(x=>({id:Number(x.id),filename:x.original_filename,note:x.note||'',uploadedBy:Number(x.uploaded_by),createdAt:x.created_at}))});
 }
 const periods=makeMonthlyTerms(Number(request.months),request.total_amount,request.first_due_date);
 return {
  id:Number(request.id),projectId:Number(project.id),projectCode:project.project_code,
  agentCode:null,totalAmount:money(request.total_amount),months:Number(request.months),
  firstDueDate:request.first_due_date,status:request.status,notes:request.notes||'',
  rejectionReason:request.rejection_reason||null,
  installments:periods.map(r=>({number:r.installment_number,dueDate:r.due_date,amount:Number(r.amount),...(byNumber.get(r.installment_number)||{invoiceId:null,invoiceNumber:null,invoiceStatus:null,receipts:[]})}))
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
  const title='Pengajuan Cicilan Proyek';const body=`${project.project_code}: ${months} cicilan, total ${formatRupiah(project.deal_value)}. Menunggu persetujuan Admin.`;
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
// Agen pemilik proyek (atau Admin) mengunggah bukti bayar untuk satu termin; Admin tetap yang mencatat pembayaran.
router.post('/invoices/:invoiceId/receipts',wrap(async(req,res,next)=>{
 const term=await ProjectInstallmentTerm.findOne({where:{invoice_id:id(req.params.invoiceId)}});
 if(!term)throw fail(404,'Termin cicilan tidak ditemukan');
 const request=await ProjectInstallmentRequest.findByPk(term.request_id);
 canOwn(req,await Project.findByPk(request.project_id));
 next();
}),upload.single('file'),wrap(async(req,res)=>{
 if(!req.file)throw fail(400,'File wajib dikirim sebagai multipart file');
 let state;
 try{
  if(!validContent(req.file))throw fail(400,'Konten file tidak sesuai tipe PDF/PNG/JPG');
  const note=optional(req.body.note,255);
  state=await db.transaction(async transaction=>{
   const term=await ProjectInstallmentTerm.findOne({where:{invoice_id:id(req.params.invoiceId)},transaction});
   if(!term)throw fail(404,'Termin cicilan tidak ditemukan');
   const request=await ProjectInstallmentRequest.findByPk(term.request_id,{transaction});
   const project=await Project.findByPk(request.project_id,{transaction,lock:transaction.LOCK.UPDATE});
   canOwn(req,project);
   const invoice=await Invoice.findByPk(term.invoice_id,{transaction,lock:transaction.LOCK.UPDATE});
   if(!invoice||invoice.status==='paid')throw fail(409,'Cicilan ini sudah lunas');
   const receipt=await InstallmentReceipt.create({invoice_id:invoice.id,project_id:project.id,uploaded_by:req.user.id,
    original_filename:path.basename(req.file.originalname).slice(0,255),file_path:'receipts/'+req.file.filename,note},{transaction});
   const title='Bukti Pembayaran Cicilan';const body=`${project.project_code}: bukti bayar cicilan ${term.installment_number}/${request.months} diunggah (${invoice.invoice_number}). Mohon diverifikasi.`;
   const admins=req.user.role==='admin'?[]:await User.findAll({where:{role:'admin',is_active:true},attributes:['id'],transaction});
   for(const admin of admins)await notify(admin.id,title,body,'system',transaction);
   return {receipt,admins:admins.map(x=>x.id),title,body};
  });
 }catch(e){removeFile(req.file);throw e;}
 await Promise.allSettled(state.admins.map(adminId=>push(adminId,state.title,state.body)));
 res.status(201).json({id:Number(state.receipt.id),filename:state.receipt.original_filename,note:state.receipt.note||'',uploadedBy:Number(state.receipt.uploaded_by),createdAt:state.receipt.created_at});
}));
router.get('/receipts/:receiptId/download',wrap(async(req,res)=>{
 const receipt=await InstallmentReceipt.findByPk(id(req.params.receiptId));
 if(!receipt)throw fail(404,'Bukti pembayaran tidak ditemukan');
 canOwn(req,await Project.findByPk(receipt.project_id));
 const location=path.join(uploadDir,path.basename(receipt.file_path));
 if(!fs.existsSync(location))throw fail(404,'File fisik tidak ditemukan');
 res.download(location,receipt.original_filename);
}));
router.post('/invoices/:invoiceId/decline',roles('admin'),wrap(async(req,res)=>{
 const invoiceId=id(req.params.invoiceId);
 const reason=optional(req.body.reason,500)||'Bukti pembayaran ditolak oleh Admin';
 const state=await db.transaction(async transaction=>{
  const invoice=await Invoice.findByPk(invoiceId,{transaction});
  if(!invoice)throw fail(404,'Invoice tidak ditemukan');
  const project=await Project.findByPk(invoice.project_id,{transaction});
  const receipts=await InstallmentReceipt.findAll({where:{invoice_id:invoiceId},transaction});
  if(receipts.length>0){
   const latest=receipts[receipts.length-1];
   await latest.update({note:`[DECLINED BY ADMIN]: ${reason}`},{transaction});
  }else{
   await InstallmentReceipt.create({
    invoice_id:invoice.id,project_id:project.id,uploaded_by:req.user.id,
    original_filename:'decline_notice.txt',file_path:'receipts/declined.txt',
    note:`[DECLINED BY ADMIN]: ${reason}`
   },{transaction});
  }
  const title='Pembayaran Cicilan Ditolak';
  const body=`Bukti pembayaran untuk invoice ${invoice.invoice_number} (proyek ${project.project_code}) ditolak: ${reason}`;
  await notify(project.agent_id,title,body,'system',transaction);
  return {invoice,project,title,body};
 });
 await Promise.allSettled(state.project.agent_id?[push(state.project.agent_id,state.title,state.body)]:[]);
 res.json({success:true,reason});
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
