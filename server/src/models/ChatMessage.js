const { DataTypes } = require('sequelize');
const sequelize = require('../config/database');

module.exports = sequelize.define('ChatMessage', {
  id: { type: DataTypes.BIGINT.UNSIGNED, primaryKey: true, autoIncrement: true },
  conversation_id: { type: DataTypes.BIGINT.UNSIGNED, allowNull: false },
  sender_id: { type: DataTypes.BIGINT.UNSIGNED, allowNull: false },
  body: { type: DataTypes.STRING(4000), allowNull: false },
  created_at: { type: DataTypes.DATE(3), allowNull: false }
}, { tableName: 'chat_messages', timestamps: false });
