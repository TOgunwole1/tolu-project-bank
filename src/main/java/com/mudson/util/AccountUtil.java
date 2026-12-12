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

    public static final String LOGIN_SUCCESS_CODE = "008";
    public static final String LOGIN_SUCCESS_MSG = "Login successful";

    public static final String LOGIN_FAILED_CODE = "009";
    public static final String LOGIN_FAILED_MSG = "Invalid username or password";

    public static final String LOGOUT_SUCCESS_CODE = "010";
    public static final String LOGOUT_SUCCESS_MSG = "Logged out";

    public static final String MISSING_FIELDS_CODE = "011";
    public static final String MISSING_FIELDS_MSG = "Missing required fields";

    public static final String NOT_ACCOUNT_OWNER_CODE = "012";
    public static final String NOT_ACCOUNT_OWNER_MSG = "You can only withdraw from your own account";
    public static final String NOT_ACCOUNT_OWNER_HISTORY_MSG = "You can only view your own account's transactions";

    public static final String HISTORY_SUCCESS_CODE = "013";
    public static final String HISTORY_SUCCESS_MSG = "Transaction history retrieved";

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
