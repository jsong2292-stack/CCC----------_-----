package com.ccc.management.identity;

import jakarta.validation.constraints.NotNull;

public record DataScope(
        @NotNull DataScopeType type,
        String value) {

    public DataScope {
        if (type == DataScopeType.ALL && value != null && !value.isBlank()) {
            throw new IllegalArgumentException("Global scope must not have a value");
        }
        if (type != DataScopeType.ALL && (value == null || value.isBlank())) {
            throw new IllegalArgumentException("Scoped access requires a value");
        }
        value = value == null ? null : value.trim();
    }
}
