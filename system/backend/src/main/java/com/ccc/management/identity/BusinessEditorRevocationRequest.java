package com.ccc.management.identity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record BusinessEditorRevocationRequest(
        @NotBlank @Size(max = 1000) String reason,
        @NotBlank @Size(max = 255) String revocationReference) {
}
