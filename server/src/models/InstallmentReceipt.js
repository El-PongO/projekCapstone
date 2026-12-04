const { DataTypes } = require("sequelize");
const sequelize = require("../config/database");
module.exports = sequelize.define("InstallmentReceipt", {
  id: { type: DataTypes.BIGINT.UNSIGNED, primaryKey: true, autoIncrement: true },
  invoice_id: DataTypes.BIGINT.UNSIGNED,
  project_id: DataTypes.BIGINT.UNSIGNED,
  uploaded_by: DataTypes.BIGINT.UNSIGNED,
  original_filename: DataTypes.STRING(255),
  file_path: DataTypes.STRING(500),
  note: DataTypes.STRING(255),
  created_at: DataTypes.DATE
}, { tableName: "installment_receipts", timestamps: false, freezeTableName: true });