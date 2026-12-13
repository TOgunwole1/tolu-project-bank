package com.mudson.migration;

import com.mudson.TestcontainersConfiguration;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the migrations up to V6 in a separate schema, adds users the way they looked before
 * checking accounts existed, then runs V7 and checks what it did to them.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class V7MigrationTest {

    private static final String SCHEMA = "v7_test";

    @Autowired private DataSource dataSource;
    private JdbcTemplate jdbc;

    private Flyway flywayUpTo(String version) {
        return Flyway.configure()
                .dataSource(dataSource)
                .schemas(SCHEMA)
                .locations("classpath:db/migration")
                .target(version)
                .load();
    }

    @BeforeEach
    void setUp() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        flywayUpTo("6").migrate();
    }

    @AfterEach
    void tearDown() {
        jdbc.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
    }

    private long insertUser(String accountNumber, String balance) {
        return jdbc.queryForObject(
                "INSERT INTO " + SCHEMA + ".users (first_name, last_name, email, phone, address, account_number, balance) "
                        + "VALUES ('Old', 'User', ?, ?, ?, ?, ?) RETURNING id",
                Long.class,
                accountNumber + "@example.com", "p" + accountNumber, "a" + accountNumber,
                accountNumber, new BigDecimal(balance));
    }

    private void insertOldLog(long userId, String type, String amount) {
        jdbc.update("INSERT INTO " + SCHEMA + ".transaction_logs (user_id, transaction_type, amount) VALUES (?, ?, ?)",
                userId, type, new BigDecimal(amount));
    }

    @Test
    void existingUsersGetACheckingAccountWithTheirNumberBalanceAndHistory() {
        long oldUser = insertUser("2025000001", "60.00");
        insertOldLog(oldUser, "DEPOSIT", "100.00");
        insertOldLog(oldUser, "WITHDRAW", "40.00");

        // A user who signed up after the change already has a registered checking account.
        long newUser = insertUser("2026000002", "0");
        jdbc.update("INSERT INTO " + SCHEMA + ".account_registry (account_number, user_id, account_type) VALUES (?, ?, 'CHECKING')",
                "2026000002", newUser);
        jdbc.update("INSERT INTO " + SCHEMA + ".checking_accounts (user_id, account_number, balance) VALUES (?, ?, 25.00)",
                newUser, "2026000002");

        flywayUpTo("7").migrate();

        // old user: checking account with their number and balance, registered, history attached
        Map<String, Object> checking = jdbc.queryForMap(
                "SELECT user_id, balance, overdraft_limit, account_type FROM " + SCHEMA + ".checking_accounts WHERE account_number = ?",
                "2025000001");
        assertThat(((Number) checking.get("user_id")).longValue()).isEqualTo(oldUser);
        assertThat((BigDecimal) checking.get("balance")).isEqualByComparingTo("60.00");
        assertThat((BigDecimal) checking.get("overdraft_limit")).isEqualByComparingTo("0");
        assertThat(checking.get("account_type")).isEqualTo("CHECKING");

        Long registeredTo = jdbc.queryForObject(
                "SELECT user_id FROM " + SCHEMA + ".account_registry WHERE account_number = ? AND account_type = 'CHECKING'",
                Long.class, "2025000001");
        assertThat(registeredTo).isEqualTo(oldUser);

        List<Map<String, Object>> logs = jdbc.queryForList(
                "SELECT account_number, account_type FROM " + SCHEMA + ".transaction_logs WHERE user_id = ?", oldUser);
        assertThat(logs).hasSize(2).allSatisfy(row -> {
            assertThat(row.get("account_number")).isEqualTo("2025000001");
            assertThat(row.get("account_type")).isEqualTo("CHECKING");
        });

        // new user: left alone, still exactly one checking account with its own balance
        List<BigDecimal> newUserBalances = jdbc.queryForList(
                "SELECT balance FROM " + SCHEMA + ".checking_accounts WHERE user_id = ?", BigDecimal.class, newUser);
        assertThat(newUserBalances).hasSize(1);
        assertThat(newUserBalances.get(0)).isEqualByComparingTo("25.00");

        // every user now has a checking account under their own number
        Integer usersWithout = jdbc.queryForObject(
                "SELECT count(*) FROM " + SCHEMA + ".users u WHERE NOT EXISTS (SELECT 1 FROM " + SCHEMA
                        + ".checking_accounts c WHERE c.user_id = u.id AND c.account_number = u.account_number)",
                Integer.class);
        assertThat(usersWithout).isZero();
    }

    @Test
    void emptyDatabase_migratesCleanly() {
        flywayUpTo("7").migrate();
        Integer accounts = jdbc.queryForObject("SELECT count(*) FROM " + SCHEMA + ".checking_accounts", Integer.class);
        assertThat(accounts).isZero();
    }
}
