package com.mudson.service;

import com.mudson.dto.Response;
import com.mudson.dto.UserRequests;

public interface Userservice {
    Response createAccount(UserRequests userrequest);
    Response openAccount(UserRequests userrequest);
    Response deposit(UserRequests userrequest);
    Response withdraw(UserRequests userrequest);
    Response transactionsLog(UserRequests userrequest);
    Response getHealth();
    String getAccountNumber(Long userId);


}
