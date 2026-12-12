# Test Report — tolu-project-bank

**Date:** 2026-12-11
**Branch:** `postgres-reintegration`
**Command:** `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw test`
**Stack:** Spring Boot 3.4.0, JDK 21, PostgreSQL 17 (Testcontainers, throwaway DB per run), Flyway V1 + V2

## Summary

| Result | Count |
|---|---|
| ✅ Passed | **46** |
| ❌ Failed | 0 |
| ⚠️ Errors | 0 |
| ⏭️ Skipped | 0 |
| **Total** | **46** |

| Suite | Type | Tests | Passed | Time |
|---|---|---|---|---|
| `UserServiceImpTest` | Unit (Mockito) | 20 | 20 | 0.71 s |
| `UserControllerIntegrationTest` | Integration (MockMvc + Postgres) | 13 | 13 | 19.60 s |
| `JwtServiceTest` | Unit | 6 | 6 | 0.03 s |
| `LoginServiceImplTest` | Unit | 5 | 5 | 0.71 s |
| `ToluProjectBankApplicationTests` | Context (Postgres) | 2 | 2 | 7.53 s |

## Coverage by feature

### Account creation — `POST /api/accounts` (public)
| Test | Suite | Result |
|---|---|---|
| createAccount_happyPath_savesAndSendsEmail | Unit | ✅ |
| createAccount_withCredentials_createsLinkedLogin | Unit | ✅ |
| createAccount_existingEmail_returns001 | Unit | ✅ |
| createAccount_takenUsername_returns001 | Unit | ✅ |
| createAccount_missingRequiredField_returns011 | Unit | ✅ |
| createAccount_usernameWithoutPassword_returns011 | Unit | ✅ |
| createAccount_retriesWhenAccountNumberTaken | Unit | ✅ |
| createAccount_isPublic_andReturnsAccountNumber | Integration | ✅ |
| createAccount_missingRequiredFields_returns011 | Integration | ✅ |

### Login / logout — `POST /api/auth/login`, `POST /api/auth/logout`
| Test | Suite | Result |
|---|---|---|
| login_success_returnsVerifiableToken | Unit | ✅ |
| login_badCredentials | Unit | ✅ |
| logout_returnsSuccess | Unit | ✅ |
| testAuthenticateSuccess | LoginService | ✅ |
| testAuthenticateFail | LoginService | ✅ |
| testAuthenticateFailsWhenLocked | LoginService | ✅ |
| testAuthenticateFailsWhenDisabled | LoginService | ✅ |
| testPasswordIsHashedOnSave | LoginService | ✅ |
| login_success_returnsToken | Integration | ✅ |
| login_wrongPassword_fails | Integration | ✅ |
| login_lockedAccount_fails | Integration | ✅ |
| logout_revokesToken | Integration | ✅ |

### Deposit / withdraw — `POST /api/accounts/deposit`, `POST /api/accounts/withdraw`
Successful operations also write a row to `transaction_logs`; rejected ones write nothing.

| Test | Suite | Result |
|---|---|---|
| deposit_addsToBalance (+ logs DEPOSIT) | Unit | ✅ |
| deposit_rejectsZeroNegativeOrMissingAmount (no log) | Unit | ✅ |
| deposit_unknownAccount (no log) | Unit | ✅ |
| withdraw_byOwner_subtractsFromBalance (+ logs WITHDRAW) | Unit | ✅ |
| withdraw_insufficientFunds_leavesBalanceUnchanged (no log) | Unit | ✅ |
| withdraw_byNonOwner_isRefused (no log) | Unit | ✅ |
| withdraw_withoutCaller_isRefused | Unit | ✅ |
| depositThenWithdraw_updatesBalance | Integration | ✅ |
| withdraw_fromSomeoneElsesAccount_isRefused | Integration | ✅ |

### Transaction history — `POST /api/accounts/transactions` (owner only)
| Test | Suite | Result |
|---|---|---|
| transactionsLog_byOwner_returnsEntriesNewestFirst | Unit | ✅ |
| transactionsLog_byNonOwner_isRefused | Unit | ✅ |
| transactionsLog_unknownAccount | Unit | ✅ |
| transactionsLog_listsOwnTransactions_andRefusesOthers | Integration | ✅ |

### JWT security
| Test | Suite | Result |
|---|---|---|
| issuedTokenVerifies | JwtService | ✅ |
| expiredTokenIsRejected | JwtService | ✅ |
| revokedTokenIsRejected | JwtService | ✅ |
| garbageIsRejected | JwtService | ✅ |
| tokenFromOtherSecretOrIssuerIsRejected | JwtService | ✅ |
| shortSecretIsRefusedAtStartup | JwtService | ✅ |
| protectedEndpoint_withoutToken_is401 | Integration | ✅ |
| protectedEndpoint_withTamperedToken_is401 | Integration | ✅ |
| protectedEndpoint_withExpiredToken_is401 | Integration | ✅ |
| protectedEndpoint_withTokenSignedByAnotherKey_is401 | Integration | ✅ |

### Application context
| Test | Suite | Result |
|---|---|---|
| contextLoads (Flyway V1+V2 applied, Hibernate schema validation passes) | Context | ✅ |
| applicationBeanPresent | Context | ✅ |

## Response codes exercised

| Code | Meaning |
|---|---|
| 001 | Account / username already exists |
| 002 | Account created |
| 003 | Account not found |
| 004 | Amount must be greater than zero |
| 005 | Insufficient funds |
| 006 | Deposit successful |
| 007 | Withdrawal successful |
| 008 | Login successful |
| 009 | Invalid username or password |
| 010 | Logged out |
| 011 | Missing required fields |
| 012 | Not the account owner |
| 013 | Transaction history retrieved |

## Notes

- **JDK:** the build needs JDK 21. The system default (JDK 25) fails with `release version 17 not supported`.
- **Docker:** integration and context tests start a `postgres:17` container through Testcontainers, so Docker must be running.
- **Live database:** `bank` at 192.168.1.94:5433 is at Flyway version 2. V1's stored checksum was repaired on 2026-12-11 after `V1__init.sql` was edited post-apply; the schema was verified to match before repairing.
- **Not covered by automated tests:** `POST /api/send-email` (real SMTP).
