# tolu-project-bank API

Base URL (local): `http://localhost:8080`

All request and response bodies are JSON (`Content-Type: application/json`).

## Endpoints at a glance

| Method | Path | What it does |
|---|---|---|
| GET | [`/api/health`](#get-apihealth) | Checks that the app can reach the database |
| POST | [`/api/accounts`](#post-apiaccounts) | Signs up a user, opens their checking account, returns `userId` and `accountNumber` |
| POST | [`/api/accounts/open`](#post-apiaccountsopen) | Opens another checking or savings account |
| POST | [`/api/accounts/deposit`](#post-apiaccountsdeposit) | Adds money to one of the user's accounts |
| POST | [`/api/accounts/withdraw`](#post-apiaccountswithdraw) | Takes money out of one of the user's accounts |
| POST | [`/api/accounts/transactions`](#post-apiaccountstransactions) | Lists one account's transactions, newest first |
| GET | [`/api/accounts/{userId}/account-number`](#get-apiaccountsuseridaccount-number) | Returns a user's account number |
| POST | [`/api/send-email`](#post-apisend-email) | Sends an email |

## No login

There is no login, and no token or `Authorization` header is needed. Account endpoints act on the `userId` in the request body, and nothing checks who is asking. Anyone who can reach the server, including through an ngrok link, can move money in or out of any account and send email from the app's Gmail account.

A user can have several accounts, each `CHECKING` or `SAVINGS` with its own account number and balance. Sign-up opens one checking account and returns `accountInfo.userId` and `accountInfo.accountNumber`. Deposit, withdraw and transaction history take both: `userId` says whose account it is, and `accountNumber` says which one. If the account number doesn't exist or belongs to someone else, the result is `003`.

## Response format

Every endpoint returns this shape. Fields that don't apply are `null` or left out.

```json
{
  "responseCode": "006",
  "responseMessage": "Deposit successful",
  "accountInfo": {
    "userId": 1,
    "accountName": "John Doe",
    "balance": 150.00,
    "accountNumber": "2026123456",
    "accountType": "CHECKING"
  },
  "transactions": [ ]    // transaction history only
}
```

**The HTTP status is 200 even when the request fails** (the one exception is `/api/health`). Check `responseCode` to see what happened; the codes are listed under [Response codes](#response-codes).

---

## GET /api/health

Checks that the app is up and can reach the database. No body.

```bash
curl http://localhost:8080/api/health
```

| Result | HTTP status | `responseCode` | `responseMessage` |
|---|---|---|---|
| Database reachable | 200 | `014` | `UP` |
| Database unreachable | 503 | `015` | `DOWN: database unreachable` |

---

## POST /api/accounts

Signs up a user and opens their first account with a balance of 0 and a generated account number. The account is a checking account unless `accountType` asks for savings. The user's `account_type` records which type the account under their number is. The user is sent a confirmation email.

**Body**

| Field | Required | Notes |
|---|---|---|
| `firstName` | Yes | |
| `lastName` | Yes | |
| `email` | Yes | Must not belong to another account |
| `phone` | Yes | Must not belong to another account |
| `address` | Yes | Must not belong to another account |
| `otherName` | No | |
| `gender` | No | |
| `alternatePhone` | No | |
| `accountType` | No | `CHECKING` (default) or `SAVINGS`, any case: the type of the first account |

```bash
curl -X POST http://localhost:8080/api/accounts \
  -H "Content-Type: application/json" \
  -d '{
    "firstName": "John", "lastName": "Doe",
    "email": "john@example.com", "phone": "5551234567", "address": "123 Main St"
  }'
```

**Results**

| `responseCode` | Meaning |
|---|---|
| `002` | Created; use `accountInfo.userId` and `accountInfo.accountNumber` with the other account endpoints |
| `011` | A required field is missing |
| `017` | `accountType` is given but isn't `CHECKING` or `SAVINGS` |
| `001` | The email, phone or address is already in use |

---

## POST /api/accounts/open

Opens another account for an existing user. The new account has its own number and starts at 0. Savings accounts are opened with an interest rate of 0.

**Body:** `userId`, `accountType` (`CHECKING` or `SAVINGS`, any case)

```bash
curl -X POST http://localhost:8080/api/accounts/open \
  -H "Content-Type: application/json" \
  -d '{"userId": 1, "accountType": "SAVINGS"}'
```

**Results**

| `responseCode` | Meaning |
|---|---|
| `016` | Opened; `accountInfo.accountNumber` is the new account's number |
| `017` | `accountType` is missing or isn't `CHECKING` or `SAVINGS` |
| `003` | `userId` is missing or no user has that id |

---

## POST /api/accounts/deposit

Adds money to one of the user's accounts.

**Body:** `userId`, `accountNumber`, `amount` (must be greater than 0)

```bash
curl -X POST http://localhost:8080/api/accounts/deposit \
  -H "Content-Type: application/json" \
  -d '{"userId": 1, "accountNumber": "2026123456", "amount": 100.00}'
```

**Results**

| `responseCode` | Meaning |
|---|---|
| `006` | Deposited; `accountInfo.balance` is the account's new balance |
| `004` | `amount` is missing, zero or negative |
| `003` | `userId` or `accountNumber` is missing, or the user has no account with that number |

---

## POST /api/accounts/withdraw

Takes money out of one of the user's accounts. A savings account can't go below 0. A checking account can go below 0 down to its overdraft limit, which is 0 unless it has been changed in the database.

**Body:** `userId`, `accountNumber`, `amount` (must be greater than 0)

```bash
curl -X POST http://localhost:8080/api/accounts/withdraw \
  -H "Content-Type: application/json" \
  -d '{"userId": 1, "accountNumber": "2026123456", "amount": 25.00}'
```

**Results**

| `responseCode` | Meaning |
|---|---|
| `007` | Withdrawn; `accountInfo.balance` is the account's new balance |
| `004` | `amount` is missing, zero or negative |
| `003` | `userId` or `accountNumber` is missing, or the user has no account with that number |
| `005` | Not enough money; `accountInfo.balance` shows the current balance |

---

## POST /api/accounts/transactions

Lists one account's deposits and withdrawals, newest first.

**Body:** `userId`, `accountNumber`

```bash
curl -X POST http://localhost:8080/api/accounts/transactions \
  -H "Content-Type: application/json" \
  -d '{"userId": 1, "accountNumber": "2026123456"}'
```

**Success (`013`)**

```json
{
  "responseCode": "013",
  "responseMessage": "Transaction history retrieved",
  "accountInfo": { "userId": 1, "accountName": "John Doe", "balance": 75.00, "accountNumber": "2026123456", "accountType": "CHECKING" },
  "transactions": [
    { "id": 2, "transactionType": "WITHDRAW", "amount": 25.00, "createdAt": "2026-12-12T18:40:00" },
    { "id": 1, "transactionType": "DEPOSIT",  "amount": 100.00, "createdAt": "2026-12-12T18:35:00" }
  ]
}
```

**Other result:** `003` `userId` or `accountNumber` is missing, or the user has no account with that number.

Transactions made before account numbers were added aren't tied to any account, so they don't appear here.

---

## GET /api/accounts/{userId}/account-number

Returns the account number of the user with that id. This is the number of the account opened at sign-up (checking or savings, as recorded in the user's `account_type`). Unlike the endpoints above, this one doesn't use the standard response format.

```bash
curl http://localhost:8080/api/accounts/1/account-number
```

**Success (HTTP 200)**

```json
{ "userId": 1, "accountNumber": "2026123456" }
```

**No user with that id (HTTP 404)**

```json
{ "error": "No user with id 1" }
```

---

## POST /api/send-email

Sends an email through the app's Gmail account.

**Body**

| Field | Notes |
|---|---|
| `recipient` | Required; nothing is sent without it |
| `subject` | |
| `body` | |
| `attachment` | Accepted but not used |

```bash
curl -X POST http://localhost:8080/api/send-email \
  -H "Content-Type: application/json" \
  -d '{"recipient": "someone@example.com", "subject": "Hi", "body": "Hello from the bank API"}'
```

**Result:** always `200` "Email sent (or attempted)". This doesn't confirm delivery: if mail isn't set up or sending fails, the error only shows in the server log.

---

## Response codes

| Code | Message | Returned by |
|---|---|---|
| `001` | Account already exists | create account |
| `002` | created | create account |
| `003` | Account not found | open account, deposit, withdraw, transactions |
| `004` | Amount must be greater than zero | deposit, withdraw |
| `005` | Insufficient funds | withdraw |
| `006` | Deposit successful | deposit |
| `007` | Withdrawal successful | withdraw |
| `011` | Missing required fields | create account |
| `013` | Transaction history retrieved | transactions |
| `014` | UP | health |
| `015` | DOWN: database unreachable | health |
| `016` | Account opened | open account |
| `017` | accountType must be CHECKING or SAVINGS | create account, open account |
| `200` | Email sent (or attempted) | send email |

Codes `008`–`010` (login, logout) and `012` (not the account owner) are no longer used.
