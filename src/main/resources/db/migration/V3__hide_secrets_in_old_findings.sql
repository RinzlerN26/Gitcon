UPDATE scan_findings
SET line_context = '[hidden]',
    description  = 'Possible secret found. Check this line in the file.'
WHERE finding_type = 'SECRET';