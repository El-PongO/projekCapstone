const {Router}=require('express'),db=require('../config/database');
const fs=require('fs'),path=require('path'),crypto=require('crypto'),multer=require('multer');
const {Invoice,Payment,InstallmentPlan,Installment,Project,Commission,CommissionPayout,User,AgentHierarchy}=require('../models');
const {auth,roles}=require('../middleware/auth');
const {wrap,fail,id,nonempty,optional,amount,date,enumValue,page,code,num,round,Op,dateWib}=require('../utils/common');
const {projectScope,findProject}=require('../services/access');
const {notify,push}=require('../services/notify');
const {cents,decimal,totalPayments,schedule,planJson}=require('../services/installments');
const {addPdfLetterhead}=require('../services/pdfLetterhead');
const invoices=Router(),payments=Router(),commissions=Router(),payouts=Router();
for(const r of [invoices,payments,commissions,payouts])r.use(auth);
async function getAllowedProjectIds(user){const list=await Project.findAll({where:await projectScope(user),attributes:['id']});return list.map(x=>x.id);}
// INVOICES
invoices.get('/',wrap(async(req,res)=>{
 const where=req.user.role==='admin'?{}:{project_id:{[Op.in]:await getAllowedProjectIds(req.user)}};
 res.json(await Invoice.findAll({where,order:[['invoice_date','DESC'],['id','DESC']],...page(req)}));
}));
invoices.post('/',roles('admin'),wrap(async(req,res)=>{
 const projectId=id(req.body.projectId),value=amount(req.body.totalAmount,true);
 const invoiceDate=date(req.body.invoiceDate||dateWib()),dueDate=date(req.body.dueDate);
 if(dueDate<invoiceDate)throw fail(400,'Jatuh tempo harus setelah tanggal invoice');
 const invoice=await db.transaction(async transaction=>{
  const p=await Project.findByPk(projectId,{transaction,lock:transaction.LOCK.UPDATE});
  if(!p||p.status!=='deal')throw fail(409,'Invoice hanya untuk proyek Deal');
  const prior=await Invoice.findAll({where:{project_id:projectId},transaction});
  const invoiced=prior.reduce((s,x)=>s+num(x.total_amount),0);
  if(round(invoiced+value)>round(num(p.deal_value)))throw fail(409,'Total invoice melebihi nilai Deal');
  return Invoice.create({invoice_number:nonempty(req.body.invoiceNumber||code('INV'),50),project_id:p.id,created_by:req.user.id,invoice_type:enumValue(req.body.invoiceType||'full',['dp','termin','final','full']),total_amount:value,invoice_date:invoiceDate,due_date:dueDate,status:'unpaid',notes:optional(req.body.notes,4000)},{transaction});
 });res.status(201).json(invoice);
}));
invoices.get('/:id',wrap(async(req,res)=>{
 const result=await db.transaction(async transaction=>{
  const x=await Invoice.findByPk(id(req.params.id),{transaction,lock:transaction.LOCK.UPDATE});
  if(!x)throw fail(404,'Invoice tidak ditemukan');
  await findProject(req.user,x.project_id,false,transaction);
  const rows=await Payment.findAll({where:{invoice_id:x.id},order:[['payment_date','ASC'],['id','ASC']],transaction});
  const paid=totalPayments(rows);
  const plan=await InstallmentPlan.findOne({where:{invoice_id:x.id},transaction});
  const installments=plan?await Installment.findAll({where:{installment_plan_id:plan.id},order:[['installment_number','ASC']],transaction}):[];
  return {invoice:x,payments:rows,paidAmount:Number(decimal(paid)),installmentPlan:plan?planJson(plan,installments,paid):null};
 });
 res.json(result);
}));
invoices.post('/:id/installment-plan',roles('admin'),wrap(async(req,res)=>{
 const invoiceId=id(req.params.id),months=req.body.months;
 const result=await db.transaction(async transaction=>{
  const invoice=await Invoice.findByPk(invoiceId,{transaction,lock:transaction.LOCK.UPDATE});
  if(!invoice)throw fail(404,'Invoice tidak ditemukan');
  if(await InstallmentPlan.findOne({where:{invoice_id:invoice.id},transaction}))throw fail(409,'Rencana cicilan invoice sudah ada');
  const payments=await Payment.findAll({where:{invoice_id:invoice.id},transaction});
  const paid=totalPayments(payments),remaining=cents(invoice.total_amount)-paid;
  const rows=schedule(months,remaining,invoice.due_date);
  const plan=await InstallmentPlan.create({invoice_id:invoice.id,months,paid_before_plan:decimal(paid)},{transaction});
  await Installment.bulkCreate(rows.map(row=>({...row,installment_plan_id:plan.id})),{transaction});
  const installments=await Installment.findAll({where:{installment_plan_id:plan.id},order:[['installment_number','ASC']],transaction});
  return planJson(plan,installments,paid);
 });
 res.status(201).json(result);
}));
function installmentSchedule(remaining,count,firstDue){
 const base=Math.floor(remaining*100/count)/100;let left=round(remaining);
 return Array.from({length:count},(_,i)=>{
  const d=new Date(firstDue+'T00:00:00Z');d.setUTCMonth(d.getUTCMonth()+i);
  const value=i===count-1?left:base;left=round(left-value);
  return {no:i+1,dueDate:d.toISOString().slice(0,10),amount:value};
 });
}
function drawInstallmentAgreement(pdf,{invoice,project,paid,schedule}){
 const {formatRupiah:money}=require('../services/moneyPresentation');
 addPdfLetterhead(pdf);
 pdf.fontSize(18).text('INSTALLMENT AGREEMENT',{align:'center'}).moveDown(.3);
 pdf.fontSize(10).fillColor('#000').moveDown();
 const rows=[['Invoice number',invoice.invoice_number],['Project',project?`${project.project_code} - ${project.client_name}`:'-'],['Invoice date',String(invoice.invoice_date)],['Invoice total',money(invoice.total_amount)],['Already paid',money(paid)],['Remaining balance',money(round(num(invoice.total_amount)-paid))]];
 rows.forEach(([k,v])=>pdf.fontSize(11).text(`${k}: `,{continued:true}).font('Helvetica-Bold').text(String(v)).font('Helvetica'));
 pdf.moveDown().fontSize(12).font('Helvetica-Bold').text('Payment schedule').font('Helvetica').moveDown(.3);
 const x=pdf.page.margins.left;let y=pdf.y;
 const row=(a,b,c,bold)=>{pdf.font(bold?'Helvetica-Bold':'Helvetica').fontSize(10).text(a,x,y,{width:60}).text(b,x+70,y,{width:150}).text(c,x+230,y,{width:200,align:'right'});y+=18;};
 row('No','Due date','Amount',true);
 schedule.forEach(s=>{
  if(y+18>pdf.page.height-pdf.page.margins.bottom){pdf.addPage();y=pdf.y;row('No','Due date','Amount',true);}
  row(String(s.no),s.dueDate,money(s.amount));
 });
 pdf.font('Helvetica').fontSize(10).text('The client agrees to pay each installment in full by its due date. Each payment is recorded by Integra Agency as it is received, and the invoice is settled once all installments are paid.',x,y+10,{width:430});
 pdf.moveDown(4);let top=pdf.y+10;
 if(top+110>pdf.page.height-pdf.page.margins.bottom){pdf.addPage();top=pdf.y;}
 [['Client',project?project.client_name:''],['Integra Agency','Authorized signatory']].forEach(([title,name],i)=>{
  const left=x+i*240;
  pdf.fontSize(10).text(title,left,top,{width:200});
  pdf.moveTo(left,top+70).lineTo(left+200,top+70).stroke();
  pdf.text(name,left,top+75,{width:200}).text('Date: ____________________',left,top+95,{width:200});
 });
}
invoices.get('/:id/installment-agreement',roles('admin'),wrap(async(req,res)=>{
 const invoice=await Invoice.findByPk(id(req.params.id));if(!invoice)throw fail(404,'Invoice tidak ditemukan');
 const rows=await Payment.findAll({where:{invoice_id:invoice.id}});
 const paid=round(rows.reduce((s,p)=>s+num(p.amount_paid),0)),remaining=round(num(invoice.total_amount)-paid);
 if(remaining<=0)throw fail(409,'Invoice sudah lunas');
 const count=Number(req.query.installments);if(!Number.isInteger(count)||count<2||count>12)throw fail(400,'Jumlah cicilan harus 2 sampai 12');
 if(Math.floor(remaining*100/count)<1)throw fail(400,'Sisa tagihan terlalu kecil untuk jumlah cicilan ini');
 const firstDue=date(req.query.firstDueDate);
 const project=await Project.findByPk(invoice.project_id);
 const PDFDocument=require('pdfkit');
 res.set('Content-Type','application/pdf');res.set('Content-Disposition',`attachment; filename="installment-${invoice.invoice_number}.pdf"`);
 const pdf=new PDFDocument({size:'A4',margin:50});pdf.pipe(res);
 drawInstallmentAgreement(pdf,{invoice,project,paid,schedule:installmentSchedule(remaining,count,firstDue)});
 pdf.end();
}));
// PAYMENTS = uang diterima dari klien (Admin saja membuat)
payments.get('/',wrap(async(req,res)=>{const where=req.user.role==='admin'?{}:{project_id:{[Op.in]:await getAllowedProjectIds(req.user)}};res.json(await Payment.findAll({where,order:[['payment_date','DESC']],...page(req)}));}));
payments.post('/',roles('admin'),wrap(async(req,res)=>{
 const invoiceId=id(req.body.invoiceId),value=amount(req.body.amountPaid,true),valueCents=cents(req.body.amountPaid),paymentDate=date(req.body.paymentDate||dateWib());
 const payment=await db.transaction(async transaction=>{
  const i=await Invoice.findByPk(invoiceId,{transaction,lock:transaction.LOCK.UPDATE});if(!i)throw fail(404,'Invoice tidak ditemukan');
  const previous=await Payment.findAll({where:{invoice_id:i.id},transaction});const paid=totalPayments(previous);
  if(paid+valueCents>cents(i.total_amount))throw fail(409,'Total pembayaran melebihi invoice');
  const status=paid+valueCents===cents(i.total_amount)?'paid':'partial';
  const record=await Payment.create({project_id:i.project_id,invoice_id:i.id,payment_receipt_no:nonempty(req.body.receiptNumber||code('PAY'),50),amount_paid:value,payment_date:paymentDate,payment_method:nonempty(req.body.paymentMethod,50),payment_status:status,due_date:i.due_date},{transaction});
  await i.update({status},{transaction});return record;
 });res.status(201).json(payment);
}));
// COMMISSIONS = hak agen, Admin menentukan approval
commissions.get('/',wrap(async(req,res)=>{
 let where=req.user.role==='admin'?{}:{agent_id:req.user.id};
 let project=null;
 if(req.query.projectId){
  project=await findProject(req.user,req.query.projectId);
  where.project_id=project.id;
  if(req.user.role==='upline'&&Number(project.agent_id)!==Number(req.user.id)){
   where.agent_id={[Op.in]:[Number(req.user.id),Number(project.agent_id)]};
  }
 }
 if(req.query.status)where.payout_status=enumValue(req.query.status,['pending','approved','paid']);
 const rows=await Commission.findAll({where,order:[['created_at','DESC'],['id','DESC']],...page(req)});
 res.json(rows.map(c=>({...c.toJSON(),canSchedule:!!project&&req.user.role==='upline'&&Number(project.agent_id)!==Number(req.user.id)&&Number(c.agent_id)===Number(project.agent_id)&&c.payout_status!=='paid'})));
}));
commissions.patch('/:id/planned-date',roles('upline'),wrap(async(req,res)=>{
 const plannedDate=date(req.body.plannedDate);
 const result=await db.transaction(async transaction=>{
  const c=await Commission.findByPk(id(req.params.id),{transaction,lock:transaction.LOCK.UPDATE});
  if(!c)throw fail(404,'Komisi tidak ditemukan');
  const project=await Project.findByPk(c.project_id,{transaction});
  if(!project||Number(project.agent_id)!==Number(c.agent_id))throw fail(403,'Hanya komisi pemilik proyek downline yang dapat dijadwalkan');
  const relation=await AgentHierarchy.findOne({where:{upline_id:req.user.id,downline_id:c.agent_id,depth:1},transaction});
  if(!relation)throw fail(403,'Downline tidak berada di bawah upline ini');
  if(c.payout_status==='paid')throw fail(409,'Komisi sudah dibayar');
  await c.update({planned_payout_date:plannedDate},{transaction});
  const title='Rencana Pembayaran Komisi';
  const message=`Komisi proyek ${project.project_code} direncanakan dibayar ${plannedDate}; pencairan tetap dicatat admin`;
  const admins=await User.findAll({where:{role:'admin',is_active:true},attributes:['id'],transaction});
  const recipients=[...new Set([Number(c.agent_id),...admins.map(x=>Number(x.id))])];
  for(const recipient of recipients)await notify(recipient,title,message,'commission',transaction);
  return {commission:c,recipients,title,message};
 });
 await Promise.allSettled(result.recipients.map(recipient=>push(recipient,result.title,result.message)));
 res.json(result.commission);
}));
commissions.get('/:id',wrap(async(req,res)=>{
 const c=await Commission.findByPk(id(req.params.id));if(!c||req.user.role!=='admin'&&Number(c.agent_id)!==Number(req.user.id))throw fail(404,'Komisi tidak ditemukan');
 const rows=await CommissionPayout.findAll({where:{commission_id:c.id}});
 res.json({commission:c,paidAmount:round(rows.reduce((s,p)=>s+num(p.amount_paid),0)),payouts:rows});
}));
commissions.post('/:id/approve',roles('admin'),wrap(async(req,res)=>{
 const result=await db.transaction(async transaction=>{
  const c=await Commission.findByPk(id(req.params.id),{transaction,lock:transaction.LOCK.UPDATE});
  if(!c)throw fail(404,'Komisi tidak ditemukan');
  if(c.payout_status!=='pending')throw fail(409,'Komisi sudah diproses');
  const project=await Project.findByPk(c.project_id,{transaction,lock:transaction.LOCK.UPDATE});
  if(!project||project.status!=='deal')throw fail(409,'Hanya komisi proyek Deal yang dapat disetujui');
  if(project.execution_stage!=='completed')throw fail(409,'Komisi menunggu agen pemilik menandai proyek selesai');
  const bills=await Invoice.findAll({where:{project_id:c.project_id},transaction,lock:transaction.LOCK.UPDATE});
  if(!bills.length)throw fail(409,'Komisi belum dapat disetujui: invoice proyek belum tersedia');
  if(round(bills.reduce((sum,b)=>sum+num(b.total_amount),0))<round(num(project.deal_value)))throw fail(409,'Total invoice belum mencakup nilai Deal proyek');
  const receipt=await Payment.findAll({where:{invoice_id:{[Op.in]:bills.map(b=>b.id)}},transaction});
  const paid=new Map();for(const p of receipt)paid.set(Number(p.invoice_id),(paid.get(Number(p.invoice_id))||0)+num(p.amount_paid));
  // Kebijakan konservatif: semua invoice proyek harus lunas sebelum komisi approved.
  if(bills.some(b=>b.status!=='paid'||round(paid.get(Number(b.id))||0)<round(num(b.total_amount))))
   throw fail(409,'Komisi menunggu pelunasan dan verifikasi seluruh invoice klien');
  await c.update({payout_status:'approved'},{transaction});
  await notify(c.agent_id,'Komisi Disetujui',`Komisi proyek ${c.project_id} disetujui`,'commission',transaction);
  return {commission:c,agentId:c.agent_id};
 });
 await push(result.agentId,'Komisi Disetujui','Komisi Anda sudah disetujui');
 res.json(result.commission);
}));
// COMMISSION PAYOUTS = uang keluar untuk agen
const uploadDir=path.resolve(__dirname,'../../uploads/receipts');fs.mkdirSync(uploadDir,{recursive:true});
const mimeExt={'application/pdf':'.pdf','image/png':'.png','image/jpeg':'.jpg'};
const upload=multer({storage:multer.diskStorage({destination:uploadDir,filename:(req,file,cb)=>cb(null,crypto.randomBytes(18).toString('hex')+mimeExt[file.mimetype])}),limits:{fileSize:5*1024*1024},fileFilter:(req,file,cb)=>mimeExt[file.mimetype]?cb(null,true):cb(fail(400,'File harus PDF/PNG/JPG'))});

