package com.mudson.controller;

import com.mudson.config.JwtAuthFilter;
import com.mudson.config.JwtService;
import com.mudson.dto.EmailDetails;
import com.mudson.dto.Response;
import com.mudson.dto.UserRequests;
import com.mudson.repository.EmailServices;
import com.mudson.service.Userservice;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class UserController {

    private final Userservice userservice;
    private final EmailServices emailServices;
    private final JwtService jwtService;

    public UserController(Userservice userservice, EmailServices emailServices, JwtService jwtService) {
        this.userservice = userservice;
        this.emailServices = emailServices;
        this.jwtService = jwtService;
    }

    /** Public (sign-up). Optional "username" + "password" also create login credentials. */
    @PostMapping("/accounts")
    public Response createAccount(@RequestBody UserRequests userRequests) {
        return userservice.createAccount(userRequests);
    }

    @PostMapping("/accounts/deposit")
    public Response deposit(@RequestBody UserRequests userRequests) {
        return userservice.deposit(userRequests);
    }

    @PostMapping("/accounts/withdraw")
    public Response withdraw(@RequestBody UserRequests userRequests,
                             @RequestAttribute(JwtAuthFilter.USERNAME_ATTRIBUTE) String username) {
        // The caller is whoever the JWT says, never what the body claims
        userRequests.setUsername(username);
        return userservice.withdraw(userRequests);
    }

    /** Public. Returns a JWT in "token" on success. */
    @PostMapping("/auth/login")
    public Response login(@RequestBody UserRequests userRequests) {
        return userservice.login(userRequests);
    }

    @PostMapping("/auth/logout")
    public Response logout(@RequestBody(required = false) UserRequests userRequests,
                           @RequestAttribute(JwtAuthFilter.TOKEN_ATTRIBUTE) String token) {
        jwtService.revoke(token);
        return userservice.logout(userRequests != null ? userRequests : new UserRequests());
    }

    /** Owner only. Body: {"accountNumber": "..."}; returns that account's transactions, newest first. */
    @RequestMapping(value = "/accounts/transactions", method = RequestMethod.POST)
    public Response transactionsLog(@RequestBody UserRequests userRequests,
                                    @RequestAttribute(JwtAuthFilter.USERNAME_ATTRIBUTE) String username) {
        // The caller is whoever the JWT says, never what the body claims
        userRequests.setUsername(username);
        return userservice.transactionsLog(userRequests);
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
