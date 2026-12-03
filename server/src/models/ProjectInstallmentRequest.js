const {DataTypes}=require('sequelize');
const db=require('../config/database');
module.exports=db.define('ProjectInstallmentRequest',{
 id:{type:DataTypes.BIGINT.UNSIGNED,primaryKey:true,autoIncrement:true},
 project_id:DataTypes.BIGINT.UNSIGNED,
 requested_by:DataTypes.BIGINT.UNSIGNED,
 months:DataTypes.INTEGER.UNSIGNED,
 first_due_date:DataTypes.DATEONLY,
 total_amount:DataTypes.DECIMAL(15,2),
 notes:DataTypes.STRING(500),
 status:DataTypes.ENUM('pending','approved','rejected'),
 rejection_reason:DataTypes.STRING(500),
 reviewed_by:DataTypes.BIGINT.UNSIGNED,
 reviewed_at:DataTypes.DATE,
 created_at:DataTypes.DATE,
 updated_at:DataTypes.DATE
},{tableName:'project_installment_requests',timestamps:false,freezeTableName:true});
