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
public class AccountInfo {
    private Long userId;

    private String accountName;
    private BigDecimal balance;
    private String accountNumber;
    private String accountType;   // CHECKING or SAVINGS
}
