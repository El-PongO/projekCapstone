const {DataTypes}=require('sequelize');
const sequelize=require('../config/database');
module.exports=sequelize.define('InstallmentPlan',{
 id:{type:DataTypes.BIGINT.UNSIGNED,primaryKey:true,autoIncrement:true},
 invoice_id:DataTypes.BIGINT.UNSIGNED,
 months:DataTypes.INTEGER.UNSIGNED,
 paid_before_plan:DataTypes.DECIMAL(15,2),
 created_at:DataTypes.DATE
},{tableName:'installment_plans',timestamps:false,freezeTableName:true});
