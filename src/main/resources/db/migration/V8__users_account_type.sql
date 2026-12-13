-- V8: users.account_type = the type (CHECKING or SAVINGS) of the account under users.account_number.
--
-- Existing users get a type at random. Until now that account was always a checking account (V7, sign-up),
-- so users who come out SAVINGS have it moved to savings_accounts: same number, balance, history
-- and creation time, interest rate 0. A checking account below zero can't become savings
-- (savings can't be negative), so those users stay CHECKING.
--
-- Afterwards the database keeps the column honest: (account_number, id, account_type) on users must
-- match a row in account_registry. That check is deferred to the end of each transaction, because
-- sign-up saves the user before it can register the account.

ALTER TABLE users
    ADD COLUMN account_type VARCHAR(10) CHECK (account_type IN ('CHECKING', 'SAVINGS'));

-- random() is evaluated once per row, so each user gets their own coin flip.
UPDATE users u
SET account_type = CASE WHEN c.balance < 0 OR random() < 0.5 THEN 'CHECKING' ELSE 'SAVINGS' END
FROM checking_accounts c
WHERE c.user_id = u.id
  AND c.account_number = u.account_number;

-- Anyone whose number isn't a checking account (shouldn't happen after V7): use the registered type.
UPDATE users u
SET account_type = r.account_type
FROM account_registry r
WHERE u.account_type IS NULL
  AND r.account_number = u.account_number
  AND r.user_id = u.id;

-- Changing a registry row's type now carries through to that account's transaction_logs rows.
ALTER TABLE transaction_logs DROP CONSTRAINT fk_transaction_logs_account;
ALTER TABLE transaction_logs
    ADD CONSTRAINT fk_transaction_logs_account
    FOREIGN KEY (account_number, user_id, account_type)
    REFERENCES account_registry(account_number, user_id, account_type)
    ON UPDATE CASCADE;

-- Move the SAVINGS users' accounts from checking to savings.
CREATE TEMPORARY TABLE v8_to_savings ON COMMIT DROP AS
SELECT c.*
FROM checking_accounts c
JOIN users u ON u.id = c.user_id AND u.account_number = c.account_number
WHERE u.account_type = 'SAVINGS';

DELETE FROM checking_accounts c USING v8_to_savings m WHERE c.id = m.id;

UPDATE account_registry r
SET account_type = 'SAVINGS'
FROM v8_to_savings m
WHERE r.account_number = m.account_number;   -- transaction_logs follow via ON UPDATE CASCADE

INSERT INTO savings_accounts (user_id, account_number, balance, interest_rate, created_at, updated_at)
SELECT user_id, account_number, balance, 0, created_at, updated_at
FROM v8_to_savings;

-- Fails, rolling back V8, if some user's number isn't registered to them (nothing to match).
ALTER TABLE users ALTER COLUMN account_type SET NOT NULL;

ALTER TABLE users
    ADD CONSTRAINT fk_users_main_account
    FOREIGN KEY (account_number, id, account_type)
    REFERENCES account_registry(account_number, user_id, account_type)
    DEFERRABLE INITIALLY DEFERRED;
