-- Backup first. Select the same database as DB_NAME before running this script.
CREATE TABLE IF NOT EXISTS installment_plans (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  invoice_id BIGINT UNSIGNED NOT NULL,
  months INT UNSIGNED NOT NULL,
  paid_before_plan DECIMAL(15,2) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_installment_plan_invoice (invoice_id),
  CONSTRAINT fk_installment_plan_invoice FOREIGN KEY (invoice_id) REFERENCES invoices(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT chk_installment_plan_months CHECK (months > 0),
  CONSTRAINT chk_installment_plan_baseline CHECK (paid_before_plan >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS installments (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  installment_plan_id BIGINT UNSIGNED NOT NULL,
  installment_number INT UNSIGNED NOT NULL,
  due_date DATE NOT NULL,
  amount DECIMAL(15,2) NOT NULL,
  UNIQUE KEY uq_installment_number (installment_plan_id, installment_number),
  CONSTRAINT fk_installment_plan FOREIGN KEY (installment_plan_id) REFERENCES installment_plans(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT chk_installment_number CHECK (installment_number > 0),
  CONSTRAINT chk_installment_amount CHECK (amount > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
