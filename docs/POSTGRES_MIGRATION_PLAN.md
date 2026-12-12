# Implementation Plan: Supabase → Self-Managed PostgreSQL

_Status: **implemented 2026-12-11, not yet committed** (the user reviews and commits)._

## Implementation status

| Phase | Status | Notes |
|---|---|---|
| 0 Secrets | Done, except rotation | Secrets moved to `.env` / env vars, junk untracked. **You still have to rotate the Gmail app password** (the Supabase project is gone, so its keys are moot). |
| 1 Postgres on 192.168.1.94 | Done | `bank-postgres` on :5433, nightly backup cron at 02:15, restore tested. The app reads `.env` via `spring.config.import`. A DHCP reservation for .94 is still yours to set on the router. |
| 2 Flyway | Done | `V1__init.sql` (your `SERIAL(7)`/`INT(7)` became `BIGINT ... IDENTITY`; the session table was dropped as decided). `ddl-auto=validate`. Applied to bank-postgres. |
| 3 Repo cleanup | Done | `UserRepoImpl` deleted, `Optional` lookups, client-supplied `id` removed, account-number retry. |
| 4 App-issued JWT | Done | `JwtService` + `JwtAuthFilter`; Supabase filter and `LoginController` removed. Public: `POST /api/accounts`, `POST /api/auth/login`. Withdraw is owner-only. |
| 5 Supabase data | **Blocked** | The project no longer exists (pooler: "tenant not found", DNS NXDOMAIN). `deploy/db/migrate-from-supabase.sh` is ready if it's ever restored. |
| 6 Testcontainers | Done | 42 tests pass on real Postgres 17. Testcontainers pinned to 1.21.4 for Docker 29. |
| 7 Docs | Done | `README.md`, `MAIL_README.md`, this status table. |

The phase descriptions below are the original plan, kept for reference.

## 1. Where we are today

The app is a Spring Boot 3.4 / Java 17 / JPA app. "Supabase" is used in **two** separate ways, and the migration has to deal with both:

| Supabase usage | Where | What it does today |
|---|---|---|
| **Database** (hosted Postgres via the pooler) | `application.properties` → `spring.datasource.*` (`aws-0-us-west-2.pooler.supabase.com:6543`) | Stores `users` and `login` tables. Schema is created by Hibernate (`ddl-auto=update`). |
| **Auth** (JWT) | `config/SupabaseJwtAuthFilter`, `config/FilterConfig`, `supabase.secret.key` / `supabase.public.key` / `supabase.secret.key.backup` | Filter on `/*` that requires a `Bearer` token. **It only parses the JWT; it never verifies the signature or expiry**, so any well-formed token is accepted. |

Because the DB layer is plain JDBC/JPA with the Postgres driver, the database swap itself is small: mostly config. The auth piece is the part that needs real design work.

### Things I found that the plan also fixes or works around

1. **Secrets are committed to git.** `src/main/resources/application.properties` contains the Supabase DB password, the service-role JWT, the backup secret key, and a Gmail app password. The remote is `github.com/TOgunwole1/tolu-project-bank`. If that repo is or ever was public, treat every one of those as leaked.
2. **`/api/login` is behind the JWT filter.** The filter applies to `/*`, so you need a token to log in, which can't work once we issue our own tokens.
3. **`UserRepoImpl implements UserRepo`** hand-implements the whole `JpaRepository` interface (some methods return `null` or empty lists). Spring Data already generates all of this. It's not Supabase-specific, but it sits right in the DB layer and has bugs (for example, `save()` always calls `persist`, so updates fail).
4. **`pom.xml` problems:** the Postgres driver is declared twice (one copy `runtime`-scoped, one pinned `42.7.15` at compile scope). The `maven-dependency-plugin` `list-dependencies` block has stray text pasted into it (`<configuration>org.postgresql:postgresql` and `${porg.postgresql:postgresqlroject.build.directory}`).
5. **The schema is managed by `ddl-auto=update`.** That's fine for prototyping but unsafe for a bank-style schema: no history, no review, and silent drift.
6. **Junk files are committed:** `hs_err_pid36768.log`, `replay_pid36768.log` (JVM crash dumps) and `target/` contents, even though `target/` is in `.gitignore`.
7. **The integration test** uses a hard-coded fake JWT and the real email `ttolu2458@gmail.com` as test data.

