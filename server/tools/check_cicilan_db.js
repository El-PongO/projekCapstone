// Diagnostik READ-ONLY. Jalankan dari root folder server: node tools/check_cicilan_db.js
// Tidak membuat/mengubah tabel atau mencetak password database.
require('dotenv').config();
const db = require('../src/config/database');
const { QueryTypes } = require('sequelize');
const { ProjectInstallmentRequest, ProjectInstallmentTerm } = require('../src/models');

const expected = {
  project_installment_requests: [
    'id', 'project_id', 'requested_by', 'months', 'first_due_date',
    'total_amount', 'notes', 'status', 'rejection_reason',
    'reviewed_by', 'reviewed_at', 'created_at', 'updated_at'
  ],
  project_installment_terms: [
    'id', 'request_id', 'invoice_id', 'installment_number', 'due_date', 'amount'
  ]
};

(async () => {
  let good = true;
  try {
    await db.authenticate();
    const [row] = await db.query('SELECT DATABASE() AS active_database', {type: QueryTypes.SELECT});
    console.log('Database aktif backend:', row.active_database);
    console.log('DB_HOST:', process.env.DB_HOST || '127.0.0.1', 'DB_PORT:', process.env.DB_PORT || 3306);
    for (const [table, columns] of Object.entries(expected)) {
      const rows = await db.query(
        'SELECT COLUMN_NAME AS name FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = :table',
        { replacements: {table}, type: QueryTypes.SELECT }
      );
      if (!rows.length) {
        console.log('TIDAK ADA TABEL:', table);
        good = false;
        continue;
      }
      const actual = new Set(rows.map(r=>r.name));
      const missing=columns.filter(c=>!actual.has(c));
      if (missing.length) {console.log('KOLOM KURANG:',table,missing.join(', '));good=false;}
      else console.log('OK tabel dan kolom:',table);
    }
    if (good) {
      await ProjectInstallmentRequest.findOne({attributes:['id'],order:[['id','DESC']]});
      await ProjectInstallmentTerm.findOne({attributes:['id'],order:[['id','DESC']]});
      console.log('OK query Sequelize model cicilan');
      console.log('Jika Android masih HTTP 500, cek log [API] GET /api/project-installments/projects/{id} 500 pada backend yang AKTIF.');
    } else {
      console.log('PERBAIKAN: Backup DB; pilih database aktif di SQLyog; jalankan server/db/upgrade_project_installment_requests.sql.');
      console.log('Jika tabel sudah ada tetapi kolom kurang, periksa struktur dulu; jangan drop tabel yang berisi data.');
    }
  } catch(e) {
    console.error('GAGAL query cicilan:',e.message);
    good = false;
  } finally {
    await db.close();
    if(!good)process.exitCode=1;
  }
})();
