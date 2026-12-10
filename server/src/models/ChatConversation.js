const { DataTypes } = require('sequelize');
const sequelize = require('../config/database');

module.exports = sequelize.define('ChatConversation', {
  id: { type: DataTypes.BIGINT.UNSIGNED, primaryKey: true, autoIncrement: true },
  user_low_id: { type: DataTypes.BIGINT.UNSIGNED, allowNull: false },
  user_high_id: { type: DataTypes.BIGINT.UNSIGNED, allowNull: false },
  low_read_message_id: { type: DataTypes.BIGINT.UNSIGNED, allowNull: false, defaultValue: 0 },
  high_read_message_id: { type: DataTypes.BIGINT.UNSIGNED, allowNull: false, defaultValue: 0 }
}, { tableName: 'chat_conversations', timestamps: false });
