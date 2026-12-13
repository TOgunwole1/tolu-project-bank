package com.mudson.controller;

import com.mudson.dto.EmailDetails;
import com.mudson.dto.Response;
import com.mudson.dto.UserRequests;
import com.mudson.repository.EmailServices;
import com.mudson.service.Userservice;
import com.mudson.util.AccountUtil;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class UserController {

    private final Userservice userservice;
    private final EmailServices emailServices;
    public UserController(Userservice userservice, EmailServices emailServices) {
        this.userservice = userservice;
        this.emailServices = emailServices;
    }

    /** Sign-up. The response's accountInfo.userId is what the other account endpoints take. */
    @PostMapping("/accounts")
    public Response createAccount(@RequestBody UserRequests userRequests) {
        return userservice.createAccount(userRequests);
    }

    /** 200 with "UP" if the app can reach the database, 503 with "DOWN" if not. */
    @GetMapping("/health")
    public ResponseEntity<Response> getHealth() {
        Response health = userservice.getHealth();
        HttpStatus status = AccountUtil.HEALTH_UP_CODE.equals(health.getResponseCode())
                ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(status).body(health);
    }

    /** Body: {"userId": 1, "accountType": "SAVINGS"}; opens another CHECKING or SAVINGS account. */
    @PostMapping("/accounts/open")
    public Response openAccount(@RequestBody UserRequests userRequests) {
        return userservice.openAccount(userRequests);
    }

    /** Body: {"userId": 1, "accountNumber": "2026123456", "amount": 100.00} */
    @PostMapping("/accounts/deposit")
    public Response deposit(@RequestBody UserRequests userRequests) {
        return userservice.deposit(userRequests);
    }

    /** Body: {"userId": 1, "accountNumber": "2026123456", "amount": 25.00} */
    @PostMapping("/accounts/withdraw")
    public Response withdraw(@RequestBody UserRequests userRequests) {
        return userservice.withdraw(userRequests);
    }

    /** Body: {"userId": 1, "accountNumber": "2026123456"}; returns that account's transactions, newest first. */
    @PostMapping("/accounts/transactions")
    public Response transactionsLog(@RequestBody UserRequests userRequests) {
        return userservice.transactionsLog(userRequests);
    }

    /** GET /api/accounts/1/account-number → {"userId": 1, "accountNumber": "2026123456"}; 404 if no such user. */
    @GetMapping("/accounts/{userId}/account-number")
    public ResponseEntity<Map<String, Object>> getAccountNumber(@PathVariable Long userId) {
        try {
            String accountNumber = userservice.getAccountNumber(userId);
            return ResponseEntity.ok(Map.of("userId", userId, "accountNumber", accountNumber));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/send-email")
    public Response sendEmail(@RequestBody EmailDetails emailDetails) {
        emailServices.sendEmailAlerts(emailDetails);
        Response resp = new Response();
        resp.setResponseCode("200");
        resp.setResponseMessage("Email sent (or attempted)");
        resp.setAccountInfo(null);
        return resp;
    }
}
