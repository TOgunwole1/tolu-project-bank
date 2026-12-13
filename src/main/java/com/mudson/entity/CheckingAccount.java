package com.mudson.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * Everyday account. Can go below zero, down to -overdraftLimit.
 */
@Entity
@Table(name = "checking_accounts")
public class CheckingAccount extends Account {

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal overdraftLimit = BigDecimal.ZERO;

    public CheckingAccount() {}

    public CheckingAccount(User user, String accountNumber) {
        super(user, accountNumber);
    }

    public CheckingAccount(User user, String accountNumber, BigDecimal overdraftLimit) {
        super(user, accountNumber);
        this.overdraftLimit = overdraftLimit;
    }

    @Override
    public String getAccountType() { return "CHECKING"; }

    /** True if withdrawing this amount would stay within the overdraft limit. */
    @Override
    public boolean canWithdraw(BigDecimal amount) {
        return getBalance().subtract(amount).compareTo(overdraftLimit.negate()) >= 0;
    }

    public BigDecimal getOverdraftLimit() { return overdraftLimit; }
    public void setOverdraftLimit(BigDecimal overdraftLimit) { this.overdraftLimit = overdraftLimit; }
}
