-- V5: each transaction now belongs to one checking or savings account, not just a user.
-- Account numbers are unique across both account tables, so (account_number) identifies the account;
-- account_type says which table it lives in. A single foreign key can't point at two tables, so
-- there is no REFERENCES here. Rows written before V5 have both columns NULL.

ALTER TABLE transaction_logs
    ADD COLUMN account_type   VARCHAR(10) CHECK (account_type IN ('CHECKING', 'SAVINGS')),
    ADD COLUMN account_number VARCHAR(20);

CREATE INDEX idx_transaction_logs_account_number ON transaction_logs(account_number, created_at);
