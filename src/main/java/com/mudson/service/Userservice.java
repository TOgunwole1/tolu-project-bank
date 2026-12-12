package com.mudson.service;

import com.mudson.dto.Response;
import com.mudson.dto.UserRequests;

public interface Userservice {
    Response createAccount(UserRequests userrequest);
    Response login(UserRequests userrequest);
    Response logout(UserRequests userrequest);
    Response deposit(UserRequests userrequest);
    Response withdraw(UserRequests userrequest);
    Response transactionsLog(UserRequests userrequest);


}
