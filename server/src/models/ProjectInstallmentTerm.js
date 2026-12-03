const {DataTypes}=require('sequelize');
const db=require('../config/database');
module.exports=db.define('ProjectInstallmentTerm',{
 id:{type:DataTypes.BIGINT.UNSIGNED,primaryKey:true,autoIncrement:true},
 request_id:DataTypes.BIGINT.UNSIGNED,
 invoice_id:DataTypes.BIGINT.UNSIGNED,
 installment_number:DataTypes.INTEGER.UNSIGNED,
 due_date:DataTypes.DATEONLY,
 amount:DataTypes.DECIMAL(15,2)
},{tableName:'project_installment_terms',timestamps:false,freezeTableName:true});
