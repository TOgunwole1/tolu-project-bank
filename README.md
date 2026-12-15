# Tolu Project Bank

![Java](https://img.shields.io/badge/Java-17+-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.4-6DB33F?logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-17-4169E1?logo=postgresql&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?logo=docker&logoColor=white)

A REST API that models the core of a retail bank: customers sign up, open checking and savings accounts, move money in and out, and review their transaction history.

It was my first major Java project, and it's the backend for a terminal-style demo on [my portfolio site](https://tolu-ogunwole.dev).

> **This is a demo, not a real bank.** It has no login by design, so visitors can try it straight away. Please don't enter real personal information.

## Contents

- [Features](#features)
- [Tech stack](#tech-stack)
- [Application diagram](#application-diagram)
- [Database diagram](#database-diagram)
- [API routes](#api-routes)
- [Getting started](#getting-started)
- [Testing](#testing)
- [Project structure](#project-structure)

## Features

- **Sign-up:** creates a customer and opens their first account, with a generated account number.
- **Checking and savings accounts:** a customer can hold several of each. Checking accounts support an overdraft limit; savings accounts can never go below zero.
- **Deposits and withdrawals:** the account row is locked during each change, and the new balance and its ledger entry are saved in one database transaction.
- **Transaction history:** each account has its own history, newest first.
- **Email notifications:** a confirmation is sent on sign-up when mail is configured.
- **Health check:** reports whether the API can reach its database.

## Tech stack

| Area | Technology |
|---|---|
| Language | Java 17+ |
| Framework | Spring Boot 3.4 (Web, Data JPA, Mail) |
| Database | PostgreSQL 17 |
| Migrations | Flyway |
| Testing | JUnit 5, Testcontainers |
| Build and deployment | Maven, Docker Compose |

## Application diagram

```mermaid
flowchart TD
    client["Client<br/>Portfolio terminal, Postman, curl"]

    subgraph api["Spring Boot API"]
        cors["CorsConfig<br/>Allowed browser origins"]
        controller["UserController<br/>REST routes under /api"]
        service["UserServiceImp<br/>Banking rules and transactions"]
        repos["Spring Data JPA repositories"]
        email["EmailRepo<br/>Email sender"]
        flyway["Flyway<br/>Schema migrations at startup"]
    end

    db[("PostgreSQL")]
    smtp["SMTP mail server"]

    client -->|"JSON over HTTP"| cors
    cors --> controller
    controller --> service
    controller -->|"/api/send-email"| email
    service --> repos
    service -->|"Sign-up confirmation"| email
    repos --> db
    flyway --> db
    email --> smtp
```

## Database diagram

```mermaid
erDiagram
    users ||--|{ account_registry : "owns"
    account_registry ||--o| checking_accounts : "registers"
    account_registry ||--o| savings_accounts : "registers"
    account_registry |o--o{ transaction_logs : "records"

    users {
        bigint id PK
        varchar first_name
        varchar last_name
        varchar other_name
        varchar email UK
        varchar gender
        varchar phone UK
        varchar alternate_phone
        varchar address
        varchar account_number UK, FK "first account"
        varchar account_type FK "CHECKING or SAVINGS"
        numeric balance "legacy, unused"
        timestamp created_at
        timestamp updated_at
    }

    account_registry {
        varchar account_number PK
        bigint user_id FK
        varchar account_type "CHECKING or SAVINGS"
        timestamp created_at
    }

    checking_accounts {
        bigint id PK
        bigint user_id FK
        varchar account_number UK, FK
        varchar account_type FK "always CHECKING"
        numeric balance
        numeric overdraft_limit
        timestamp created_at
        timestamp updated_at
    }

    savings_accounts {
        bigint id PK
        bigint user_id FK
        varchar account_number UK, FK
        varchar account_type FK "always SAVINGS"
        numeric balance
        numeric interest_rate
        timestamp created_at
        timestamp updated_at
    }

    transaction_logs {
        bigint id PK
        bigint user_id FK
        varchar account_number FK
        varchar account_type FK
        varchar transaction_type "DEPOSIT or WITHDRAW"
        numeric amount
        timestamp created_at
    }
```

`account_registry` is the single record of who owns each account number. The account and transaction tables reference its account number, user and type together, so the database itself rejects a transaction logged against the wrong customer or account type. To keep the diagram readable, the direct `user_id` links from those tables to `users` are not drawn.

## API routes

All request and response bodies are JSON. The [full API reference](docs/API.md) covers the fields and response codes in detail.

| Method | Route | What it does | Request fields |
|---|---|---|---|
| `GET` | `/api/health` | Checks the API and its database connection | None |
| `POST` | `/api/accounts` | Signs up a customer and opens their first account | `firstName`, `lastName`, `email`, `phone`, `address`; optional: `otherName`, `gender`, `alternatePhone`, `accountType` |
| `POST` | `/api/accounts/open` | Opens another account | `userId`, `accountType` (`CHECKING` or `SAVINGS`) |
| `POST` | `/api/accounts/deposit` | Deposits money | `userId`, `accountNumber`, `amount` |
| `POST` | `/api/accounts/withdraw` | Withdraws money | `userId`, `accountNumber`, `amount` |
| `POST` | `/api/accounts/transactions` | Lists an account's transactions | `userId`, `accountNumber` |
| `GET` | `/api/accounts/{userId}/account-number` | Looks up the customer's first account number | None |
| `POST` | `/api/send-email` | Sends an email | `recipient`, `subject`, `body` |

### Example

```bash
curl -X POST http://localhost:8080/api/accounts/deposit \
  -H "Content-Type: application/json" \
  -d '{"userId": 1, "accountNumber": "2026123456", "amount": 150.00}'
```

```json
{
  "responseCode": "006",
  "responseMessage": "Deposit successful",
  "accountInfo": {
    "userId": 1,
    "accountName": "John Doe",
    "accountNumber": "2026123456",
    "accountType": "CHECKING",
    "balance": 150.00
  }
}
```

Banking errors such as insufficient funds also return HTTP 200, so check `responseCode` for the outcome.

There is a [Postman collection](postman/tolu-project-bank.postman_collection.json) for trying the routes.

## Getting started

You need JDK 17 or 21, and Docker.

1. **Clone the repository.**

   ```bash
   git clone https://github.com/TOgunwole1/tolu-project-bank.git
   cd tolu-project-bank
   ```

2. **Start a local database.**

   ```bash
   docker run -d --name bank-db -p 5432:5432 \
     -e POSTGRES_DB=bank -e POSTGRES_USER=bank -e POSTGRES_PASSWORD=change-me \
     postgres:17
   ```

3. **Create your `.env` file**, then set `DB_PASSWORD=change-me` in it. Git ignores this file.

   ```bash
   cp .env.example .env
   ```

4. **Run the API.** Flyway creates the tables on first start.

   ```bash
   ./mvnw spring-boot:run
   ```

5. **Check that it's up.**

   ```bash
   curl http://localhost:8080/api/health
   ```

### Configuration

| Variable | Purpose |
|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Database connection |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | Optional. Gmail address and app password for sending email |
| `APP_CORS_ALLOWED_ORIGINS` | Optional. Comma-separated sites allowed to call the API from a browser |

## Testing

```bash
./mvnw test
```

Docker must be running: the integration tests start a temporary PostgreSQL 17 container with Testcontainers.

## Project structure

```text
src/main/java/com/mudson/
├── config/       CORS settings
├── controller/   REST endpoints
├── dto/          Request and response objects
├── entity/       JPA entities
├── repository/   Data access and email sending
├── service/      Banking logic
└── util/         Response codes and account number generation
src/main/resources/db/migration/   Flyway SQL migrations
docs/                              API reference
deploy/api/                        Docker Compose file for the API
postman/                           Postman collection
```
