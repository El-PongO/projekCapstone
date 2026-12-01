-- Integra Agency: progres proyek (persentase + pesan singkat)
-- WAJIB BACKUP DATABASE SEBELUM MENJALANKAN SQL INI. Jalankan satu kali.
USE integra_agency_db;
ALTER TABLE projects
 ADD COLUMN progress_percent TINYINT UNSIGNED NOT NULL DEFAULT 0 AFTER execution_stage,
 ADD COLUMN progress_message VARCHAR(255) NULL AFTER progress_percent,
 ADD COLUMN progress_updated_at DATETIME NULL AFTER progress_message;

