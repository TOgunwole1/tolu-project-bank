package com.mudson.service;

import com.mudson.config.JwtService;
import com.mudson.dto.AccountInfo;
import com.mudson.dto.EmailDetails;
import com.mudson.dto.TransactionInfo;
import com.mudson.dto.Response;
import com.mudson.dto.UserRequests;
import com.mudson.entity.Login;
import com.mudson.entity.TransactionLog;
import com.mudson.entity.TransactionLog.TransactionType;
import com.mudson.entity.User;
import com.mudson.repository.EmailServices;
import com.mudson.repository.TransactionLogRepo;
import com.mudson.repository.UserRepo;
import com.mudson.util.AccountUtil;
import org.springframework.beans.factory.annotation.Autowired;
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

    private final LoginService loginService;

    private final JwtService jwtService;

    private final TransactionLogRepo transactionLogRepo;

    // Use constructor injection for clarity and testability
    public UserServiceImp(@Autowired UserRepo userRepo,
                          @Autowired(required = false) EmailServices emailServices,
                          @Autowired LoginService loginService,
                          @Autowired JwtService jwtService,
                          @Autowired TransactionLogRepo transactionLogRepo) {
        this.userRepo = userRepo;
        this.emailServices = emailServices;
        this.loginService = loginService;
        this.jwtService = jwtService;
        this.transactionLogRepo = transactionLogRepo;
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

        // Login credentials are optional, but must come as a pair
        boolean hasUsername = !isBlank(userrequest.getUsername());
        boolean hasPassword = !isBlank(userrequest.getPassword());
        if (hasUsername != hasPassword) {
            return response(AccountUtil.MISSING_FIELDS_CODE, AccountUtil.MISSING_FIELDS_MSG, null);
        }

        /*
         * Check if a user with the same email, address, or phone (or the same username) already exists.
         */
        if (userRepo.existsByEmail(userrequest.getEmail()) ||
                userRepo.existsByAddress(userrequest.getAddress()) ||
                userRepo.existsByPhone(userrequest.getPhone()) ||
                (hasUsername && loginService.existsByUsername(userrequest.getUsername()))) {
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

        User savedUser = userRepo.save(newUser);  // Save the new user to the database

        if (hasUsername) {
            Login login = new Login();
            login.setUsername(userrequest.getUsername());
            login.setPassword(userrequest.getPassword()); // hashed by LoginService.save
            login.setUser(savedUser);
            loginService.save(login);
        }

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
        body.append("Creation Time: ").append(savedUser.getCreatedAt());
        emailDetails.setBody(body.toString());
        // Guard against missing email service to avoid NullPointerException
        if (emailServices != null) {
            emailServices.sendEmailAlerts(emailDetails);
        } else {
            System.out.println("Email service not available - skipped sending email to " + savedUser.getEmail());
        }

        return response(AccountUtil.ACC_CREATED_CODE, AccountUtil.ACC_CREATED_MSG, toAccountInfo(savedUser));
    }

    @Override
    @Transactional(readOnly = true)
    public Response login(UserRequests userrequest) {
        String username = userrequest.getUsername();
        String password = userrequest.getPassword();
        if (username == null || password == null || !loginService.authenticate(username, password)) {
            // Same response for unknown user and wrong password, so usernames can't be probed
            return response(AccountUtil.LOGIN_FAILED_CODE, AccountUtil.LOGIN_FAILED_MSG, null);
        }

        User user = loginService.findByUsername(username).map(Login::getUser).orElse(null);
        Response resp = response(AccountUtil.LOGIN_SUCCESS_CODE, AccountUtil.LOGIN_SUCCESS_MSG,
                user != null ? toAccountInfo(user) : null);
        resp.setToken(jwtService.issue(username));
        resp.setExpiresIn(jwtService.getExpirySeconds());
        return resp;
    }

    @Override
    public Response logout(UserRequests userrequest) {
        // The caller's token is revoked by UserController (it holds the token); nothing else to clean up.
        return response(AccountUtil.LOGOUT_SUCCESS_CODE, AccountUtil.LOGOUT_SUCCESS_MSG, null);
    }

    @Override
    @Transactional
    public Response deposit(UserRequests userrequest) {
        BigDecimal amount = userrequest.getAmount();
        if (!isPositive(amount)) {
            return response(AccountUtil.INVALID_AMOUNT_CODE, AccountUtil.INVALID_AMOUNT_MSG, null);
        }

        User user = userRepo.findByAccountNumberForUpdate(userrequest.getAccountNumber()).orElse(null);
        if (user == null) {
            return response(AccountUtil.ACC_NOT_FOUND_CODE, AccountUtil.ACC_NOT_FOUND_MSG, null);
        }

        user.setBalance(currentBalance(user).add(amount));
        // user is managed and row-locked; the new balance and the log entry commit together
        transactionLogRepo.save(new TransactionLog(user, TransactionType.DEPOSIT, amount));
        return response(AccountUtil.DEPOSIT_SUCCESS_CODE, AccountUtil.DEPOSIT_SUCCESS_MSG, toAccountInfo(user));
    }

    /**
     * userrequest.getUsername() must be the authenticated caller (UserController sets it from the JWT,
     * overriding anything the client sent); only the owner of an account may withdraw from it.
     */
    @Override
    @Transactional
    public Response withdraw(UserRequests userrequest) {
        BigDecimal amount = userrequest.getAmount();
        if (!isPositive(amount)) {
            return response(AccountUtil.INVALID_AMOUNT_CODE, AccountUtil.INVALID_AMOUNT_MSG, null);
        }

        User user = userRepo.findByAccountNumberForUpdate(userrequest.getAccountNumber()).orElse(null);
        if (user == null) {
            return response(AccountUtil.ACC_NOT_FOUND_CODE, AccountUtil.ACC_NOT_FOUND_MSG, null);
        }

        if (!isOwner(userrequest.getUsername(), user)) {
            return response(AccountUtil.NOT_ACCOUNT_OWNER_CODE, AccountUtil.NOT_ACCOUNT_OWNER_MSG, null);
        }

        BigDecimal balance = currentBalance(user);
        if (balance.compareTo(amount) < 0) {
            return response(AccountUtil.INSUFFICIENT_FUNDS_CODE, AccountUtil.INSUFFICIENT_FUNDS_MSG, toAccountInfo(user));
        }

        user.setBalance(balance.subtract(amount));
        transactionLogRepo.save(new TransactionLog(user, TransactionType.WITHDRAW, amount));
        return response(AccountUtil.WITHDRAW_SUCCESS_CODE, AccountUtil.WITHDRAW_SUCCESS_MSG, toAccountInfo(user));
    }

    /**
     * userrequest.getUsername() must be the authenticated caller (UserController sets it from the JWT);
     * only the owner of an account may see its transactions.
     */
    @Override
    @Transactional(readOnly = true)
    public Response transactionsLog(UserRequests userrequest) {
        User user = userRepo.findByAccountNumber(userrequest.getAccountNumber()).orElse(null);
        if (user == null) {
            return response(AccountUtil.ACC_NOT_FOUND_CODE, AccountUtil.ACC_NOT_FOUND_MSG, null);
        }

        if (!isOwner(userrequest.getUsername(), user)) {
            return response(AccountUtil.NOT_ACCOUNT_OWNER_CODE, AccountUtil.NOT_ACCOUNT_OWNER_HISTORY_MSG, null);
        }

        List<TransactionInfo> transactions = transactionLogRepo.findByUserIdOrderByCreatedAtDesc(user.getId())
                .stream()
                .map(log -> TransactionInfo.builder()
                        .id(log.getId())
                        .transactionType(log.getTransactionType().name())
                        .amount(log.getAmount())
                        .createdAt(log.getCreatedAt())
                        .build())
                .toList();

        Response resp = response(AccountUtil.HISTORY_SUCCESS_CODE, AccountUtil.HISTORY_SUCCESS_MSG, toAccountInfo(user));
        resp.setTransactions(transactions);
        return resp;
    }

    private boolean isOwner(String username, User account) {
        if (username == null) {
            return false;
        }
        return loginService.findByUsername(username)
                .map(Login::getUser)
                .map(owner -> owner.getId() != null && owner.getId().equals(account.getId()))
                .orElse(false);
    }

    private String newAccountNumber() {
        for (int i = 0; i < ACCOUNT_NUMBER_ATTEMPTS; i++) {
            String candidate = AccountUtil.generateAccNum();
            if (!userRepo.existsByAccountNumber(candidate)) {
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

    private static BigDecimal currentBalance(User user) {
        return user.getBalance() != null ? user.getBalance() : BigDecimal.ZERO;
    }

    private static AccountInfo toAccountInfo(User user) {
        AccountInfo info = new AccountInfo();
        info.setAccountName(user.getFirstName() + " " + user.getLastName());
        info.setAccountNumber(user.getAccountNumber());
        info.setBalance(user.getBalance());
        return info;
    }

    private static Response response(String code, String message, AccountInfo accountInfo) {
        Response resp = new Response();
        resp.setResponseCode(code);
        resp.setResponseMessage(message);
        resp.setAccountInfo(accountInfo);
        return resp;
    }
}
