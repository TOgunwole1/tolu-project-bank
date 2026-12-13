package com.mudson.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Account that earns interest. Cannot go below zero.
 */
@Entity
@Table(name = "savings_accounts")
public class SavingsAccount extends Account {

    /** Yearly rate as a fraction: 0.0450 means 4.5%. */
    @Column(nullable = false, precision = 5, scale = 4)
    private BigDecimal interestRate = BigDecimal.ZERO;

    public SavingsAccount() {}

    public SavingsAccount(User user, String accountNumber, BigDecimal interestRate) {
        super(user, accountNumber);
        this.interestRate = interestRate;
    }

    @Override
    public String getAccountType() { return "SAVINGS"; }

    /** True if the balance covers the amount (no overdraft on savings). */
    @Override
    public boolean canWithdraw(BigDecimal amount) {
        return getBalance().compareTo(amount) >= 0;
    }

    /** One month of interest on the current balance, rounded to cents. Does not change the balance. */
    public BigDecimal monthlyInterest() {
        return getBalance()
                .multiply(interestRate)
                .divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_EVEN);
    }

    public BigDecimal getInterestRate() { return interestRate; }
    public void setInterestRate(BigDecimal interestRate) { this.interestRate = interestRate; }
}
