-- V7: give every user who signed up before checking accounts existed a checking account,
-- the same thing sign-up does now.
--   * The account uses the user's existing account number and starts with their balance from users.balance.
--   * Their transaction_logs rows from before V5 (no account_number) are tied to that account,
--     so they show up in its transaction history. Before checking/savings, each user had one balance,
--     so all of those rows belong to it.
-- users.balance and users.account_number are left as they were; nothing reads users.balance any more.
-- Safe to run on a database with no such users: every statement then affects no rows.

-- Users with no checking account under their own account number.
CREATE TEMPORARY TABLE v7_users ON COMMIT DROP AS
SELECT u.id, u.account_number, u.balance, u.created_at
FROM users u
WHERE NOT EXISTS (
    SELECT 1 FROM checking_accounts c
    WHERE c.user_id = u.id AND c.account_number = u.account_number
);

-- Register first: checking_accounts has a foreign key to account_registry (V6).
-- Fails, rolling back V7, if any of these numbers is already registered to another account.
INSERT INTO account_registry (account_number, user_id, account_type, created_at)
SELECT account_number, id, 'CHECKING', created_at
FROM v7_users;

INSERT INTO checking_accounts (user_id, account_number, balance, overdraft_limit, created_at, updated_at)
SELECT id, account_number, COALESCE(balance, 0), 0, created_at, now()
FROM v7_users;

UPDATE transaction_logs t
SET account_number = v.account_number,
    account_type   = 'CHECKING'
FROM v7_users v
WHERE t.user_id = v.id
  AND t.account_number IS NULL;
