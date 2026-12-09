-- Keep page-key scans separate from the wide rows containing complete decision evidence.
CREATE INDEX ix_bulk_preview_paging
    ON bulk_preview_row (job_id, operation_id, decision_status);