payouts.get('/proof/:filename/download',wrap(async(req,res)=>{
 const filename=path.basename(req.params.filename);
 const location=path.join(uploadDir,filename);
 if(!fs.existsSync(location))throw fail(404,'Bukti transfer tidak ditemukan');
 res.download(location,filename);
}));

payouts.get('/',roles('admin'),wrap(async(req,res)=>res.json(await CommissionPayout.findAll({order:[['payout_date','DESC']],...page(req)}))));
payouts.post('/',roles('admin'),upload.single('file'),wrap(async(req,res)=>{
 const commissionId=id(req.body.commissionId),value=amount(req.body.amountPaid,true),payoutDate=date(req.body.payoutDate||dateWib());
 const receiptPath=req.file?`receipts/${req.file.filename}`:null;
 const rawNotes=optional(req.body.notes,4000)||'';
 const notes=receiptPath?`${rawNotes} [PROOF:${receiptPath}]`.trim():rawNotes;
 const outcome=await db.transaction(async transaction=>{
  const c=await Commission.findByPk(commissionId,{transaction,lock:transaction.LOCK.UPDATE});
  if(!c)throw fail(404,'Komisi tidak ditemukan');if(c.payout_status!=='approved')throw fail(409,'Komisi harus Approved dan belum Paid');
  const previous=await CommissionPayout.findAll({where:{commission_id:c.id},transaction});const paid=round(previous.reduce((s,p)=>s+num(p.amount_paid),0));
  if(round(paid+value)>round(num(c.total_commission_amount)))throw fail(409,'Pencairan melebihi komisi disetujui');
  const pay=await CommissionPayout.create({commission_id:c.id,payout_number:nonempty(req.body.payoutNumber||code('CPO'),50),amount_paid:value,payout_date:payoutDate,payment_method:nonempty(req.body.paymentMethod||'Transfer Bank',50),reference_number:optional(req.body.referenceNumber,100),recorded_by:req.user.id,notes},{transaction});
  if(round(paid+value)===round(num(c.total_commission_amount)))await c.update({payout_status:'paid',payout_date:new Date()},{transaction});
  await notify(c.agent_id,'Pencairan Komisi',`Komisi sebesar ${value} dicairkan`,'commission',transaction);
  return {payout:pay,agentId:c.agent_id};
 });await push(outcome.agentId,'Pencairan Komisi',`Pencairan komisi ${value} tercatat`);
 res.status(201).json(outcome.payout);
}));
module.exports={invoices,payments,commissions,payouts};
