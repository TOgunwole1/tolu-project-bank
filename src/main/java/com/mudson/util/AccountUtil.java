package com.mudson.util;

import java.time.Year;

public class AccountUtil {

    public static final String EXISTS_CODE = "001";

    public static final String EXISTS_MESSAGE = "Account already exists";

    public static final String ACC_CREATED_CODE = "002";
    public static final String ACC_CREATED_MSG = "created";

    public static final String ACC_NOT_FOUND_CODE = "003";
    public static final String ACC_NOT_FOUND_MSG = "Account not found";

    public static final String INVALID_AMOUNT_CODE = "004";
    public static final String INVALID_AMOUNT_MSG = "Amount must be greater than zero";

    public static final String INSUFFICIENT_FUNDS_CODE = "005";
    public static final String INSUFFICIENT_FUNDS_MSG = "Insufficient funds";

    public static final String DEPOSIT_SUCCESS_CODE = "006";
    public static final String DEPOSIT_SUCCESS_MSG = "Deposit successful";

    public static final String WITHDRAW_SUCCESS_CODE = "007";
    public static final String WITHDRAW_SUCCESS_MSG = "Withdrawal successful";

    // 008-010 (login/logout) and 012 (not account owner) are retired; don't reuse them.

    public static final String MISSING_FIELDS_CODE = "011";
    public static final String MISSING_FIELDS_MSG = "Missing required fields";

    public static final String HISTORY_SUCCESS_CODE = "013";
    public static final String HISTORY_SUCCESS_MSG = "Transaction history retrieved";

    public static final String HEALTH_UP_CODE = "014";
    public static final String HEALTH_UP_MSG = "UP";

    public static final String HEALTH_DOWN_CODE = "015";
    public static final String HEALTH_DOWN_MSG = "DOWN: database unreachable";

    public static final String ACC_OPENED_CODE = "016";
    public static final String ACC_OPENED_MSG = "Account opened";

    public static final String INVALID_ACC_TYPE_CODE = "017";
    public static final String INVALID_ACC_TYPE_MSG = "accountType must be CHECKING or SAVINGS";

    public static String generateAccNum(){
        Year currentYear = Year.now();

        int min = 100000;
        int max = 999999;

        //generate random number between max and min

        int randomnum = (int) Math.floor(Math.random() * (max - min + 1) + min);

        String year = String.valueOf(currentYear);
        String random = String.valueOf(randomnum);

        StringBuilder accountNumber = new StringBuilder();

        return accountNumber.append(year).append(random).toString();


    }
}
