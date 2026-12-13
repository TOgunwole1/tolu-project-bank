-- V6: bundle account_number with user_id in the database itself.
--
-- account_registry lists every checking and savings account number with its owner.
--   * account_number is the primary key, so account_number -> user_id (functional dependency):
--     one number always belongs to exactly one user.
--   * UNIQUE (account_number, user_id, account_type) lets other tables reference the bundle.
-- checking_accounts, savings_accounts and transaction_logs reference (account_number, user_id, account_type),
-- so none of them can hold a number that isn't registered, pair it with a different user, or use a
-- checking number for a savings account or the other way round (existence dependency).
-- A plain foreign key can't point at two tables, which is why the registry exists instead of
-- pointing transaction_logs at checking_accounts / savings_accounts.

CREATE TABLE account_registry (
    account_number VARCHAR(20) PRIMARY KEY,
    user_id        BIGINT      NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    account_type   VARCHAR(10) NOT NULL CHECK (account_type IN ('CHECKING', 'SAVINGS')),
    created_at     TIMESTAMP   NOT NULL DEFAULT now(),
    CONSTRAINT uq_account_registry_bundle UNIQUE (account_number, user_id, account_type)
);

CREATE INDEX idx_account_registry_user_id ON account_registry(user_id);

-- Register accounts that already exist (fails, rolling back V6, if a number is in both tables).
INSERT INTO account_registry (account_number, user_id, account_type, created_at)
SELECT account_number, user_id, 'CHECKING', created_at FROM checking_accounts;

INSERT INTO account_registry (account_number, user_id, account_type, created_at)
SELECT account_number, user_id, 'SAVINGS', created_at FROM savings_accounts;

-- Each account table gets a fixed account_type so its foreign key can include the type.
-- The database fills it in; the application never writes it.
ALTER TABLE checking_accounts
    ADD COLUMN account_type VARCHAR(10) GENERATED ALWAYS AS ('CHECKING') STORED,
    ADD CONSTRAINT fk_checking_accounts_registry
    FOREIGN KEY (account_number, user_id, account_type)
    REFERENCES account_registry(account_number, user_id, account_type);

ALTER TABLE savings_accounts
    ADD COLUMN account_type VARCHAR(10) GENERATED ALWAYS AS ('SAVINGS') STORED,
    ADD CONSTRAINT fk_savings_accounts_registry
    FOREIGN KEY (account_number, user_id, account_type)
    REFERENCES account_registry(account_number, user_id, account_type);

-- Rows from before V5 have account_number NULL; a foreign key with a NULL column isn't checked,
-- so they stay valid. Every row written since must name a registered account of that same user and type.
ALTER TABLE transaction_logs
    ADD CONSTRAINT fk_transaction_logs_account
    FOREIGN KEY (account_number, user_id, account_type)
    REFERENCES account_registry(account_number, user_id, account_type);

-- account_number and account_type are set together or not at all.
ALTER TABLE transaction_logs
    ADD CONSTRAINT ck_transaction_logs_account_pair
    CHECK ((account_number IS NULL) = (account_type IS NULL));
