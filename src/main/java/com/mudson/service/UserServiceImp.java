package com.mudson.service;

import com.mudson.dto.AccountInfo;
import com.mudson.dto.EmailDetails;
import com.mudson.dto.TransactionInfo;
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
import com.mudson.util.AccountUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
public class UserServiceImp implements Userservice {

    /** Attempts at generating an account number that isn't already taken. */
    private static final int ACCOUNT_NUMBER_ATTEMPTS = 10;

    private final UserRepo userRepo;

    // Email service is optional at runtime (tests may provide a mock). Make it nullable.
    private final EmailServices emailServices;

    private final TransactionLogRepo transactionLogRepo;

    private final CheckingAccountRepo checkingAccountRepo;

    private final SavingsAccountRepo savingsAccountRepo;

    private final AccountRegistrationRepo accountRegistrationRepo;

    // Use constructor injection for clarity and testability
    public UserServiceImp(@Autowired UserRepo userRepo,
                          @Autowired(required = false) EmailServices emailServices,
                          @Autowired TransactionLogRepo transactionLogRepo,
                          @Autowired CheckingAccountRepo checkingAccountRepo,
                          @Autowired SavingsAccountRepo savingsAccountRepo,
                          @Autowired AccountRegistrationRepo accountRegistrationRepo) {
        this.userRepo = userRepo;
        this.emailServices = emailServices;
        this.transactionLogRepo = transactionLogRepo;
        this.checkingAccountRepo = checkingAccountRepo;
        this.savingsAccountRepo = savingsAccountRepo;
        this.accountRegistrationRepo = accountRegistrationRepo;
    }

    @Override
    @Transactional
    public Response createAccount(UserRequests userrequest) {
        // The database requires these (see db/migration/V1__init.sql)
        if (isBlank(userrequest.getFirstName()) || isBlank(userrequest.getLastName())
                || isBlank(userrequest.getEmail()) || isBlank(userrequest.getPhone())
                || isBlank(userrequest.getAddress())) {
            return response(AccountUtil.MISSING_FIELDS_CODE, AccountUtil.MISSING_FIELDS_MSG, null);
        }

        // Type of the user's first account; CHECKING unless the request asks for SAVINGS.
        String accountType = isBlank(userrequest.getAccountType()) ? "CHECKING" : normalizeType(userrequest.getAccountType());
        if (!isValidType(accountType)) {
            return response(AccountUtil.INVALID_ACC_TYPE_CODE, AccountUtil.INVALID_ACC_TYPE_MSG, null);
        }

        /*
         * Check if a user with the same email, address, or phone already exists.
         */
        if (userRepo.existsByEmail(userrequest.getEmail()) ||
                userRepo.existsByAddress(userrequest.getAddress()) ||
                userRepo.existsByPhone(userrequest.getPhone())) {
            return response(AccountUtil.EXISTS_CODE, AccountUtil.EXISTS_MESSAGE, null);
        }

        /*
         * Create a new user account and save it to the database.
         */
        User newUser = new User();
        newUser.setFirstName(userrequest.getFirstName());
        newUser.setLastName(userrequest.getLastName());
        newUser.setOtherName(userrequest.getOtherName());
        newUser.setGender(userrequest.getGender());
        newUser.setPhone(userrequest.getPhone());
        newUser.setEmail(userrequest.getEmail());
        newUser.setAlternatePhone(userrequest.getAlternatePhone());
        newUser.setAddress(userrequest.getAddress());
        newUser.setBalance(BigDecimal.ZERO); // Default balance
        newUser.setAccountNumber(newAccountNumber());
        newUser.setAccountType(accountType);

        User savedUser = userRepo.save(newUser);  // Save the new user to the database

        // Every new user starts with one account under their account number, of the type they chose,
        // so the number returned below is ready for deposits straight away.
        Account firstAccount = saveNewAccount(newAccount(accountType, savedUser, savedUser.getAccountNumber()));

        //Send email Alerts
        EmailDetails emailDetails = new EmailDetails();
        emailDetails.setRecipient(savedUser.getEmail());
        emailDetails.setSubject("ACCOUNT CREATION");
        StringBuilder body = new StringBuilder();
        body.append("Account created successfully,\n");
        body.append("Account Details:\n");
        body.append("Account Name: ").append(savedUser.getFirstName()).append(" ").append(savedUser.getLastName()).append("\n");
        body.append("Account Email: ").append(savedUser.getEmail()).append("\n");
        body.append("Account Phone: ").append(savedUser.getPhone()).append("\n");
        body.append("Account Number: ").append(savedUser.getAccountNumber()).append("\n");
        body.append("Account Type: ").append(firstAccount.getAccountType()).append("\n");
        body.append("Creation Time: ").append(savedUser.getCreatedAt());
        emailDetails.setBody(body.toString());
        // Guard against missing email service to avoid NullPointerException
        if (emailServices != null) {
            emailServices.sendEmailAlerts(emailDetails);
        } else {
            System.out.println("Email service not available - skipped sending email to " + savedUser.getEmail());
        }

        return response(AccountUtil.ACC_CREATED_CODE, AccountUtil.ACC_CREATED_MSG, toAccountInfo(firstAccount));
    }

