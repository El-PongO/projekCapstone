const {DataTypes}=require('sequelize');
const sequelize=require('../config/database');
module.exports=sequelize.define('Installment',{
 id:{type:DataTypes.BIGINT.UNSIGNED,primaryKey:true,autoIncrement:true},
 installment_plan_id:DataTypes.BIGINT.UNSIGNED,
 installment_number:DataTypes.INTEGER.UNSIGNED,
 due_date:DataTypes.DATEONLY,
 amount:DataTypes.DECIMAL(15,2)
},{tableName:'installments',timestamps:false,freezeTableName:true});
