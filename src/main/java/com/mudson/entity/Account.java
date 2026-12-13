package com.mudson.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Fields every kind of account shares.
 * @MappedSuperclass means there is no "accounts" table: each subclass gets its own table
 * that includes these columns.
 */
@MappedSuperclass
public abstract class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;  // assigned by the database on save

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;  // the owner; a user can have many accounts

    @Column(nullable = false, unique = true, length = 20)
    private String accountNumber;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance = BigDecimal.ZERO;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private LocalDateTime updatedAt;

    protected Account() {}  // JPA needs a no-arg constructor

    protected Account(User user, String accountNumber) {
        this.user = user;
        this.accountNumber = accountNumber;
    }

    /** "CHECKING" or "SAVINGS". Each subclass answers for itself; not stored in the database. */
    public abstract String getAccountType();

    /** True if this amount can be taken out. Checking allows an overdraft; savings doesn't. */
    public abstract boolean canWithdraw(BigDecimal amount);

    public Long getId() { return id; }

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public String getAccountNumber() { return accountNumber; }
    public void setAccountNumber(String accountNumber) { this.accountNumber = accountNumber; }

    public BigDecimal getBalance() { return balance; }
    public void setBalance(BigDecimal balance) { this.balance = balance; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
