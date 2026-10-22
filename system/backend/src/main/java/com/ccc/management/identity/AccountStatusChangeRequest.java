package com.ccc.management.identity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AccountStatusChangeRequest(
        @NotNull Boolean enabled,
        @NotBlank @Size(max = 500) String reason,
        @NotBlank @Size(max = 255) String changeReference) {
}
