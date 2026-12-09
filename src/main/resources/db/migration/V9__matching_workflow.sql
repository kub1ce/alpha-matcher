-- Proposed V9, not applied. V1-V8 and financial decision evidence remain unchanged.
ALTER TABLE bulk_preview_job
    ADD COLUMN parameters_json JSON NULL,
    ADD COLUMN manual_count BIGINT NOT NULL DEFAULT 0;
ALTER TABLE bulk_preview_row ADD COLUMN on_manual BOOLEAN NOT NULL DEFAULT FALSE;
-- One atomic manual action per preview, alongside the existing employee queue/audit.
CREATE TABLE bulk_manual_execution (
    job_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    actor VARCHAR(254) NOT NULL,
    selected_count BIGINT NOT NULL,
    queued_count BIGINT NOT NULL,
    recorded_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_bulk_manual_preview FOREIGN KEY (job_id) REFERENCES bulk_preview_job(id),
    CHECK (queued_count BETWEEN 0 AND selected_count)
) ENGINE=InnoDB;
