package com.ccc.management.identity;

public record AuthorizationDecision(boolean allowed) {

    public static AuthorizationDecision grant() {
        return new AuthorizationDecision(true);
    }

    public static AuthorizationDecision deny() {
        return new AuthorizationDecision(false);
    }
}
