package com.ccc.management.identity;

public class AuthorizationDeniedException extends RuntimeException {

    public AuthorizationDeniedException() {
        super("The authenticated account is not authorized for this action");
    }
}
