# tolu-project-bank

Spring Boot 3.4 bank API (Java 17+, built and tested on JDK 21) backed by PostgreSQL 17.

## Prerequisites

- **JDK 17 or 21.** The JDK must include a compiler: Ubuntu's `openjdk-25-jre` alone can't build this.
  ```bash
  export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
  ```
- **Docker**, locally. The tests start a throwaway Postgres with Testcontainers.
- **Network access to the database host** `192.168.1.94`, on the LAN or over Tailscale.

## Configuration

Secrets are never committed. Copy `.env.example` to `.env` in the project root and fill it in. Spring Boot reads it automatically (`spring.config.import` in `application.properties`); real environment variables take precedence.

| Variable | Purpose |
|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | `bank-postgres` connection (default `jdbc:postgresql://192.168.1.94:5433/bank`, user `bank`) |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | Optional Gmail SMTP credentials. See `src/main/resources/MAIL_README.md`. |

## Run

```bash
./mvnw spring-boot:run                     # dev
./mvnw clean package && java -jar target/tolu-project-bank-0.0.1-SNAPSHOT.jar
```

The jar also reads `.env` when started from the project root. Flyway applies any new migrations from `src/main/resources/db/migration` on startup. Hibernate only validates the schema (`ddl-auto=validate`), so schema changes go in a new `V<n>__description.sql`. Never edit one that has already run.

## Deploy API on the Tailscale host

Build the jar and copy it with [`deploy/api/docker-compose.yml`](deploy/api/docker-compose.yml) to `tolu@192.168.1.94:~/bank-api/` as `app.jar` and `docker-compose.yml`. The Compose file uses the database's existing password file directly:

```bash
cd ~/bank-api
sudo docker compose --env-file /home/tolu/bank-db/.env up -d bank-api
```

The API listens on host loopback port 8080; it is not published directly to the LAN. Start the separate `bank-app` Tailscale node and authenticate it once:

```bash
sudo docker compose --env-file /home/tolu/bank-db/.env up -d bank-app-tailnet
sudo docker logs bank-app-tailnet
```

Open the login URL in the container logs and approve the new device. Then enable Funnel on the separate node:

```bash
sudo docker exec bank-app-tailnet tailscale funnel --bg http://127.0.0.1:8080
```

The bank API is available at `https://bank-app.<tailnet>.ts.net`. It has its own Tailscale node and IP, separate from `igm-server`, whose Funnel remains on its existing node. This API has no authentication; anyone with the public URL can use its account endpoints.

## Test

```bash
./mvnw test        # unit tests + integration tests against Postgres 17 in Docker
```

## API

All bodies are JSON. There is no login: every endpoint is open to anyone who can reach the server, and account endpoints act on whichever `userId` the request names. Full reference with examples: [`docs/API.md`](docs/API.md).

| Endpoint | Body | Result codes |
|---|---|---|
| `GET /api/health` | none | `014` UP (HTTP 200), `015` DOWN (HTTP 503) |
| `POST /api/accounts` | `firstName`, `lastName`, `email`, `phone`, `address` (required), `otherName`, `gender`, `alternatePhone`, `accountType` (`CHECKING` default, or `SAVINGS`) | `002` created; opens an account of that type (response has `accountInfo.userId` and `accountInfo.accountNumber`), `001` already exists, `011` missing fields, `017` bad type |
| `POST /api/accounts/open` | `userId`, `accountType` (`CHECKING` or `SAVINGS`) | `016` opened (new `accountInfo.accountNumber`), `017` bad type, `003` no such user |
| `POST /api/accounts/deposit` | `userId`, `accountNumber`, `amount` | `006` ok, `004` bad amount, `003` no such account for this user |
| `POST /api/accounts/withdraw` | `userId`, `accountNumber`, `amount` | `007` ok, `005` insufficient funds, `004`, `003` |
| `POST /api/accounts/transactions` | `userId`, `accountNumber` | `013` + that account's `transactions` (newest first), `003` |
| `POST /api/send-email` | `recipient`, `subject`, `body` | `200` |

## Database host (192.168.1.94)

The database runs as the `bank-postgres` container from `deploy/db/docker-compose.yml`, in `~/bank-db/` on the host. Port 5433 belongs to this database; the separate `postgresql` container on 5432 is unrelated.

```bash
ssh tolu@192.168.1.94
cd ~/bank-db
sudo docker compose ps | logs | restart
```

- **Credentials:** `~/bank-db/.env` on the host (mode 600).
- **Backups:** `~/bank-db/backup.sh` runs nightly at 02:15 from cron and keeps 14 days of dumps in `~/bank-db/backups/`. To restore:
  ```bash
  sudo docker exec -i bank-postgres pg_restore -U bank -d bank --clean --if-exists < ~/bank-db/backups/bank-YYYY-MM-DD.dump
  ```
- **Exposure:** never port-forward 5433 on the router. Docker-published ports bypass ufw.