    /** Opens another CHECKING or SAVINGS account for an existing user. Body: userId, accountType. */
    @Override
    @Transactional
    public Response openAccount(UserRequests userrequest) {
        Long userId = userrequest.getUserId();
        User user = userId == null ? null : userRepo.findById(userId).orElse(null);
        if (user == null) {
            return response(AccountUtil.ACC_NOT_FOUND_CODE, AccountUtil.ACC_NOT_FOUND_MSG, null);
        }

        String type = normalizeType(userrequest.getAccountType());
        if (!isValidType(type)) {
            return response(AccountUtil.INVALID_ACC_TYPE_CODE, AccountUtil.INVALID_ACC_TYPE_MSG, null);
        }
        Account account = saveNewAccount(newAccount(type, user, newAccountNumber()));
        return response(AccountUtil.ACC_OPENED_CODE, AccountUtil.ACC_OPENED_MSG, toAccountInfo(account));
    }

    @Override
    @Transactional
    public Response deposit(UserRequests userrequest) {
        BigDecimal amount = userrequest.getAmount();
        if (!isPositive(amount)) {
            return response(AccountUtil.INVALID_AMOUNT_CODE, AccountUtil.INVALID_AMOUNT_MSG, null);
        }

        Account account = findAccount(userrequest.getUserId(), userrequest.getAccountNumber(), true);
        if (account == null) {
            return response(AccountUtil.ACC_NOT_FOUND_CODE, AccountUtil.ACC_NOT_FOUND_MSG, null);
        }

        account.setBalance(account.getBalance().add(amount));
        // account is managed and row-locked; the new balance and the log entry commit together
        transactionLogRepo.save(new TransactionLog(account, TransactionType.DEPOSIT, amount));
        return response(AccountUtil.DEPOSIT_SUCCESS_CODE, AccountUtil.DEPOSIT_SUCCESS_MSG, toAccountInfo(account));
    }

    @Override
    @Transactional
    public Response withdraw(UserRequests userrequest) {
        BigDecimal amount = userrequest.getAmount();
        if (!isPositive(amount)) {
            return response(AccountUtil.INVALID_AMOUNT_CODE, AccountUtil.INVALID_AMOUNT_MSG, null);
        }

        Account account = findAccount(userrequest.getUserId(), userrequest.getAccountNumber(), true);
        if (account == null) {
            return response(AccountUtil.ACC_NOT_FOUND_CODE, AccountUtil.ACC_NOT_FOUND_MSG, null);
        }

        // Savings can't go below zero; checking can go down to its overdraft limit.
        if (!account.canWithdraw(amount)) {
            return response(AccountUtil.INSUFFICIENT_FUNDS_CODE, AccountUtil.INSUFFICIENT_FUNDS_MSG, toAccountInfo(account));
        }

        account.setBalance(account.getBalance().subtract(amount));
        transactionLogRepo.save(new TransactionLog(account, TransactionType.WITHDRAW, amount));
        return response(AccountUtil.WITHDRAW_SUCCESS_CODE, AccountUtil.WITHDRAW_SUCCESS_MSG, toAccountInfo(account));
    }

    @Override
    @Transactional(readOnly = true)
    public Response transactionsLog(UserRequests userrequest) {
        Account account = findAccount(userrequest.getUserId(), userrequest.getAccountNumber(), false);
        if (account == null) {
            return response(AccountUtil.ACC_NOT_FOUND_CODE, AccountUtil.ACC_NOT_FOUND_MSG, null);
        }

        List<TransactionInfo> transactions = transactionLogRepo.findByAccountNumberOrderByCreatedAtDesc(account.getAccountNumber())
                .stream()
                .map(log -> TransactionInfo.builder()
                        .id(log.getId())
                        .transactionType(log.getTransactionType().name())
                        .amount(log.getAmount())
                        .createdAt(log.getCreatedAt())
                        .build())
                .toList();

        Response resp = response(AccountUtil.HISTORY_SUCCESS_CODE, AccountUtil.HISTORY_SUCCESS_MSG, toAccountInfo(account));
        resp.setTransactions(transactions);
        return resp;
    }

