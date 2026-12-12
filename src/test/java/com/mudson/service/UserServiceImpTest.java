package com.mudson.service;

import com.mudson.config.JwtService;
import com.mudson.dto.Response;
import com.mudson.dto.UserRequests;
import com.mudson.entity.Login;
import com.mudson.entity.TransactionLog;
import com.mudson.entity.TransactionLog.TransactionType;
import com.mudson.entity.User;
import com.mudson.repository.EmailServices;
import com.mudson.repository.TransactionLogRepo;
import com.mudson.repository.UserRepo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class UserServiceImpTest {

    private UserRepo userRepo;
    private EmailServices emailServices;
    private LoginService loginService;
    private JwtService jwtService;
    private TransactionLogRepo transactionLogRepo;
    private UserServiceImp userService;

    @BeforeEach
    void setup() {
        userRepo = mock(UserRepo.class);
        emailServices = mock(EmailServices.class);
        loginService = mock(LoginService.class);
        jwtService = new JwtService("unit-test-secret-at-least-32-bytes-long", "tolu-project-bank", 3600);
        transactionLogRepo = mock(TransactionLogRepo.class);
        userService = new UserServiceImp(userRepo, emailServices, loginService, jwtService, transactionLogRepo);
    }

    // ---------- createAccount ----------

    private UserRequests.UserRequestsBuilder validSignUp() {
        return UserRequests.builder()
                .firstName("John").lastName("Doe")
                .email("john@example.com").phone("1234567890").address("123 Main St");
    }

    @Test
    void createAccount_happyPath_savesAndSendsEmail() {
        when(userRepo.save(any(User.class))).thenAnswer(i -> {
            User u = i.getArgument(0);
            u.setId(1L);
            return u;
        });

        Response response = userService.createAccount(validSignUp().build());

        assertThat(response.getResponseCode()).isEqualTo("002");
        assertThat(response.getAccountInfo().getAccountNumber()).hasSize(10);
        assertThat(response.getAccountInfo().getBalance()).isEqualByComparingTo("0");
        verify(userRepo).save(any(User.class));
        verify(loginService, never()).save(any());
        verify(emailServices).sendEmailAlerts(any());
    }

    @Test
    void createAccount_withCredentials_createsLinkedLogin() {
        when(userRepo.save(any(User.class))).thenAnswer(i -> i.getArgument(0));

        Response response = userService.createAccount(validSignUp().username("john").password("pw").build());

        assertThat(response.getResponseCode()).isEqualTo("002");
        ArgumentCaptor<Login> captor = ArgumentCaptor.forClass(Login.class);
        verify(loginService).save(captor.capture());
        assertThat(captor.getValue().getUsername()).isEqualTo("john");
        assertThat(captor.getValue().getUser()).isNotNull();
    }

    @Test
    void createAccount_missingRequiredField_returns011() {
        assertThat(userService.createAccount(validSignUp().email(null).build()).getResponseCode()).isEqualTo("011");
        assertThat(userService.createAccount(validSignUp().phone(" ").build()).getResponseCode()).isEqualTo("011");
        verify(userRepo, never()).save(any());
    }

    @Test
    void createAccount_usernameWithoutPassword_returns011() {
        assertThat(userService.createAccount(validSignUp().username("john").build()).getResponseCode()).isEqualTo("011");
        verify(userRepo, never()).save(any());
    }

    @Test
    void createAccount_existingEmail_returns001() {
        when(userRepo.existsByEmail("john@example.com")).thenReturn(true);
        assertThat(userService.createAccount(validSignUp().build()).getResponseCode()).isEqualTo("001");
        verify(userRepo, never()).save(any());
    }

    @Test
    void createAccount_takenUsername_returns001() {
        when(loginService.existsByUsername("john")).thenReturn(true);
        Response r = userService.createAccount(validSignUp().username("john").password("pw").build());
        assertThat(r.getResponseCode()).isEqualTo("001");
        verify(userRepo, never()).save(any());
    }

    @Test
    void createAccount_retriesWhenAccountNumberTaken() {
        when(userRepo.existsByAccountNumber(anyString())).thenReturn(true, true, false);
        when(userRepo.save(any(User.class))).thenAnswer(i -> i.getArgument(0));

        assertThat(userService.createAccount(validSignUp().build()).getResponseCode()).isEqualTo("002");
        verify(userRepo, times(3)).existsByAccountNumber(anyString());
    }

    // ---------- deposit / withdraw ----------

    private User account(long id, String number, String balance) {
        User u = new User();
        u.setId(id);
        u.setFirstName("John");
        u.setLastName("Doe");
        u.setAccountNumber(number);
        u.setBalance(new BigDecimal(balance));
        return u;
    }

    private void owns(String username, User account) {
        Login login = new Login();
        login.setUsername(username);
        login.setUser(account);
        when(loginService.findByUsername(username)).thenReturn(Optional.of(login));
    }

    private UserRequests txn(String number, String amount, String username) {
        return UserRequests.builder().accountNumber(number).username(username)
                .amount(amount == null ? null : new BigDecimal(amount)).build();
    }

    @Test
    void deposit_addsToBalance() {
        User u = account(1, "2026000001", "100.00");
        when(userRepo.findByAccountNumberForUpdate("2026000001")).thenReturn(Optional.of(u));

        Response r = userService.deposit(txn("2026000001", "50.25", null));

        assertThat(r.getResponseCode()).isEqualTo("006");
        assertThat(u.getBalance()).isEqualByComparingTo("150.25");
        assertThat(r.getAccountInfo().getBalance()).isEqualByComparingTo("150.25");
        assertLogged(u, TransactionType.DEPOSIT, "50.25");
    }

    @Test
    void deposit_rejectsZeroNegativeOrMissingAmount() {
        assertThat(userService.deposit(txn("2026000001", "0", null)).getResponseCode()).isEqualTo("004");
        assertThat(userService.deposit(txn("2026000001", "-5", null)).getResponseCode()).isEqualTo("004");
        assertThat(userService.deposit(txn("2026000001", null, null)).getResponseCode()).isEqualTo("004");
        verify(userRepo, never()).findByAccountNumberForUpdate(any());
        verifyNoInteractions(transactionLogRepo);
    }

    @Test
    void deposit_unknownAccount() {
        when(userRepo.findByAccountNumberForUpdate("nope")).thenReturn(Optional.empty());
        assertThat(userService.deposit(txn("nope", "10", null)).getResponseCode()).isEqualTo("003");
        verifyNoInteractions(transactionLogRepo);
    }

    @Test
    void withdraw_byOwner_subtractsFromBalance() {
        User u = account(1, "2026000001", "100.00");
        when(userRepo.findByAccountNumberForUpdate("2026000001")).thenReturn(Optional.of(u));
        owns("john", u);

        Response r = userService.withdraw(txn("2026000001", "100.00", "john"));

        assertThat(r.getResponseCode()).isEqualTo("007");
        assertThat(u.getBalance()).isEqualByComparingTo("0");
        assertLogged(u, TransactionType.WITHDRAW, "100.00");
    }

    @Test
    void withdraw_insufficientFunds_leavesBalanceUnchanged() {
        User u = account(1, "2026000001", "20.00");
        when(userRepo.findByAccountNumberForUpdate("2026000001")).thenReturn(Optional.of(u));
        owns("john", u);

        Response r = userService.withdraw(txn("2026000001", "20.01", "john"));

        assertThat(r.getResponseCode()).isEqualTo("005");
        assertThat(u.getBalance()).isEqualByComparingTo("20.00");
        verifyNoInteractions(transactionLogRepo);
    }

    @Test
    void withdraw_byNonOwner_isRefused() {
        User victim = account(1, "2026000001", "500.00");
        when(userRepo.findByAccountNumberForUpdate("2026000001")).thenReturn(Optional.of(victim));
        owns("mallory", account(2, "2026000002", "0"));

        Response r = userService.withdraw(txn("2026000001", "10", "mallory"));

        assertThat(r.getResponseCode()).isEqualTo("012");
        assertThat(victim.getBalance()).isEqualByComparingTo("500.00");
        verifyNoInteractions(transactionLogRepo);
    }

    private void assertLogged(User user, TransactionType type, String amount) {
        ArgumentCaptor<TransactionLog> captor = ArgumentCaptor.forClass(TransactionLog.class);
        verify(transactionLogRepo).save(captor.capture());
        TransactionLog log = captor.getValue();
        assertThat(log.getUser()).isSameAs(user);
        assertThat(log.getTransactionType()).isEqualTo(type);
        assertThat(log.getAmount()).isEqualByComparingTo(amount);
    }

    @Test
    void withdraw_withoutCaller_isRefused() {
        User u = account(1, "2026000001", "500.00");
        when(userRepo.findByAccountNumberForUpdate("2026000001")).thenReturn(Optional.of(u));
        assertThat(userService.withdraw(txn("2026000001", "10", null)).getResponseCode()).isEqualTo("012");
    }

    // ---------- transaction history ----------

    @Test
    void transactionsLog_byOwner_returnsEntriesNewestFirst() {
        User u = account(1, "2026000001", "70.00");
        when(userRepo.findByAccountNumber("2026000001")).thenReturn(Optional.of(u));
        owns("john", u);
        TransactionLog newer = new TransactionLog(u, TransactionType.WITHDRAW, new BigDecimal("30.00"));
        newer.setId(2L);
        newer.setCreatedAt(LocalDateTime.of(2026, 12, 2, 10, 0));
        TransactionLog older = new TransactionLog(u, TransactionType.DEPOSIT, new BigDecimal("100.00"));
        older.setId(1L);
        older.setCreatedAt(LocalDateTime.of(2026, 12, 1, 10, 0));
        when(transactionLogRepo.findByUserIdOrderByCreatedAtDesc(u.getId())).thenReturn(List.of(newer, older));

        Response r = userService.transactionsLog(txn("2026000001", null, "john"));

        assertThat(r.getResponseCode()).isEqualTo("013");
        assertThat(r.getAccountInfo().getBalance()).isEqualByComparingTo("70.00");
        assertThat(r.getTransactions()).hasSize(2);
        assertThat(r.getTransactions().get(0).getTransactionType()).isEqualTo("WITHDRAW");
        assertThat(r.getTransactions().get(0).getAmount()).isEqualByComparingTo("30.00");
        assertThat(r.getTransactions().get(1).getTransactionType()).isEqualTo("DEPOSIT");
    }

    @Test
    void transactionsLog_byNonOwner_isRefused() {
        User victim = account(1, "2026000001", "500.00");
        when(userRepo.findByAccountNumber("2026000001")).thenReturn(Optional.of(victim));
        owns("mallory", account(2, "2026000002", "0"));

        Response r = userService.transactionsLog(txn("2026000001", null, "mallory"));

        assertThat(r.getResponseCode()).isEqualTo("012");
        assertThat(r.getTransactions()).isNull();
        verifyNoInteractions(transactionLogRepo);
    }

    @Test
    void transactionsLog_unknownAccount() {
        when(userRepo.findByAccountNumber("nope")).thenReturn(Optional.empty());
        assertThat(userService.transactionsLog(txn("nope", null, "john")).getResponseCode()).isEqualTo("003");
    }

    // ---------- login / logout ----------

    @Test
    void login_success_returnsVerifiableToken() {
        Login login = new Login();
        login.setUser(account(1, "2026000001", "5.00"));
        when(loginService.authenticate("john", "pw")).thenReturn(true);
        when(loginService.findByUsername("john")).thenReturn(Optional.of(login));

        Response r = userService.login(UserRequests.builder().username("john").password("pw").build());

        assertThat(r.getResponseCode()).isEqualTo("008");
        assertThat(r.getAccountInfo().getAccountNumber()).isEqualTo("2026000001");
        assertThat(r.getExpiresIn()).isEqualTo(3600L);
        assertThat(jwtService.verify(r.getToken())).hasValueSatisfying(c -> assertThat(c.getSubject()).isEqualTo("john"));
    }

    @Test
    void login_badCredentials() {
        when(loginService.authenticate("john", "wrong")).thenReturn(false);
        Response r = userService.login(UserRequests.builder().username("john").password("wrong").build());
        assertThat(r.getResponseCode()).isEqualTo("009");
        assertThat(r.getAccountInfo()).isNull();
        assertThat(r.getToken()).isNull();
    }

    @Test
    void logout_returnsSuccess() {
        assertThat(userService.logout(new UserRequests()).getResponseCode()).isEqualTo("010");
    }
}
