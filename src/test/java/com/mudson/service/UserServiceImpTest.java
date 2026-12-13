package com.mudson.service;

import com.mudson.dto.Response;
import com.mudson.dto.UserRequests;
import com.mudson.entity.Account;
import com.mudson.entity.AccountRegistration;
import com.mudson.entity.CheckingAccount;
import com.mudson.entity.SavingsAccount;
import com.mudson.entity.TransactionLog;
import com.mudson.entity.TransactionLog.TransactionType;
import com.mudson.entity.User;
import com.mudson.repository.AccountRegistrationRepo;
import com.mudson.repository.CheckingAccountRepo;
import com.mudson.repository.EmailServices;
import com.mudson.repository.SavingsAccountRepo;
import com.mudson.repository.TransactionLogRepo;
import com.mudson.repository.UserRepo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class UserServiceImpTest {

    private UserRepo userRepo;
    private EmailServices emailServices;
    private TransactionLogRepo transactionLogRepo;
    private CheckingAccountRepo checkingAccountRepo;
    private SavingsAccountRepo savingsAccountRepo;
    private AccountRegistrationRepo accountRegistrationRepo;
    private UserServiceImp userService;

    @BeforeEach
    void setup() {
        userRepo = mock(UserRepo.class);
        emailServices = mock(EmailServices.class);
        transactionLogRepo = mock(TransactionLogRepo.class);
        checkingAccountRepo = mock(CheckingAccountRepo.class);
        savingsAccountRepo = mock(SavingsAccountRepo.class);
        accountRegistrationRepo = mock(AccountRegistrationRepo.class);
        userService = new UserServiceImp(userRepo, emailServices, transactionLogRepo,
                checkingAccountRepo, savingsAccountRepo, accountRegistrationRepo);
    }

    // ---------- getAccountNumber ----------

    @Test
    void getAccountNumber_returnsUsersAccountNumber() {
        User user = new User();
        user.setAccountNumber("2026123456");
        when(userRepo.findById(7L)).thenReturn(Optional.of(user));

        assertThat(userService.getAccountNumber(7L)).isEqualTo("2026123456");
    }

    @Test
    void getAccountNumber_unknownUser_throws() {
        when(userRepo.findById(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.getAccountNumber(7L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("No user with id 7");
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
        assertThat(response.getAccountInfo().getUserId()).isEqualTo(1L);
        assertThat(response.getAccountInfo().getAccountNumber()).hasSize(10);
        assertThat(response.getAccountInfo().getBalance()).isEqualByComparingTo("0");
        assertThat(response.getAccountInfo().getAccountType()).isEqualTo("CHECKING");
        verify(userRepo).save(any(User.class));
        ArgumentCaptor<CheckingAccount> checking = ArgumentCaptor.forClass(CheckingAccount.class);
        verify(checkingAccountRepo).save(checking.capture());
        assertThat(checking.getValue().getAccountNumber()).isEqualTo(response.getAccountInfo().getAccountNumber());
        assertThat(checking.getValue().getUser().getId()).isEqualTo(1L);
        assertRegisteredBeforeSaved(checking.getValue(), checkingAccountRepo);
        verify(emailServices).sendEmailAlerts(any());
    }

    @Test
    void createAccount_defaultsToCheckingAndRecordsTypeOnUser() {
        when(userRepo.save(any(User.class))).thenAnswer(i -> i.getArgument(0));

        userService.createAccount(validSignUp().build());

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepo).save(saved.capture());
        assertThat(saved.getValue().getAccountType()).isEqualTo("CHECKING");
    }

    @Test
    void createAccount_savings_opensSavingsUnderTheUsersNumber() {
        when(userRepo.save(any(User.class))).thenAnswer(i -> i.getArgument(0));

        Response r = userService.createAccount(validSignUp().accountType(" savings ").build());

        assertThat(r.getResponseCode()).isEqualTo("002");
        assertThat(r.getAccountInfo().getAccountType()).isEqualTo("SAVINGS");
        ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);
        verify(userRepo).save(user.capture());
        assertThat(user.getValue().getAccountType()).isEqualTo("SAVINGS");
        ArgumentCaptor<SavingsAccount> savings = ArgumentCaptor.forClass(SavingsAccount.class);
        verify(savingsAccountRepo).save(savings.capture());
        assertThat(savings.getValue().getAccountNumber()).isEqualTo(user.getValue().getAccountNumber());
        assertRegisteredBeforeSaved(savings.getValue(), savingsAccountRepo);
        verify(checkingAccountRepo, never()).save(any());
    }

    @Test
    void createAccount_badAccountType_returns017AndSavesNothing() {
        assertThat(userService.createAccount(validSignUp().accountType("GOLD").build()).getResponseCode()).isEqualTo("017");
        verify(userRepo, never()).save(any());
        verifyNoInteractions(checkingAccountRepo, savingsAccountRepo, accountRegistrationRepo);
    }

    @Test
    void createAccount_missingRequiredField_returns011() {
        assertThat(userService.createAccount(validSignUp().email(null).build()).getResponseCode()).isEqualTo("011");
        assertThat(userService.createAccount(validSignUp().phone(" ").build()).getResponseCode()).isEqualTo("011");
        verify(userRepo, never()).save(any());
    }

    @Test
    void createAccount_existingEmail_returns001() {
        when(userRepo.existsByEmail("john@example.com")).thenReturn(true);
        assertThat(userService.createAccount(validSignUp().build()).getResponseCode()).isEqualTo("001");
        verify(userRepo, never()).save(any());
    }

    @Test
    void createAccount_skipsNumbersAlreadyInTheRegistry() {
        when(accountRegistrationRepo.existsById(anyString())).thenReturn(true, false);
        when(userRepo.save(any(User.class))).thenAnswer(i -> i.getArgument(0));

        assertThat(userService.createAccount(validSignUp().build()).getResponseCode()).isEqualTo("002");
        verify(accountRegistrationRepo, times(2)).existsById(anyString());
    }

    @Test
    void createAccount_retriesWhenAccountNumberTaken() {
        when(userRepo.existsByAccountNumber(anyString())).thenReturn(true, true, false);
        when(userRepo.save(any(User.class))).thenAnswer(i -> i.getArgument(0));

        assertThat(userService.createAccount(validSignUp().build()).getResponseCode()).isEqualTo("002");
        verify(userRepo, times(3)).existsByAccountNumber(anyString());
    }

    // ---------- openAccount ----------

    private User user(long id) {
        User u = new User();
        u.setId(id);
        u.setFirstName("John");
        u.setLastName("Doe");
        return u;
    }

    @Test
    void openAccount_savings_savesAndReturnsNewAccount() {
        User u = user(1);
        when(userRepo.findById(1L)).thenReturn(Optional.of(u));

        Response r = userService.openAccount(UserRequests.builder().userId(1L).accountType("savings").build());

        assertThat(r.getResponseCode()).isEqualTo("016");
        assertThat(r.getAccountInfo().getAccountType()).isEqualTo("SAVINGS");
        assertThat(r.getAccountInfo().getAccountNumber()).hasSize(10);
        assertThat(r.getAccountInfo().getBalance()).isEqualByComparingTo("0");
        ArgumentCaptor<SavingsAccount> captor = ArgumentCaptor.forClass(SavingsAccount.class);
        verify(savingsAccountRepo).save(captor.capture());
        assertThat(captor.getValue().getUser()).isSameAs(u);
        assertRegisteredBeforeSaved(captor.getValue(), savingsAccountRepo);
        verify(checkingAccountRepo, never()).save(any());
    }

    /** The (account_number, user_id) row must reach the database before the account row that references it. */
    private void assertRegisteredBeforeSaved(Account account, org.springframework.data.repository.CrudRepository<?, ?> accountRepo) {
        ArgumentCaptor<AccountRegistration> reg = ArgumentCaptor.forClass(AccountRegistration.class);
        var order = inOrder(accountRegistrationRepo, accountRepo);
        order.verify(accountRegistrationRepo).saveAndFlush(reg.capture());
        order.verify(accountRepo).save(any());
        assertThat(reg.getValue().getAccountNumber()).isEqualTo(account.getAccountNumber());
        assertThat(reg.getValue().getUser()).isSameAs(account.getUser());
        assertThat(reg.getValue().getAccountType()).isEqualTo(account.getAccountType());
    }

    @Test
    void openAccount_checking() {
        when(userRepo.findById(1L)).thenReturn(Optional.of(user(1)));

        Response r = userService.openAccount(UserRequests.builder().userId(1L).accountType("CHECKING").build());

        assertThat(r.getResponseCode()).isEqualTo("016");
        assertThat(r.getAccountInfo().getAccountType()).isEqualTo("CHECKING");
        verify(checkingAccountRepo).save(any(CheckingAccount.class));
    }

    @Test
    void openAccount_badTypeOrUnknownUser() {
        when(userRepo.findById(1L)).thenReturn(Optional.of(user(1)));
        when(userRepo.findById(99L)).thenReturn(Optional.empty());

        assertThat(userService.openAccount(UserRequests.builder().userId(1L).accountType("GOLD").build())
                .getResponseCode()).isEqualTo("017");
        assertThat(userService.openAccount(UserRequests.builder().userId(1L).build())
                .getResponseCode()).isEqualTo("017");
        assertThat(userService.openAccount(UserRequests.builder().userId(99L).accountType("SAVINGS").build())
                .getResponseCode()).isEqualTo("003");
        verify(checkingAccountRepo, never()).save(any());
        verify(savingsAccountRepo, never()).save(any());
        verifyNoInteractions(accountRegistrationRepo);
    }

    // ---------- deposit / withdraw ----------

    private CheckingAccount checking(long userId, String number, String balance) {
        CheckingAccount a = new CheckingAccount(user(userId), number);
        a.setBalance(new BigDecimal(balance));
        when(checkingAccountRepo.findByAccountNumberForUpdate(number)).thenReturn(Optional.of(a));
        when(checkingAccountRepo.findByAccountNumber(number)).thenReturn(Optional.of(a));
        return a;
    }

    private SavingsAccount savings(long userId, String number, String balance) {
        SavingsAccount a = new SavingsAccount(user(userId), number, BigDecimal.ZERO);
        a.setBalance(new BigDecimal(balance));
        when(savingsAccountRepo.findByAccountNumberForUpdate(number)).thenReturn(Optional.of(a));
        when(savingsAccountRepo.findByAccountNumber(number)).thenReturn(Optional.of(a));
        return a;
    }

    private UserRequests txn(Long userId, String accountNumber, String amount) {
        return UserRequests.builder().userId(userId).accountNumber(accountNumber)
                .amount(amount == null ? null : new BigDecimal(amount)).build();
    }

    @Test
    void deposit_addsToThatAccountsBalance() {
        CheckingAccount a = checking(1, "2026000001", "100.00");

        Response r = userService.deposit(txn(1L, "2026000001", "50.25"));

        assertThat(r.getResponseCode()).isEqualTo("006");
        assertThat(a.getBalance()).isEqualByComparingTo("150.25");
        assertThat(r.getAccountInfo().getBalance()).isEqualByComparingTo("150.25");
        assertThat(r.getAccountInfo().getUserId()).isEqualTo(1L);
        assertThat(r.getAccountInfo().getAccountNumber()).isEqualTo("2026000001");
        assertThat(r.getAccountInfo().getAccountType()).isEqualTo("CHECKING");
        assertLogged(a, TransactionType.DEPOSIT, "50.25");
    }

    @Test
    void deposit_findsSavingsAccounts() {
        SavingsAccount a = savings(1, "2026000002", "10.00");

        Response r = userService.deposit(txn(1L, "2026000002", "5"));

        assertThat(r.getResponseCode()).isEqualTo("006");
        assertThat(a.getBalance()).isEqualByComparingTo("15.00");
        assertThat(r.getAccountInfo().getAccountType()).isEqualTo("SAVINGS");
        assertLogged(a, TransactionType.DEPOSIT, "5");
    }

    @Test
    void deposit_rejectsZeroNegativeOrMissingAmount() {
        assertThat(userService.deposit(txn(1L, "2026000001", "0")).getResponseCode()).isEqualTo("004");
        assertThat(userService.deposit(txn(1L, "2026000001", "-5")).getResponseCode()).isEqualTo("004");
        assertThat(userService.deposit(txn(1L, "2026000001", null)).getResponseCode()).isEqualTo("004");
        verifyNoInteractions(checkingAccountRepo, savingsAccountRepo, transactionLogRepo);
    }

    @Test
    void deposit_missingUserIdOrAccountNumber_returns003() {
        assertThat(userService.deposit(txn(null, "2026000001", "10")).getResponseCode()).isEqualTo("003");
        assertThat(userService.deposit(txn(1L, null, "10")).getResponseCode()).isEqualTo("003");
        assertThat(userService.deposit(txn(1L, " ", "10")).getResponseCode()).isEqualTo("003");
        verifyNoInteractions(checkingAccountRepo, savingsAccountRepo, transactionLogRepo);
    }

    @Test
    void deposit_unknownAccountNumber_returns003() {
        assertThat(userService.deposit(txn(1L, "2026999999", "10")).getResponseCode()).isEqualTo("003");
        verifyNoInteractions(transactionLogRepo);
    }

    @Test
    void deposit_someoneElsesAccount_returns003AndLeavesItAlone() {
        CheckingAccount a = checking(2, "2026000001", "100.00");

        assertThat(userService.deposit(txn(1L, "2026000001", "10")).getResponseCode()).isEqualTo("003");
        assertThat(a.getBalance()).isEqualByComparingTo("100.00");
        verifyNoInteractions(transactionLogRepo);
    }

    @Test
    void withdraw_subtractsFromBalance() {
        CheckingAccount a = checking(1, "2026000001", "100.00");

        Response r = userService.withdraw(txn(1L, "2026000001", "100.00"));

        assertThat(r.getResponseCode()).isEqualTo("007");
        assertThat(a.getBalance()).isEqualByComparingTo("0");
        assertLogged(a, TransactionType.WITHDRAW, "100.00");
    }

    @Test
    void withdraw_insufficientFunds_leavesBalanceUnchanged() {
        SavingsAccount a = savings(1, "2026000002", "20.00");

        Response r = userService.withdraw(txn(1L, "2026000002", "20.01"));

        assertThat(r.getResponseCode()).isEqualTo("005");
        assertThat(a.getBalance()).isEqualByComparingTo("20.00");
        verifyNoInteractions(transactionLogRepo);
    }

    @Test
    void withdraw_checkingCanUseItsOverdraft() {
        CheckingAccount a = checking(1, "2026000001", "20.00");
        a.setOverdraftLimit(new BigDecimal("50.00"));

        assertThat(userService.withdraw(txn(1L, "2026000001", "70.00")).getResponseCode()).isEqualTo("007");
        assertThat(a.getBalance()).isEqualByComparingTo("-50.00");
        assertThat(userService.withdraw(txn(1L, "2026000001", "0.01")).getResponseCode()).isEqualTo("005");
    }

    @Test
    void withdraw_unknownMissingOrSomeoneElsesAccount_returns003() {
        checking(2, "2026000001", "100.00");
        assertThat(userService.withdraw(txn(1L, "2026999999", "10")).getResponseCode()).isEqualTo("003");
        assertThat(userService.withdraw(txn(null, "2026000001", "10")).getResponseCode()).isEqualTo("003");
        assertThat(userService.withdraw(txn(1L, null, "10")).getResponseCode()).isEqualTo("003");
        assertThat(userService.withdraw(txn(1L, "2026000001", "10")).getResponseCode()).isEqualTo("003");
        verifyNoInteractions(transactionLogRepo);
    }

    private void assertLogged(Account account, TransactionType type, String amount) {
        ArgumentCaptor<TransactionLog> captor = ArgumentCaptor.forClass(TransactionLog.class);
        verify(transactionLogRepo).save(captor.capture());
        TransactionLog log = captor.getValue();
        assertThat(log.getUser()).isSameAs(account.getUser());
        assertThat(log.getAccountNumber()).isEqualTo(account.getAccountNumber());
        assertThat(log.getAccountType()).isEqualTo(account.getAccountType());
        assertThat(log.getTransactionType()).isEqualTo(type);
        assertThat(log.getAmount()).isEqualByComparingTo(amount);
    }

    // ---------- transaction history ----------

    @Test
    void transactionsLog_returnsThatAccountsEntriesNewestFirst() {
        SavingsAccount a = savings(1, "2026000002", "70.00");
        TransactionLog newer = new TransactionLog(a, TransactionType.WITHDRAW, new BigDecimal("30.00"));
        newer.setId(2L);
        newer.setCreatedAt(LocalDateTime.of(2026, 12, 2, 10, 0));
        TransactionLog older = new TransactionLog(a, TransactionType.DEPOSIT, new BigDecimal("100.00"));
        older.setId(1L);
        older.setCreatedAt(LocalDateTime.of(2026, 12, 1, 10, 0));
        when(transactionLogRepo.findByAccountNumberOrderByCreatedAtDesc("2026000002")).thenReturn(List.of(newer, older));

        Response r = userService.transactionsLog(txn(1L, "2026000002", null));

        assertThat(r.getResponseCode()).isEqualTo("013");
        assertThat(r.getAccountInfo().getBalance()).isEqualByComparingTo("70.00");
        assertThat(r.getAccountInfo().getAccountNumber()).isEqualTo("2026000002");
        assertThat(r.getTransactions()).hasSize(2);
        assertThat(r.getTransactions().get(0).getTransactionType()).isEqualTo("WITHDRAW");
        assertThat(r.getTransactions().get(0).getAmount()).isEqualByComparingTo("30.00");
        assertThat(r.getTransactions().get(1).getTransactionType()).isEqualTo("DEPOSIT");
        // read-only: no row lock
        verify(savingsAccountRepo, never()).findByAccountNumberForUpdate(any());
    }

    @Test
    void transactionsLog_unknownMissingOrSomeoneElsesAccount_returns003() {
        checking(2, "2026000001", "100.00");
        assertThat(userService.transactionsLog(txn(1L, "2026999999", null)).getResponseCode()).isEqualTo("003");
        assertThat(userService.transactionsLog(txn(null, "2026000001", null)).getResponseCode()).isEqualTo("003");
        assertThat(userService.transactionsLog(txn(1L, null, null)).getResponseCode()).isEqualTo("003");
        assertThat(userService.transactionsLog(txn(1L, "2026000001", null)).getResponseCode()).isEqualTo("003");
        verifyNoInteractions(transactionLogRepo);
    }

    // ---------- getHealth ----------

    @Test
    void getHealth_databaseAnswers_isUp() {
        when(userRepo.ping()).thenReturn(1);

        Response resp = userService.getHealth();

        assertThat(resp.getResponseCode()).isEqualTo("014");
        assertThat(resp.getResponseMessage()).isEqualTo("UP");
    }

    @Test
    void getHealth_databaseUnreachable_isDown() {
        when(userRepo.ping()).thenThrow(new DataAccessResourceFailureException("connection refused"));

        Response resp = userService.getHealth();

        assertThat(resp.getResponseCode()).isEqualTo("015");
        assertThat(resp.getResponseMessage()).startsWith("DOWN");
    }
}
