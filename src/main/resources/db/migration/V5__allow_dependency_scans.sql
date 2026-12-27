ALTER TABLE security_scans DROP CONSTRAINT IF EXISTS security_scans_scan_type_check;
ALTER TABLE security_scans
    ADD CONSTRAINT security_scans_scan_type_check CHECK (scan_type IN ('SECRETS', 'DEPENDENCIES'));