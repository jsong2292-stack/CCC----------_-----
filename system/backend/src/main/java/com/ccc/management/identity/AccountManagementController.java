package com.ccc.management.identity;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("!prod")
@RequestMapping("/api/v1/admin/accounts")
public class AccountManagementController {

    private final AccountManagementService accountManagementService;

    public AccountManagementController(
            AccountManagementService accountManagementService) {
        this.accountManagementService = accountManagementService;
    }

    @GetMapping("/{employeeNo}")
    AccountStatus findStatus(@PathVariable String employeeNo) {
        return accountManagementService.findStatus(employeeNo);
    }

    @PatchMapping("/{employeeNo}/status")
    AccountStatus changeStatus(
            @PathVariable String employeeNo,
            @Valid @RequestBody AccountStatusChangeRequest request) {
        return accountManagementService.changeStatus(employeeNo, request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    void handleInvalidRequestFields(HttpServletResponse response) throws IOException {
        writeInvalidRequest(response);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    void handleUnreadableRequest(HttpServletResponse response) throws IOException {
        writeInvalidRequest(response);
    }

    private static void writeInvalidRequest(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("""
                {"code":"INVALID_ACCOUNT_STATUS_REQUEST","message":"Account status request is invalid"}
                """.trim());
    }
}
