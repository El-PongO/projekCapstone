const {fail,date}=require('../utils/common');
const {cents,decimal,schedule}=require('./installments');
const MAX_MONTHS=12;
function makeMonthlyTerms(months,amount,firstDueDate){
 if(!Number.isSafeInteger(months)||months<2||months>MAX_MONTHS)
  throw fail(400,'Jumlah cicilan harus 2 sampai 12 bulan');
 date(firstDueDate);
 const total=cents(amount);
 if(total<=0n)throw fail(400,'Nilai proyek harus positif');
 const rows=schedule(months,total,firstDueDate);
 if(rows.reduce((sum,row)=>sum+cents(row.amount),0n)!==total)
  throw fail(500,'Total cicilan tidak sama dengan nilai proyek');
 return rows;
}
module.exports={MAX_MONTHS,makeMonthlyTerms};
