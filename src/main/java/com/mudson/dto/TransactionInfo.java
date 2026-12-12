package com.mudson.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class TransactionInfo {

    private Long id;
    private String transactionType;   // DEPOSIT or WITHDRAW
    private BigDecimal amount;
    private LocalDateTime createdAt;
}
