ALTER TABLE patch_proposals
    ADD COLUMN manual_approved BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN approved_at TIMESTAMPTZ;
