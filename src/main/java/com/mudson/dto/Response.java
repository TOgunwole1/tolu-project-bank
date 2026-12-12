package com.mudson.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class Response {

    private String responseCode;
    private String responseMessage;
    private AccountInfo accountInfo;

    // Only set by login; omitted from JSON otherwise
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String token;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long expiresIn;

    // Only set by transaction history; omitted from JSON otherwise
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private List<TransactionInfo> transactions;

}
