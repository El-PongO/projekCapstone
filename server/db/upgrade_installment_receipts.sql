-- BACKUP MySQL sebelum menjalankan. Pilih DB_NAME dari server/.env pada SQLyog.
-- Bukti pembayaran (struk/transfer) untuk setiap termin cicilan proyek. Jalankan SEKALI.
CREATE TABLE IF NOT EXISTS installment_receipts (
 id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
 invoice_id BIGINT UNSIGNED NOT NULL,
 project_id BIGINT UNSIGNED NOT NULL,
 uploaded_by BIGINT UNSIGNED NOT NULL,
 original_filename VARCHAR(255) NOT NULL,
 file_path VARCHAR(500) NOT NULL,
 note VARCHAR(255) NULL,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 KEY idx_ir_invoice (invoice_id),
 KEY idx_ir_project (project_id),
 CONSTRAINT fk_ir_invoice FOREIGN KEY(invoice_id) REFERENCES invoices(id) ON DELETE RESTRICT,
 CONSTRAINT fk_ir_project FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE RESTRICT,
 CONSTRAINT fk_ir_user FOREIGN KEY(uploaded_by) REFERENCES users(id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;