package com.mudson.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mudson.TestcontainersConfiguration;
import com.mudson.dto.UserRequests;
import com.mudson.entity.Login;
import com.mudson.repository.LoginRepo;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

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
    @Autowired private LoginRepo loginRepo;

    @Value("${jwt.secret}") private String jwtSecret;
    @Value("${jwt.issuer}") private String jwtIssuer;

    // ---------- helpers ----------

    /** Creates an account with login credentials; returns the account number. All fields unique per call. */
    private String signUp(String username, String password) throws Exception {
        int n = SEQ.incrementAndGet();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        UserRequests req = UserRequests.builder()
                .firstName("Test").lastName("User" + n)
                .email("user-" + suffix + "@example.com")
                .phone("555" + suffix)
                .address(n + " Test St " + suffix)
                .username(username).password(password)
                .build();
        String body = mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseCode").value("002"))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/accountInfo/accountNumber").asText();
    }

    private ResultActions loginRequest(String username, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("username", username, "password", password))));
    }

    private String login(String username, String password) throws Exception {
        String body = loginRequest(username, password)
                .andExpect(jsonPath("$.responseCode").value("008"))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }

    private ResultActions txn(String path, String token, String accountNumber, String amount) throws Exception {
        return mockMvc.perform(post("/api/accounts/" + path)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + token)
                .content("{\"accountNumber\":\"" + accountNumber + "\",\"amount\":" + amount + "}"));
    }

    private static String uniqueUsername() {
        return "user_" + UUID.randomUUID().toString().substring(0, 8);
    }

    // ---------- sign-up ----------

    @Test
    void createAccount_isPublic_andReturnsAccountNumber() throws Exception {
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
                .andExpect(jsonPath("$.accountInfo.accountNumber").exists());
    }

    @Test
    void createAccount_missingRequiredFields_returns011() throws Exception {
        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"OnlyFirst\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseCode").value("011"));
    }

    // ---------- login / logout ----------

    @Test
    void login_success_returnsToken() throws Exception {
        String username = uniqueUsername();
        String account = signUp(username, "s3cret-pass");

        loginRequest(username, "s3cret-pass")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseCode").value("008"))
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.expiresIn").value(3600))
                .andExpect(jsonPath("$.accountInfo.accountNumber").value(account));
    }

    @Test
    void login_wrongPassword_fails() throws Exception {
        String username = uniqueUsername();
        signUp(username, "right-pass");

        loginRequest(username, "wrong-pass")
                .andExpect(jsonPath("$.responseCode").value("009"))
                .andExpect(jsonPath("$.token").doesNotExist());
    }

    @Test
    void login_lockedAccount_fails() throws Exception {
        String username = uniqueUsername();
        signUp(username, "pass-1234");
        Login login = loginRepo.findByUsername(username).orElseThrow();
        login.setLocked(true);
        loginRepo.save(login);

        loginRequest(username, "pass-1234").andExpect(jsonPath("$.responseCode").value("009"));
    }

    @Test
    void logout_revokesToken() throws Exception {
        String username = uniqueUsername();
        String account = signUp(username, "pass-1234");
        String token = login(username, "pass-1234");

        mockMvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseCode").value("010"));

        txn("deposit", token, account, "1").andExpect(status().isUnauthorized());
    }

    // ---------- deposit / withdraw ----------

    @Test
    void depositThenWithdraw_updatesBalance() throws Exception {
        String username = uniqueUsername();
        String account = signUp(username, "pass-1234");
        String token = login(username, "pass-1234");

        txn("deposit", token, account, "100.50")
                .andExpect(jsonPath("$.responseCode").value("006"))
                .andExpect(jsonPath("$.accountInfo.balance").value(100.50));
        txn("withdraw", token, account, "200")
                .andExpect(jsonPath("$.responseCode").value("005"));
        txn("withdraw", token, account, "0.50")
                .andExpect(jsonPath("$.responseCode").value("007"))
                .andExpect(jsonPath("$.accountInfo.balance").value(100.00));
    }

    @Test
    void withdraw_fromSomeoneElsesAccount_isRefused() throws Exception {
        String alice = uniqueUsername();
        String aliceAccount = signUp(alice, "alice-pass");
        String aliceToken = login(alice, "alice-pass");
        txn("deposit", aliceToken, aliceAccount, "50").andExpect(jsonPath("$.responseCode").value("006"));

        String mallory = uniqueUsername();
        signUp(mallory, "mallory-pass");
        String malloryToken = login(mallory, "mallory-pass");

        // Even claiming to be alice in the body doesn't help: the token decides
        mockMvc.perform(post("/api/accounts/withdraw")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + malloryToken)
                        .content("{\"accountNumber\":\"" + aliceAccount + "\",\"amount\":10,\"username\":\"" + alice + "\"}"))
                .andExpect(jsonPath("$.responseCode").value("012"));
    }

    @Test
    void transactionsLog_listsOwnTransactions_andRefusesOthers() throws Exception {
        String username = uniqueUsername();
        String account = signUp(username, "pass-1234");
        String token = login(username, "pass-1234");
        txn("deposit", token, account, "100").andExpect(jsonPath("$.responseCode").value("006"));
        txn("withdraw", token, account, "500").andExpect(jsonPath("$.responseCode").value("005")); // not logged
        txn("withdraw", token, account, "40").andExpect(jsonPath("$.responseCode").value("007"));

        mockMvc.perform(post("/api/accounts/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + token)
                        .content("{\"accountNumber\":\"" + account + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseCode").value("013"))
                .andExpect(jsonPath("$.accountInfo.balance").value(60.00))
                .andExpect(jsonPath("$.transactions.length()").value(2))
                .andExpect(jsonPath("$.transactions[0].transactionType").value("WITHDRAW"))
                .andExpect(jsonPath("$.transactions[0].amount").value(40.00))
                .andExpect(jsonPath("$.transactions[1].transactionType").value("DEPOSIT"))
                .andExpect(jsonPath("$.transactions[1].amount").value(100.00));

        String mallory = uniqueUsername();
        signUp(mallory, "mallory-pass");
        String malloryToken = login(mallory, "mallory-pass");
        mockMvc.perform(post("/api/accounts/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + malloryToken)
                        .content("{\"accountNumber\":\"" + account + "\"}"))
                .andExpect(jsonPath("$.responseCode").value("012"))
                .andExpect(jsonPath("$.transactions").doesNotExist());
    }

    // ---------- token checks ----------

    @Test
    void protectedEndpoint_withoutToken_is401() throws Exception {
        mockMvc.perform(post("/api/accounts/deposit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountNumber\":\"x\",\"amount\":1}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void protectedEndpoint_withTamperedToken_is401() throws Exception {
        String username = uniqueUsername();
        String account = signUp(username, "pass-1234");
        String token = login(username, "pass-1234");
        String tampered = token.substring(0, token.length() - 2) + (token.endsWith("AA") ? "BB" : "AA");

        txn("deposit", tampered, account, "1").andExpect(status().isUnauthorized());
    }

    @Test
    void protectedEndpoint_withExpiredToken_is401() throws Exception {
        String username = uniqueUsername();
        String account = signUp(username, "pass-1234");
        Instant past = Instant.now().minusSeconds(120);
        SignedJWT expired = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), new JWTClaimsSet.Builder()
                .subject(username).issuer(jwtIssuer).jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(past.minusSeconds(3600))).expirationTime(Date.from(past))
                .build());
        expired.sign(new MACSigner(jwtSecret.getBytes(StandardCharsets.UTF_8)));

        txn("deposit", expired.serialize(), account, "1").andExpect(status().isUnauthorized());
    }

    @Test
    void protectedEndpoint_withTokenSignedByAnotherKey_is401() throws Exception {
        SignedJWT forged = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), new JWTClaimsSet.Builder()
                .subject("anyone").issuer(jwtIssuer).jwtID(UUID.randomUUID().toString())
                .expirationTime(Date.from(Instant.now().plusSeconds(600)))
                .build());
        forged.sign(new MACSigner("some-other-secret-that-is-32-bytes-long!!".getBytes(StandardCharsets.UTF_8)));

        txn("deposit", forged.serialize(), "whatever", "1").andExpect(status().isUnauthorized());
    }
}
