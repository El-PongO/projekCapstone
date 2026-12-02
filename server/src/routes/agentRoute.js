const r=require('express').Router(),bcrypt=require('bcryptjs');
const db=require('../config/database');
const {User,AgentHierarchy}=require('../models');
const {auth,roles}=require('../middleware/auth');
const {wrap,fail,id,nonempty,optional,pct,page,safeUser,Op,enumValue}=require('../utils/common');
const {children}=require('../services/access');
const {Transaction}=require('sequelize');
// All hierarchy writers lock uplines in the same order, including empty teams.
async function lockUplines(transaction){
 return User.findAll({where:{role:'upline'},order:[['id','ASC']],transaction,lock:transaction.LOCK.UPDATE});
}
function assignmentId(value){
 if(!((typeof value==='number'&&Number.isSafeInteger(value))||(typeof value==='string'&&/^[1-9]\d*$/.test(value))))throw fail(400,'ID tidak valid');
 return id(value);
}
function adminUser(user){
 return {...safeUser(user),deactivationReason:user.deactivation_reason||null};
}
r.use(auth);
r.get('/',roles('admin'),wrap(async(req,res)=>{
 const where={};if(req.query.role)where.role=enumValue(req.query.role,['admin','upline','downline']);
 const agents=await db.transaction({isolationLevel:Transaction.ISOLATION_LEVELS.REPEATABLE_READ},async transaction=>{
  const rows=await User.findAll({where,attributes:{exclude:['password','fcm_token']},order:[['id','ASC']],...page(req),transaction});
  const downlineIds=rows.filter(u=>u.role==='downline').map(u=>Number(u.id));
  const relations=downlineIds.length?await AgentHierarchy.findAll({where:{depth:1,downline_id:{[Op.in]:downlineIds}},transaction}):[];
  const parents=new Map(relations.map(x=>[Number(x.downline_id),Number(x.upline_id)]));
  return rows.map(u=>u.role==='downline'?{...adminUser(u),uplineId:parents.get(Number(u.id))??null}:adminUser(u));
 });
 res.json(agents);
}));
r.post('/',roles('admin'),wrap(async(req,res)=>{
 const role=enumValue(req.body.role,['upline','downline']);
 const email=nonempty(req.body.email);
 const password=nonempty(req.body.password,72);
 if(password.length<8)throw fail(400,'Password minimal 8 karakter');
 const parentId=req.body.uplineId==null?null:id(req.body.uplineId);
 if(role==='upline'&&parentId!==null)throw fail(400,'Upline tidak boleh memiliki parent Upline dalam model ini');
 const u=await db.transaction(async transaction=>{
  await User.findAll({where:{role:'admin'},order:[['id','ASC']],transaction,lock:transaction.LOCK.UPDATE});
  if(parentId!==null){const uplines=await lockUplines(transaction);const parent=uplines.find(x=>Number(x.id)===parentId);if(!parent||!parent.is_active)throw fail(400,'Upline tidak valid');}
  const prefix=role==='upline'?'UPL':'DNL';
  const agents=await User.findAll({where:{},attributes:['agent_code'],transaction});
  const largest=agents.reduce((max,agent)=>{
   const match=new RegExp(`^${prefix}-(\\d+)$`,'i').exec(agent.agent_code);
   return match?Math.max(max,Number(match[1])):max;
  },0);
  if(!Number.isSafeInteger(largest+1))throw fail(409,'Nomor kode agen telah habis');
  const agentCode=`${prefix}-${String(largest+1).padStart(3,'0')}`;
  if(agentCode.length>20)throw fail(409,'Nomor kode agen telah habis');
  const user=await User.create({agent_code:agentCode,name:nonempty(req.body.name),email,password:await bcrypt.hash(password,12),phone_number:optional(req.body.phoneNumber,20),role,agent_type:enumValue(req.body.agentType||'external',['internal','external']),rate_value_percent:pct(req.body.ratePercent??0),is_active:true},{transaction});
  if(parentId)await AgentHierarchy.create({upline_id:parentId,downline_id:user.id,depth:1},{transaction});return user;
 });res.status(201).json(adminUser(u));
}));
r.patch('/:id',roles('admin'),wrap(async(req,res)=>{
 const u=await User.findByPk(id(req.params.id));if(!u)throw fail(404,'Agen tidak ditemukan');
 const x={};
 if(req.body.name!==undefined)x.name=nonempty(req.body.name);
 if(req.body.email!==undefined)x.email=nonempty(req.body.email);
 if(req.body.phoneNumber!==undefined)x.phone_number=optional(req.body.phoneNumber,20);
 if(req.body.agentType!==undefined)x.agent_type=enumValue(req.body.agentType,['internal','external']);
 if(req.body.ratePercent!==undefined)x.rate_value_percent=pct(req.body.ratePercent);
 if(req.body.isActive!==undefined){
  if(typeof req.body.isActive!=='boolean')throw fail(400,'isActive harus boolean');
  if(Number(u.id)===Number(req.user.id)&&req.body.isActive===false)throw fail(400,'Tidak boleh menonaktifkan akun sendiri');
  x.is_active=req.body.isActive;
  if(!req.body.isActive) {
   if(u.is_active||req.body.deactivationReason!==undefined)x.deactivation_reason=nonempty(req.body.deactivationReason,4000);
  } else x.deactivation_reason=null;
 }
 if(req.body.password!==undefined){const pass=nonempty(req.body.password,72);if(pass.length<8)throw fail(400,'Password minimal 8 karakter');x.password=await bcrypt.hash(pass,12);}
 await u.update(x);res.json(adminUser(u));
}));
r.put('/:id/upline',roles('admin'),wrap(async(req,res)=>{
 const downlineId=id(req.params.id);
 const parentId=req.body.uplineId==null?null:id(req.body.uplineId);
 await db.transaction(async transaction=>{
  const uplines=await lockUplines(transaction);
  const downline=await User.findByPk(downlineId,{transaction,lock:transaction.LOCK.UPDATE});if(!downline||downline.role!=='downline')throw fail(404,'Downline tidak ditemukan');
  if(parentId){const up=uplines.find(x=>Number(x.id)===parentId);if(!up||!up.is_active)throw fail(400,'Upline tidak ditemukan');}
  await AgentHierarchy.destroy({where:{downline_id:downlineId},transaction});
  if(parentId)await AgentHierarchy.create({upline_id:parentId,downline_id:downlineId,depth:1},{transaction});
 });res.json({ok:true,downlineId,uplineId:parentId});
}));
r.put('/:id/downlines',roles('admin'),wrap(async(req,res)=>{
 const uplineId=assignmentId(req.params.id);
 if(!req.body||!Array.isArray(req.body.downlineIds))throw fail(400,'downlineIds harus berupa array');
 const downlineIds=req.body.downlineIds.map(assignmentId);
 if(new Set(downlineIds).size!==downlineIds.length)throw fail(400,'downlineIds tidak boleh duplikat');
 await db.transaction(async transaction=>{
  const uplines=await lockUplines(transaction);
  const upline=uplines.find(x=>Number(x.id)===uplineId);
  if(!upline)throw fail(404,'Upline tidak ditemukan');
  if(!upline.is_active)throw fail(400,'Upline tidak aktif');
  const downlines=downlineIds.length?await User.findAll({where:{id:{[Op.in]:downlineIds}},order:[['id','ASC']],transaction,lock:transaction.LOCK.UPDATE}):[];
  if(downlines.length!==downlineIds.length||downlines.some(x=>x.role!=='downline'))throw fail(400,'Downline tidak valid');
  const current=await AgentHierarchy.findAll({where:{upline_id:uplineId},transaction,lock:transaction.LOCK.UPDATE});
  const selected=new Set(downlineIds);
  const currentIds=new Set(current.map(x=>Number(x.downline_id)));
  const removed=current.filter(x=>!selected.has(Number(x.downline_id))).map(x=>Number(x.downline_id));
  const added=downlineIds.filter(x=>!currentIds.has(x));
  if(removed.length)await AgentHierarchy.destroy({where:{upline_id:uplineId,downline_id:{[Op.in]:removed}},transaction});
  if(added.length){
   await AgentHierarchy.destroy({where:{downline_id:{[Op.in]:added}},transaction});
   await AgentHierarchy.bulkCreate(added.map(downline_id=>({upline_id:uplineId,downline_id,depth:1})),{transaction});
  }
 });
 res.json({ok:true,uplineId,downlineIds});
}));
r.get('/my-upline/info',roles('downline'),wrap(async(req,res)=>{
 const relation=await AgentHierarchy.findOne({where:{downline_id:req.user.id,depth:1}});
 if(!relation)return res.json({upline:null});
 const up=await User.findByPk(relation.upline_id);res.json({upline:up?{agentCode:up.agent_code,name:up.name}:null});
}));
module.exports=r;
