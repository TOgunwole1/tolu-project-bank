package com.mudson.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mudson.TestcontainersConfiguration;
import com.mudson.dto.UserRequests;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public class UserControllerIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbc;

    // ---------- helpers ----------

    /** A new user and the checking account sign-up opened for them. */
    private record SignUp(long userId, String accountNumber) {}

    /** Signs up a new user. All fields unique per call. */
    private SignUp signUp() throws Exception {
        int n = SEQ.incrementAndGet();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        UserRequests req = UserRequests.builder()
                .firstName("Test").lastName("User" + n)
                .email("user-" + suffix + "@example.com")
                .phone("555" + suffix)
                .address(n + " Test St " + suffix)
                .build();
        String body = mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseCode").value("002"))
                .andReturn().getResponse().getContentAsString();
        var info = objectMapper.readTree(body).at("/accountInfo");
        return new SignUp(info.get("userId").asLong(), info.get("accountNumber").asText());
    }

    private ResultActions txn(String path, Object userId, String accountNumber, String amount) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("userId", userId);
        body.put("accountNumber", accountNumber);
        body.put("amount", amount == null ? null : new BigDecimal(amount));
        return mockMvc.perform(post("/api/accounts/" + path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    /** Opens another account for the user; returns its account number. */
    private String open(long userId, String accountType) throws Exception {
        String body = mockMvc.perform(post("/api/accounts/open")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":" + userId + ",\"accountType\":\"" + accountType + "\"}"))
                .andExpect(jsonPath("$.responseCode").value("016"))
                .andExpect(jsonPath("$.accountInfo.accountType").value(accountType))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/accountInfo/accountNumber").asText();
    }

    // ---------- sign-up ----------

    @Test
    void createAccount_returnsUserIdAndAccountNumber() throws Exception {
        UserRequests req = UserRequests.builder()
                .firstName("Tolu").lastName("Tester")
                .email("signup-" + UUID.randomUUID() + "@example.com")
                .phone("1" + System.nanoTime() % 1_000_000_000L)
                .address("123 Main St " + UUID.randomUUID())
                .build();

        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseCode").value("002"))
                .andExpect(jsonPath("$.accountInfo.userId").isNumber())
                .andExpect(jsonPath("$.accountInfo.accountNumber").exists())
                .andExpect(jsonPath("$.accountInfo.accountType").value("CHECKING"));
    }

    @Test
    void createAccount_savings_opensASavingsAccountUnderTheUsersNumber() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        UserRequests req = UserRequests.builder()
                .firstName("Saver").lastName("Tester")
                .email("saver-" + suffix + "@example.com").phone("777" + suffix).address("9 Savings Rd " + suffix)
                .accountType("SAVINGS")
                .build();
        String body = mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(jsonPath("$.responseCode").value("002"))
                .andExpect(jsonPath("$.accountInfo.accountType").value("SAVINGS"))
                .andReturn().getResponse().getContentAsString();
        var info = objectMapper.readTree(body).at("/accountInfo");
        long userId = info.get("userId").asLong();
        String number = info.get("accountNumber").asText();

        assertThat(jdbc.queryForObject("SELECT account_type FROM users WHERE id = ?", String.class, userId))
                .isEqualTo("SAVINGS");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM savings_accounts WHERE account_number = ?", Integer.class, number))
                .isEqualTo(1);
        txn("deposit", userId, number, "12").andExpect(jsonPath("$.responseCode").value("006"));
        txn("withdraw", userId, number, "12.01").andExpect(jsonPath("$.responseCode").value("005"));  // no overdraft on savings
    }

    @Test
    void database_rejectsAUserWhoseAccountTypeDoesntMatchTheirAccount() throws Exception {
        SignUp u = signUp();   // checking
        assertThatThrownBy(() -> jdbc.update("UPDATE users SET account_type = 'SAVINGS' WHERE id = ?", u.userId()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT account_type FROM users WHERE id = ?", String.class, u.userId()))
                .isEqualTo("CHECKING");
    }

    @Test
    void createAccount_missingRequiredFields_returns011() throws Exception {
        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"OnlyFirst\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseCode").value("011"));
    }

    // ---------- deposit / withdraw ----------

    @Test
    void depositThenWithdraw_updatesTheCheckingAccountFromSignUp() throws Exception {
        SignUp u = signUp();

        txn("deposit", u.userId(), u.accountNumber(), "100.50")
                .andExpect(jsonPath("$.responseCode").value("006"))
                .andExpect(jsonPath("$.accountInfo.userId").value(u.userId()))
                .andExpect(jsonPath("$.accountInfo.accountNumber").value(u.accountNumber()))
                .andExpect(jsonPath("$.accountInfo.balance").value(100.50));
        txn("withdraw", u.userId(), u.accountNumber(), "200")
                .andExpect(jsonPath("$.responseCode").value("005"));
        txn("withdraw", u.userId(), u.accountNumber(), "0.50")
                .andExpect(jsonPath("$.responseCode").value("007"))
                .andExpect(jsonPath("$.accountInfo.balance").value(100.00));

        BigDecimal stored = jdbc.queryForObject(
                "SELECT balance FROM checking_accounts WHERE account_number = ?", BigDecimal.class, u.accountNumber());
        assertThat(stored).isEqualByComparingTo("100.00");
    }

    @Test
    void savingsAccount_hasItsOwnBalance() throws Exception {
        SignUp u = signUp();
        String savings = open(u.userId(), "SAVINGS");

        txn("deposit", u.userId(), savings, "80")
                .andExpect(jsonPath("$.responseCode").value("006"))
                .andExpect(jsonPath("$.accountInfo.accountType").value("SAVINGS"))
                .andExpect(jsonPath("$.accountInfo.balance").value(80.00));
        txn("deposit", u.userId(), u.accountNumber(), "5")
                .andExpect(jsonPath("$.accountInfo.balance").value(5.00));
        txn("withdraw", u.userId(), savings, "80.01")
                .andExpect(jsonPath("$.responseCode").value("005"));
    }

    @Test
    void deposit_unknownMissingOrSomeoneElsesAccount_returns003() throws Exception {
        SignUp me = signUp();
        SignUp other = signUp();

        txn("deposit", Long.MAX_VALUE, me.accountNumber(), "10").andExpect(jsonPath("$.responseCode").value("003"));
        txn("deposit", null, me.accountNumber(), "10").andExpect(jsonPath("$.responseCode").value("003"));
        txn("deposit", me.userId(), null, "10").andExpect(jsonPath("$.responseCode").value("003"));
        txn("deposit", me.userId(), "0000000000", "10").andExpect(jsonPath("$.responseCode").value("003"));
        txn("deposit", me.userId(), other.accountNumber(), "10").andExpect(jsonPath("$.responseCode").value("003"));
    }

    @Test
    void openAccount_badType_returns017() throws Exception {
        SignUp u = signUp();
        mockMvc.perform(post("/api/accounts/open")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":" + u.userId() + ",\"accountType\":\"GOLD\"}"))
                .andExpect(jsonPath("$.responseCode").value("017"));
    }

    @Test
    void transactionsLog_listsOnlyThatAccountsTransactionsNewestFirst() throws Exception {
        SignUp u = signUp();
        String savings = open(u.userId(), "SAVINGS");
        txn("deposit", u.userId(), u.accountNumber(), "100").andExpect(jsonPath("$.responseCode").value("006"));
        txn("withdraw", u.userId(), u.accountNumber(), "500").andExpect(jsonPath("$.responseCode").value("005")); // not logged
        txn("withdraw", u.userId(), u.accountNumber(), "40").andExpect(jsonPath("$.responseCode").value("007"));
        txn("deposit", u.userId(), savings, "7").andExpect(jsonPath("$.responseCode").value("006"));    // other account

        txn("transactions", u.userId(), u.accountNumber(), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseCode").value("013"))
                .andExpect(jsonPath("$.accountInfo.balance").value(60.00))
                .andExpect(jsonPath("$.transactions.length()").value(2))
                .andExpect(jsonPath("$.transactions[0].transactionType").value("WITHDRAW"))
                .andExpect(jsonPath("$.transactions[0].amount").value(40.00))
                .andExpect(jsonPath("$.transactions[1].transactionType").value("DEPOSIT"))
                .andExpect(jsonPath("$.transactions[1].amount").value(100.00));

        txn("transactions", u.userId(), savings, null)
                .andExpect(jsonPath("$.transactions.length()").value(1))
                .andExpect(jsonPath("$.transactions[0].amount").value(7.00));

        String loggedType = jdbc.queryForObject(
                "SELECT account_type FROM transaction_logs WHERE account_number = ?", String.class, savings);
        assertThat(loggedType).isEqualTo("SAVINGS");
    }

    // ---------- account_number bundled with user_id (V6) ----------

    @Test
    void openedAccounts_areRegisteredWithTheirOwner() throws Exception {
        SignUp u = signUp();
        String savings = open(u.userId(), "SAVINGS");

        Map<String, Object> checkingRow = jdbc.queryForMap(
                "SELECT user_id, account_type FROM account_registry WHERE account_number = ?", u.accountNumber());
        assertThat(((Number) checkingRow.get("user_id")).longValue()).isEqualTo(u.userId());
        assertThat(checkingRow.get("account_type")).isEqualTo("CHECKING");

        Map<String, Object> savingsRow = jdbc.queryForMap(
                "SELECT user_id, account_type FROM account_registry WHERE account_number = ?", savings);
        assertThat(((Number) savingsRow.get("user_id")).longValue()).isEqualTo(u.userId());
        assertThat(savingsRow.get("account_type")).isEqualTo("SAVINGS");
    }

    @Test
    void database_rejectsALogPairingAnAccountWithTheWrongUserOrType() throws Exception {
        SignUp me = signUp();
        SignUp other = signUp();
        String insert = "INSERT INTO transaction_logs (user_id, account_number, account_type, transaction_type, amount) "
                + "VALUES (?, ?, ?, 'DEPOSIT', 1)";

        // correct bundle is accepted
        jdbc.update(insert, me.userId(), me.accountNumber(), "CHECKING");

        // someone else's user id with my account number
        assertThatThrownBy(() -> jdbc.update(insert, other.userId(), me.accountNumber(), "CHECKING"))
                .isInstanceOf(DataIntegrityViolationException.class);
        // a number that isn't registered
        assertThatThrownBy(() -> jdbc.update(insert, me.userId(), "0000000000", "CHECKING"))
                .isInstanceOf(DataIntegrityViolationException.class);
        // right user and number, wrong type
        assertThatThrownBy(() -> jdbc.update(insert, me.userId(), me.accountNumber(), "SAVINGS"))
                .isInstanceOf(DataIntegrityViolationException.class);
        // number without a type
        assertThatThrownBy(() -> jdbc.update(insert, me.userId(), me.accountNumber(), null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void database_rejectsAnAccountThatIsntRegisteredToThatUserAndType() throws Exception {
        SignUp me = signUp();
        SignUp other = signUp();

        // my registered checking number, but for another user
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO checking_accounts (user_id, account_number) VALUES (?, ?)",
                other.userId(), me.accountNumber()))
                .isInstanceOf(DataIntegrityViolationException.class);
        // my checking number reused as a savings account of mine
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO savings_accounts (user_id, account_number) VALUES (?, ?)",
                me.userId(), me.accountNumber()))
                .isInstanceOf(DataIntegrityViolationException.class);
        // a number nobody registered
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO checking_accounts (user_id, account_number) VALUES (?, ?)",
                me.userId(), "0000000001"))
                .isInstanceOf(DataIntegrityViolationException.class);
        // registry: one number can't belong to two users
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO account_registry (account_number, user_id, account_type) VALUES (?, ?, 'SAVINGS')",
                me.accountNumber(), other.userId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---------- removed login ----------

    @Test
    void loginEndpoints_areGone() throws Exception {
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isNotFound());
    }

    @Test
    void loginTable_isDroppedByMigration() {
        Integer tables = jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_name = 'login'", Integer.class);
        assertThat(tables).isZero();
    }

    // ---------- account number ----------

    @Test
    void getAccountNumber_returnsTheUsersAccountNumber() throws Exception {
        long userId = signUp().userId();
        String expected = jdbc.queryForObject(
                "SELECT account_number FROM users WHERE id = ?", String.class, userId);

        mockMvc.perform(get("/api/accounts/" + userId + "/account-number"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId))
                .andExpect(jsonPath("$.accountNumber").value(expected));
    }

    @Test
    void getAccountNumber_unknownUser_is404() throws Exception {
        mockMvc.perform(get("/api/accounts/999999999/account-number"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("No user with id 999999999"));
    }

    // ---------- health ----------

    @Test
    void health_isUp() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseCode").value("014"))
                .andExpect(jsonPath("$.responseMessage").value("UP"));
    }
}
