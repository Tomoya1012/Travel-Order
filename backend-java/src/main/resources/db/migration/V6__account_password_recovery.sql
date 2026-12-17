ALTER TABLE user_accounts
    ADD COLUMN credentials_version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN password_change_required BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT ck_user_accounts_credentials_version CHECK (credentials_version >= 0);
