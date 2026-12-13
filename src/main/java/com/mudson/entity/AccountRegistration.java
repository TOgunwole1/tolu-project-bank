package com.mudson.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * One row per checking or savings account number, naming its owner (table account_registry, migration V6).
 * The database uses it to tie account_number to user_id and account_type: checking_accounts, savings_accounts
 * and transaction_logs all have a foreign key on (account_number, user_id, account_type) pointing here.
 * Register an account before saving it.
 */
@Entity
@Table(name = "account_registry")
public class AccountRegistration {

    @Id
    @Column(name = "account_number", length = 20)
    private String accountNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "account_type", nullable = false, length = 10)
    private String accountType;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected AccountRegistration() {}  // JPA needs a no-arg constructor

    public AccountRegistration(Account account) {
        this.accountNumber = account.getAccountNumber();
        this.user = account.getUser();
        this.accountType = account.getAccountType();
    }

    public String getAccountNumber() { return accountNumber; }
    public User getUser() { return user; }
    public String getAccountType() { return accountType; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
