package com.payflow.account;

public enum AccountType {
    CUSTOMER,
    /** Conta interna, contrapartida dos depósitos. Nunca aparece na api. */
    SYSTEM
}
