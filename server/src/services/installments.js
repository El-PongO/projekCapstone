const {fail,date}=require('../utils/common');

const MAX_INSTALLMENTS=10000;

function cents(value) {
 const text=String(value);
 if(!/^\d+(?:\.\d{1,2})?$/.test(text))throw fail(400,'Nominal harus memiliki maksimal 2 angka desimal');
 const [whole,fraction='']=text.split('.');
 return BigInt(whole)*100n+BigInt(fraction.padEnd(2,'0'));
}
function decimal(value) {
 return `${value/100n}.${String(value%100n).padStart(2,'0')}`;
}
function totalPayments(rows) {
 return rows.reduce((sum,row)=>sum+cents(row.amount_paid),0n);
}
function monthlyDate(first,index) {
 date(first);
 const [year,month,day]=first.split('-').map(Number);
 const absolute=year*12+month-1+index;
 const y=Math.floor(absolute/12),m=absolute%12+1;
 if(y<1000||y>9999)throw fail(400,'Tanggal cicilan di luar rentang tanggal MySQL');
 const days=new Date(Date.UTC(y,m,0)).getUTCDate();
 return `${String(y).padStart(4,'0')}-${String(m).padStart(2,'0')}-${String(Math.min(day,days)).padStart(2,'0')}`;
}
function schedule(months,remaining,dueDate) {
 if(!Number.isSafeInteger(months)||months<2||months>MAX_INSTALLMENTS)
  throw fail(400,`Jumlah bulan harus bilangan bulat antara 2 dan ${MAX_INSTALLMENTS}`);
 if(remaining<=0n)throw fail(409,'Invoice sudah lunas; tidak ada saldo untuk dicicil');
 if(BigInt(months)>remaining)throw fail(400,'Jumlah bulan melebihi saldo dalam satuan sen; cicilan tidak boleh nol');
 monthlyDate(dueDate,months-1);
 const base=remaining/BigInt(months),extra=remaining%BigInt(months);
 return Array.from({length:months},(_,index)=>({
  installment_number:index+1,
  due_date:monthlyDate(dueDate,index),
  amount:decimal(base+(BigInt(index)<extra?1n:0n))
 }));
}
function planJson(plan,installments,paid) {
 let available=paid-cents(plan.paid_before_plan);
 if(available<0n)throw fail(409,'Riwayat pembayaran sebelum rencana cicilan tidak konsisten');
 return {
  id:plan.id,months:plan.months,
  installments:installments.map(row=>{
   const value=cents(row.amount),allocated=available<value?available:value;
   available-=allocated;
   return {id:row.id,installment_number:row.installment_number,due_date:row.due_date,
    amount:decimal(value),paid_amount:decimal(allocated),
    status:allocated===0n?'unpaid':allocated===value?'paid':'partial'};
  })
 };
}
module.exports={cents,decimal,totalPayments,schedule,planJson};
