package com.ccc.management.identity;

public record AccountStatusUpdate(Outcome outcome, AccountStatus account) {

    public enum Outcome {
        UPDATED,
        UNCHANGED,
        NOT_FOUND
    }

    public static AccountStatusUpdate updated(AccountStatus account) {
        return new AccountStatusUpdate(Outcome.UPDATED, account);
    }

    public static AccountStatusUpdate unchanged(AccountStatus account) {
        return new AccountStatusUpdate(Outcome.UNCHANGED, account);
    }

    public static AccountStatusUpdate notFound() {
        return new AccountStatusUpdate(Outcome.NOT_FOUND, null);
    }
}
