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
 * Runs the migrations up to V7 in a separate schema with existing users in it, then runs V8
 * and checks that each user's account_type matches the account under their number.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class V8MigrationTest {

    private static final String SCHEMA = "v8_test";
    private static final int USERS = 40;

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

    private String t(String table) {
        return SCHEMA + "." + table;
    }

    @Test
    void existingUsersGetARandomTypeThatMatchesTheirAccount() {
        // USERS old-style users, each with a balance and one transaction; V7 gives them checking accounts
        for (int i = 0; i < USERS; i++) {
            String number = String.format("2025%06d", i);
            long id = jdbc.queryForObject(
                    "INSERT INTO " + t("users") + " (first_name, last_name, email, phone, address, account_number, balance) "
                            + "VALUES ('Old', 'User', ?, ?, ?, ?, ?) RETURNING id",
                    Long.class, number + "@example.com", "p" + number, "a" + number, number, new BigDecimal("10.00"));
            jdbc.update("INSERT INTO " + t("transaction_logs") + " (user_id, transaction_type, amount) VALUES (?, 'DEPOSIT', 10)", id);
        }
        flywayUpTo("7").migrate();
        // one overdrawn checking account: must stay CHECKING
        jdbc.update("UPDATE " + t("checking_accounts") + " SET overdraft_limit = 50, balance = -5 WHERE account_number = '2025000000'");

        flywayUpTo("8").migrate();

        List<Map<String, Object>> users = jdbc.queryForList(
                "SELECT id, account_number, account_type FROM " + t("users"));
        assertThat(users).hasSize(USERS);
        assertThat(users).allSatisfy(u -> {
            String number = (String) u.get("account_number");
            String type = (String) u.get("account_type");
            Integer inChecking = jdbc.queryForObject(
                    "SELECT count(*) FROM " + t("checking_accounts") + " WHERE account_number = ?", Integer.class, number);
            Integer inSavings = jdbc.queryForObject(
                    "SELECT count(*) FROM " + t("savings_accounts") + " WHERE account_number = ?", Integer.class, number);
            assertThat(inChecking + inSavings).as("exactly one account for " + number).isEqualTo(1);
            assertThat(inSavings == 1 ? "SAVINGS" : "CHECKING").as("type of " + number).isEqualTo(type);
            assertThat(jdbc.queryForObject("SELECT account_type FROM " + t("account_registry") + " WHERE account_number = ?",
                    String.class, number)).isEqualTo(type);
            assertThat(jdbc.queryForObject("SELECT account_type FROM " + t("transaction_logs") + " WHERE account_number = ?",
                    String.class, number)).isEqualTo(type);
        });

        // random: with 39 coin flips, both types turn up (fails about once in 275 billion runs)
        assertThat(users).extracting(u -> u.get("account_type")).contains("CHECKING", "SAVINGS");

        // moved accounts keep their balance
        List<BigDecimal> savingsBalances = jdbc.queryForList("SELECT balance FROM " + t("savings_accounts"), BigDecimal.class);
        assertThat(savingsBalances).allSatisfy(b -> assertThat(b).isEqualByComparingTo("10.00"));

        // overdrawn account stayed checking
        assertThat(jdbc.queryForObject("SELECT account_type FROM " + t("users") + " WHERE account_number = '2025000000'",
                String.class)).isEqualTo("CHECKING");
    }

    @Test
    void emptyDatabase_migratesCleanly() {
        flywayUpTo("8").migrate();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM " + t("users"), Integer.class)).isZero();
    }
}
