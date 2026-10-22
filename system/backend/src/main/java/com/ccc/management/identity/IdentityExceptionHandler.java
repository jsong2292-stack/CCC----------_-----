package com.ccc.management.identity;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class IdentityExceptionHandler {

    @ExceptionHandler(AuthorizationDeniedException.class)
    void handleAuthorizationDenied(HttpServletResponse response) throws IOException {
        writeError(response, HttpServletResponse.SC_FORBIDDEN,
                "AUTHORIZATION_DENIED", "Access is denied");
    }

    @ExceptionHandler(BusinessEditorCandidateUnavailableException.class)
    void handleCandidateUnavailable(HttpServletResponse response) throws IOException {
        writeError(response, HttpServletResponse.SC_NOT_FOUND,
                "BUSINESS_EDITOR_CANDIDATE_NOT_FOUND", "Candidate account is unavailable");
    }

    @ExceptionHandler(BusinessEditorAppointmentNotFoundException.class)
    void handleAppointmentNotFound(HttpServletResponse response) throws IOException {
        writeError(response, HttpServletResponse.SC_NOT_FOUND,
                "BUSINESS_EDITOR_APPOINTMENT_NOT_FOUND",
                "Business editor authorization is unavailable");
    }

    @ExceptionHandler(BusinessEditorAppointmentStateException.class)
    void handleAppointmentState(HttpServletResponse response) throws IOException {
        writeError(response, HttpServletResponse.SC_CONFLICT,
                "BUSINESS_EDITOR_APPOINTMENT_NOT_ACTIVE",
                "Business editor authorization is not active");
    }

    @ExceptionHandler(InvalidAuthorizationRequestException.class)
    void handleInvalidAuthorizationRequest(HttpServletResponse response) throws IOException {
        writeError(response, HttpServletResponse.SC_BAD_REQUEST,
                "INVALID_AUTHORIZATION_REQUEST", "Authorization request is invalid");
    }

    @ExceptionHandler(AccountNotFoundException.class)
    void handleAccountNotFound(HttpServletResponse response) throws IOException {
        writeError(response, HttpServletResponse.SC_NOT_FOUND,
                "ACCOUNT_NOT_FOUND", "Account does not exist");
    }

    @ExceptionHandler(AccountSelfDisableException.class)
    void handleAccountSelfDisable(HttpServletResponse response) throws IOException {
        writeError(response, HttpServletResponse.SC_CONFLICT,
                "ACCOUNT_SELF_DISABLE_FORBIDDEN",
                "An administrator cannot disable their own account");
    }

    @ExceptionHandler(AccountStatusConflictException.class)
    void handleAccountStatusConflict(HttpServletResponse response) throws IOException {
        writeError(response, HttpServletResponse.SC_CONFLICT,
                "ACCOUNT_STATUS_UNCHANGED", "Account already has the requested status");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    void handleInvalidRequestFields(HttpServletResponse response) throws IOException {
        writeError(response, HttpServletResponse.SC_BAD_REQUEST,
                "INVALID_AUTHORIZATION_REQUEST", "Authorization request is invalid");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    void handleUnreadableRequest(HttpServletResponse response) throws IOException {
        writeError(response, HttpServletResponse.SC_BAD_REQUEST,
                "INVALID_AUTHORIZATION_REQUEST", "Authorization request is invalid");
    }

    private static void writeError(
            HttpServletResponse response,
            int status,
            String code,
            String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(
                "{\"code\":\"%s\",\"message\":\"%s\"}".formatted(code, message));
    }
}