    /**
     * The checking or savings account with this number, if it belongs to this user; otherwise null.
     * forUpdate locks the row (needed before changing the balance).
     * Someone else's account counts as not found, so a caller can't find out which numbers exist.
     */
    private Account findAccount(Long userId, String accountNumber, boolean forUpdate) {
        if (userId == null || isBlank(accountNumber)) {
            return null;
        }
        Account account = forUpdate
                ? checkingAccountRepo.findByAccountNumberForUpdate(accountNumber).orElse(null)
                : checkingAccountRepo.findByAccountNumber(accountNumber).orElse(null);
        if (account == null) {
            account = forUpdate
                    ? savingsAccountRepo.findByAccountNumberForUpdate(accountNumber).orElse(null)
                    : savingsAccountRepo.findByAccountNumber(accountNumber).orElse(null);
        }
        if (account == null || !userId.equals(account.getUser().getId())) {
            return null;
        }
        return account;
    }

    /**
     * Registers the account's (account_number, user_id) in account_registry, then saves the account.
     * The account tables have a foreign key to the registry, so the order matters: the registry row is
     * flushed first because the account insert runs straight away (its id comes from the database).
     */
    private Account saveNewAccount(Account account) {
        accountRegistrationRepo.saveAndFlush(new AccountRegistration(account));
        if (account instanceof CheckingAccount checking) {
            checkingAccountRepo.save(checking);
        } else if (account instanceof SavingsAccount savings) {
            savingsAccountRepo.save(savings);
        } else {
            throw new IllegalArgumentException("Unknown account type: " + account.getClass().getSimpleName());
        }
        return account;
    }

    private static String normalizeType(String accountType) {
        return accountType == null ? "" : accountType.trim().toUpperCase();
    }

    private static boolean isValidType(String accountType) {
        return "CHECKING".equals(accountType) || "SAVINGS".equals(accountType);
    }

    /** A new, unsaved account of this type (CHECKING or SAVINGS). Savings start at a 0 interest rate. */
    private static Account newAccount(String accountType, User user, String accountNumber) {
        return "SAVINGS".equals(accountType)
                ? new SavingsAccount(user, accountNumber, BigDecimal.ZERO)
                : new CheckingAccount(user, accountNumber);
    }

    private String newAccountNumber() {
        for (int i = 0; i < ACCOUNT_NUMBER_ATTEMPTS; i++) {
            String candidate = AccountUtil.generateAccNum();
            // account_registry holds every checking and savings number
            if (!userRepo.existsByAccountNumber(candidate) && !accountRegistrationRepo.existsById(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Could not generate a unique account number");
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static boolean isPositive(BigDecimal amount) {
        return amount != null && amount.signum() > 0;
    }

    /** UP if the database answers a trivial query, DOWN otherwise. Never throws. */
    @Override
    public Response getHealth() {
        try {
            userRepo.ping();
            return response(AccountUtil.HEALTH_UP_CODE, AccountUtil.HEALTH_UP_MSG, null);
        } catch (DataAccessException e) {
            return response(AccountUtil.HEALTH_DOWN_CODE, AccountUtil.HEALTH_DOWN_MSG, null);
        }
    }

    private static AccountInfo toAccountInfo(Account account) {
        User user = account.getUser();
        AccountInfo info = new AccountInfo();
        info.setUserId(user.getId());
        info.setAccountName(user.getFirstName() + " " + user.getLastName());
        info.setAccountNumber(account.getAccountNumber());
        info.setAccountType(account.getAccountType());
        info.setBalance(account.getBalance());
        return info;
    }

    private static Response response(String code, String message, AccountInfo accountInfo) {
        Response resp = new Response();
        resp.setResponseCode(code);
        resp.setResponseMessage(message);
        resp.setAccountInfo(accountInfo);
        return resp;
    }

    @Override
    public String getAccountNumber(Long userId) {
        User user = userRepo.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("No user with id " + userId));
        return user.getAccountNumber();
    }
}