---

## 2. Target state

- **PostgreSQL 17** runs as a **Docker Compose service on the LAN host `192.168.1.94`**. You manage it over SSH as `tolu@192.168.1.94`. The app connects to it at `jdbc:postgresql://192.168.1.94:5433/bank`. It runs in its own `bank-postgres` container, separate from the existing `postgresql` container on 5432 (see §3a).
- **Flyway** owns the schema, and Hibernate runs with `ddl-auto=validate`.
- **No secrets in git.** Config comes from environment variables, with a `.env` file locally that git ignores and a committed `.env.example`.
- **The app issues and verifies its own JWTs**, signed with HS256 and a key from an env var. `/api/login` returns the token. The Supabase filter, keys and properties are removed.
- **Tests run against real Postgres via Testcontainers** instead of H2, so the dialect matches production.

---

## 3. Phased implementation

Each phase is a separate commit and leaves the app runnable.

### Phase 0: Secret hygiene (do first, independent of everything else)
- [ ] **Rotate** the Supabase DB password, the service-role key, and the Gmail app password. (You have to do this in the Supabase and Google dashboards; I can't.)
- [ ] Move every secret out of `application*.properties` into `${ENV_VAR}` placeholders.
- [ ] Add `.env` to `.gitignore` and commit a `.env.example` that lists the variable names only.
- [ ] Remove `hs_err_pid*.log`, `replay_pid*.log` and tracked `target/` files from the index (`git rm --cached`), and add those patterns to `.gitignore`.
- [x] ~~Scrub git history~~: decided against. Rotating the secrets is enough.

### Phase 1: Postgres on 192.168.1.94 + clean build

#### 3a. Database host setup (`tolu@192.168.1.94`)

**Host findings (checked 2026-12-11 over SSH; the host is `toluserver`):**
- Docker 29.10.1 and Compose v5.8.1 are installed.
- `tolu` is **not** in the `docker` group, so host commands use `sudo docker …` (passwordless sudo works). Alternatively, `sudo usermod -aG docker tolu`.
- **Port 5432 is taken** by an existing `postgresql` container (postgres:17.4, published on `0.0.0.0`). Decision: leave it alone and run the bank DB as a **new `bank-postgres` container on host port 5433**.
- Other containers on the host: `backend-api-1`, `backend-db-1`, `tailscale`, `jdownloader2`. None conflict with 5433.
- ufw is **inactive**. Tailscale is running on the host.

- [ ] **Pre-flight checks** (done, see above). Before deploying, re-check that 5433 is free: `sudo ss -ltnp | grep 5433`.
- [x] Commit the DB stack to the repo at `deploy/db/docker-compose.yml`, so it's versioned with the app:
  ```yaml
  services:
    postgres:
      image: postgres:17
      container_name: bank-postgres
      restart: unless-stopped          # survives host reboots
      env_file: .env                   # POSTGRES_DB=bank, POSTGRES_USER=bank, POSTGRES_PASSWORD=...
      ports:
        - "5433:5432"                  # host 5433 -> container 5432; host 5432 is used by the existing container
      volumes:
        - bank_pgdata:/var/lib/postgresql/data
      healthcheck:
        test: ["CMD-SHELL", "pg_isready -U $${POSTGRES_USER} -d $${POSTGRES_DB}"]
        interval: 10s
        timeout: 5s
        retries: 5
  volumes:
    bank_pgdata:
  ```
- [x] Deploy (done 2026-12-11: `bank-postgres` is healthy on 5433 and runs PostgreSQL 17.12; the app's credentials are in the repo-root `.env`, which git ignores):
  - `scp deploy/db/docker-compose.yml tolu@192.168.1.94:~/bank-db/`
  - create `~/bank-db/.env` **on the host only**, with `chmod 600`
  - run `sudo docker compose up -d` in `~/bank-db/` on the host
- [x] **Use a dedicated role, not `postgres`.** The `bank` role created by `POSTGRES_USER` owns the `bank` database. Flyway and the app both use it for now.
- [ ] **Network exposure:** Docker-published ports **bypass ufw**, because Docker writes its own iptables rules, and ufw is inactive anyway. So a ufw rule would not protect 5433. The protection is:
  - never port-forward 5433 on the router
  - a strong random `POSTGRES_PASSWORD`
  - _optional:_ if access only over Tailscale is wanted, publish as `"<tailscale-ip>:5433:5432"` instead of all interfaces

  ngrok only tunnels the API, never the DB.
- [ ] **Stable address:** give `192.168.1.94` a DHCP reservation on the router (or a static IP), so `DB_URL` doesn't break when the lease changes.
- [ ] **Backups:** add `deploy/db/backup.sh`, run by a nightly cron job on the host. It runs `sudo docker exec bank-postgres pg_dump -U bank -Fc bank > ~/bank-db/backups/bank-$(date +%F).dump` and keeps 14 days of dumps. Test one restore before calling this done.
- [x] **Verify from the dev machine:** `pg_isready -h 192.168.1.94 -p 5433`, or just start the app.

#### 3b. App side
- [ ] `pom.xml`:
  - remove the duplicate pinned `postgresql` dependency and keep the Boot-managed `runtime` one
  - fix the corrupted `maven-dependency-plugin` config (or remove the plugin entirely, since nothing seems to need `target/lib`)
  - remove the explicit `jakarta.persistence-api` and `jakarta.transaction-api` dependencies, which the JPA starter already brings in
- [ ] `application.properties`:
  ```properties
  spring.datasource.url=${DB_URL:jdbc:postgresql://192.168.1.94:5433/bank}
  spring.datasource.username=${DB_USER:bank}
  spring.datasource.password=${DB_PASSWORD}
  spring.jpa.open-in-view=false
  ```
  Remove the explicit `hibernate.dialect`, since Hibernate 6 auto-detects it.
- [ ] Verify: `./mvnw spring-boot:run` on the dev machine starts and connects to `192.168.1.94`.

### Phase 2: Flyway schema ownership
- [ ] Add `org.flywaydb:flyway-core` and `org.flywaydb:flyway-database-postgresql`.
- [ ] `src/main/resources/db/migration/V1__init.sql` matches the current entities, with constraints added:
  ```sql
  CREATE TABLE users (
      id               SERIAL(7) PRIMARY KEY,
      first_name       VARCHAR(100) NOT NULL,
      last_name        VARCHAR(100) NOT NULL,
      other_name       VARCHAR(100),
      email            VARCHAR(255) NOT NULL UNIQUE,
      gender           VARCHAR(20),
      phone            VARCHAR(30)  NOT NULL UNIQUE,
      alternate_phone  VARCHAR(30),
      address          VARCHAR(500),
      account_number   VARCHAR(20)  NOT NULL UNIQUE,
      balance          NUMERIC(19,2) NOT NULL DEFAULT 0,
      created_at       TIMESTAMP NOT NULL DEFAULT now(),
      updated_at       TIMESTAMP NOT NULL DEFAULT now()
  );

  CREATE TABLE login (
      id         INT(7) PRIMARY KEY,
      username   VARCHAR(100) NOT NULL UNIQUE,
      password   VARCHAR(100) NOT NULL,          -- bcrypt hash
      user_id    BIGINT UNIQUE REFERENCES users(id) ON DELETE CASCADE,
      enabled    BOOLEAN NOT NULL DEFAULT TRUE,
      locked     BOOLEAN NOT NULL DEFAULT FALSE,
      created_at TIMESTAMP NOT NULL DEFAULT now()
  );

  ```
  > **Review notes on the schema edits (Claude). Your SQL above is left unchanged:**
  > - `INT(7)` and `SERIAL(7)` are not valid Postgres, and Postgres rejects them, so V1 would fail. Postgres integers have no display width: use `INT`/`BIGINT`, or `NUMERIC(7)` if you want a cap of 7 digits.
  > - The IDs no longer auto-generate. The entities use `GenerationType.IDENTITY`, so inserts would fail with a null `id`. Use `BIGINT GENERATED ALWAYS AS IDENTITY` (or `BIGSERIAL`).
  > - `login.user_id` is `BIGINT`, but `users.id` is now `INT`. The types should match. `BIGINT` everywhere also matches the `Long` IDs in the Java entities.

  _Open question:_ `existsByAddress` currently blocks two people at the same address from opening accounts. I've left `address` **non-unique** in the schema. Should the service check be dropped too? (§6, Q4)
- [ ] Add matching `@Column(nullable=…, unique=…, precision=19, scale=2)` annotations to `User` so `ddl-auto=validate` passes.
- [ ] Switch to `spring.jpa.hibernate.ddl-auto=validate`.

### Phase 3: Repository cleanup
- [ ] Delete `UserRepoImpl`. `UserRepo extends JpaRepository<User, Long>` already gets `existsByEmail`, `existsByPhone` and the rest generated by Spring Data.
- [ ] Change `LoginRepo.findByUsername` to return `Optional<Login>`, and update `LoginServiceImpl`.
- [ ] Remove `newUser.setId(userrequest.getId())` in `UserServiceImp`. A client-supplied ID on an IDENTITY column is a bug. Also drop `id` from `UserRequests`.
- [ ] Annotate `createAccount` with `@Transactional` (Spring's, not `jakarta.transaction`).

### Phase 4: Replace Supabase auth with app-issued JWTs
- [ ] New `config/JwtService`: `issue(Login)` and `verify(String token)` using the existing `nimbus-jose-jwt` dependency, with HS256 and the key from `JWT_SECRET` (≥ 256-bit). Verification checks the **signature, `exp`, and `iss`**.
- [ ] Rename `SupabaseJwtAuthFilter` → `JwtAuthFilter` and make it actually verify tokens. Skip public paths: `POST /api/login`, and `POST /api/accounts` if sign-up should be public (§6, Q3).
- [ ] `LoginController`: accept a JSON body (`{username, password}`) instead of query params, so passwords don't end up in URLs or access logs. Return `{ "token": "...", "expiresIn": 3600 }`, or 401 on failure.
- [ ] Remove the `supabase.*` properties everywhere, including the test properties.
- [ ] _Alternative (not recommended for now):_ full Spring Security with `spring-boot-starter-oauth2-resource-server`. It's more robust, but it's a bigger change. It would make sense as a follow-up once there are roles or refresh tokens.

### Phase 5: Data migration from Supabase (decided: copy the data over)
1. Run `pg_dump --data-only --table=users --table=login` against the Supabase **direct** connection (port 5432, not the 6543 pooler).
2. Start the app once against `192.168.1.94`, so Flyway creates the V1 schema. Then load the dump with `psql -h 192.168.1.94 -p 5433 -U bank bank < dump.sql`, or copy the dump to the host and load it with `sudo docker exec -i bank-postgres psql ...`.
3. Reset sequences: `SELECT setval('users_id_seq', (SELECT max(id) FROM users));` and the same for `login`.
4. Spot-check row counts and a sample login. Bcrypt hashes move over unchanged, so existing passwords keep working.

Notes:
- Do this **before** rotating the Supabase DB password in Phase 0, or use the new password.
- The dump has to match the V1 schema. Columns the old data leaves NULL but V1 marks `NOT NULL` (e.g. `phone`, `account_number`) will fail on load. Check this first with `SELECT count(*) FROM users WHERE phone IS NULL OR account_number IS NULL;` on Supabase, then fix the rows or loosen V1.
- Also check for duplicate `email`/`phone`/`account_number` values, since V1 adds `UNIQUE` constraints Supabase didn't have.

### Phase 6: Tests
- [ ] Replace H2 with **Testcontainers** (`org.testcontainers:postgresql`, `junit-jupiter`) and use `@ServiceConnection` (Boot 3.1+) for zero-config wiring.
- [ ] Update `UserControllerIntegrationTest`: obtain a real token from `JwtService` instead of the hard-coded string, and use fake emails (`test@example.com`).
- [ ] Add tests for the login flow: success, wrong password, locked account, and missing/expired/tampered token returning 401.
- [ ] Keep `src/test/resources/application.properties` minimal (mail exclusion, a test `JWT_SECRET`).

### Phase 7: Cleanup & docs
- [ ] Update `MAIL_README.md` or add a `README.md` covering how to run things: DB host setup on `192.168.1.94`, env vars, `./mvnw spring-boot:run`, and how to restore a backup.
- [ ] Remove the leftover Supabase comments in `pom.xml`.
- [ ] Check the ngrok setup (commit `9b0ffb8`) still works. It should, because the API runs on a LAN machine that can reach `192.168.1.94`. If the API is ever run **off** the LAN, it won't reach the DB. In that case use a VPN like Tailscale or WireGuard, not port-forwarding 5433.

---

## 4. Files touched (summary)

| Action | File |
|---|---|
| add | `deploy/db/docker-compose.yml`, `deploy/db/backup.sh`, `.env.example`, `src/main/resources/db/migration/V1__init.sql`, `config/JwtService.java`, Testcontainers config |
| modify | `pom.xml`, `application*.properties`, `.gitignore`, `entity/User.java`, `repository/LoginRepo.java`, `service/LoginServiceImpl.java`, `service/UserServiceImp.java`, `controller/LoginController.java`, `dto/UserRequests.java`, `config/FilterConfig.java`, tests |
| rename + rewrite | `config/SupabaseJwtAuthFilter.java` → `config/JwtAuthFilter.java` |
| delete | `repository/UserRepoImpl.java`, `hs_err_pid36768.log`, `replay_pid36768.log`, tracked `target/**` |

## 5. Risks

| Risk | Mitigation |
|---|---|
| `ddl-auto=validate` fails on a column type mismatch | Run Phase 2 against a fresh DB first, then fix annotations or the migration until they agree |
| Clients currently sending Supabase-issued tokens break | Expected: there is no real Supabase Auth client yet (the filter never verified anything). Note it in the commit. |
| Removing `UserRepoImpl` changes `save()` semantics | That's a fix (merge vs persist). Covered by tests in Phase 6. |
| DB host `192.168.1.94` is off, rebooted, or changes IP, so the app can't start | `restart: unless-stopped`, a DHCP reservation, and Hikari retries on startup. The DB is a single point of failure, which is acceptable for this project. |
| Disk failure or a bad migration loses data on the host | Nightly `pg_dump` backups (§3a). Better still, copy them off the host (e.g. `rsync` to the dev machine). |
| Port 5433 exposed beyond the LAN | No router forward and a strong `POSTGRES_PASSWORD`. Optionally bind it to the Tailscale IP only. (ufw doesn't apply to Docker ports.) |
| Account-number collisions (`year + 6 random digits`) | The new `UNIQUE` constraint surfaces them. Add a retry loop in `createAccount`; this is small and can go in Phase 3. |

## 6. Decisions I need from you

1. **DB host access:** decided. Claude may SSH to `tolu@192.168.1.94` (device key). Docker is installed. See the host findings in §3a.
2. **Existing data:** decided. Copy it over (Phase 5).
3. **Sign-up:** decided. `POST /api/accounts` is public, along with `POST /api/login`.
4. **Address uniqueness:** _default unless you say otherwise:_ keep the current behavior (duplicate addresses are blocked in the service, with no DB constraint).
5. **Git history scrub:** decided. Leave history as it is, and rotate all the secrets (Phase 0).
6. **Auth scope:** _default unless you say otherwise:_ the hand-rolled, signature-verifying JWT filter (Phase 4). Spring Security can come later.
7. ~~Session table~~: decided. Scrapped; not part of this migration.
