package com.mudson.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class UserRequests {

    private String firstName;

    private String lastName;

    private String otherName;

    private String email;

    private String gender;

    private String phone;

    private String alternatePhone;

    private String address;

    private BigDecimal balance;

    // Which user's account deposit / withdraw / transaction history act on
    private Long userId;

    // Which of that user's checking or savings accounts (deposit / withdraw / transaction history)
    private String accountNumber;

    // CHECKING or SAVINGS: opening an account, or the first account at sign-up (optional there, default CHECKING)
    private String accountType;

    // Deposit / withdraw amount (must be > 0)
    private BigDecimal amount;

}
