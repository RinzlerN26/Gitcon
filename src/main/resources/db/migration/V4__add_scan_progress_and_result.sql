ALTER TABLE security_scans ADD COLUMN total_files integer;
ALTER TABLE security_scans ADD COLUMN scanned_files integer NOT NULL DEFAULT 0;
ALTER TABLE security_scans ADD COLUMN risk_level varchar(30);
ALTER TABLE security_scans ADD COLUMN author text;
ALTER TABLE security_scans ADD COLUMN error_message text;