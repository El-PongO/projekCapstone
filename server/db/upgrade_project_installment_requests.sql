-- BACKUP MySQL sebelum menjalankan. Pilih DB_NAME dari server/.env pada SQLyog.
-- Jalankan SETAHU HANYA SATU KALI; jika tabel sudah ada, jangan drop data produksi.
CREATE TABLE IF NOT EXISTS project_installment_requests (
 id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
 project_id BIGINT UNSIGNED NOT NULL,
 requested_by BIGINT UNSIGNED NOT NULL,
 months INT UNSIGNED NOT NULL,
 first_due_date DATE NOT NULL,
 total_amount DECIMAL(15,2) NOT NULL,
 notes VARCHAR(500) NULL,
 status ENUM('pending','approved','rejected') NOT NULL DEFAULT 'pending',
 rejection_reason VARCHAR(500) NULL,
 reviewed_by BIGINT UNSIGNED NULL,
 reviewed_at DATETIME NULL,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
 UNIQUE KEY uq_project_installment_project (project_id),
 CONSTRAINT fk_pir_project FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE RESTRICT,
 CONSTRAINT fk_pir_agent FOREIGN KEY(requested_by) REFERENCES users(id) ON DELETE RESTRICT,
 CONSTRAINT fk_pir_admin FOREIGN KEY(reviewed_by) REFERENCES users(id) ON DELETE RESTRICT,
 CONSTRAINT chk_pir_months CHECK (months BETWEEN 2 AND 12),
 CONSTRAINT chk_pir_amount CHECK(total_amount > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS project_installment_terms (
 id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
 request_id BIGINT UNSIGNED NOT NULL,
 invoice_id BIGINT UNSIGNED NOT NULL,
 installment_number INT UNSIGNED NOT NULL,
 due_date DATE NOT NULL,
 amount DECIMAL(15,2) NOT NULL,
 UNIQUE KEY uq_pit_request_month (request_id,installment_number),
 UNIQUE KEY uq_pit_invoice (invoice_id),
 CONSTRAINT fk_pit_request FOREIGN KEY(request_id) REFERENCES project_installment_requests(id) ON DELETE RESTRICT,
 CONSTRAINT fk_pit_invoice FOREIGN KEY(invoice_id) REFERENCES invoices(id) ON DELETE RESTRICT,
 CONSTRAINT chk_pit_amount CHECK(amount > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
