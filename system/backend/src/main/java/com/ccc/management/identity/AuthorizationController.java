package com.ccc.management.identity;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.context.annotation.Profile;

@RestController
@Profile("!prod")
@RequestMapping("/api/v1/authorization")
public class AuthorizationController {

    private final AuthorizationService authorizationService;

    public AuthorizationController(AuthorizationService authorizationService) {
        this.authorizationService = authorizationService;
    }

    @GetMapping("/decisions")
    AuthorizationDecision decide(
            @RequestParam PermissionAction action,
            @RequestParam DataScopeType scopeType,
            @RequestParam(required = false) String scopeValue) {
        DataScope scope;
        try {
            scope = new DataScope(scopeType, scopeValue);
        } catch (IllegalArgumentException exception) {
            throw new InvalidAuthorizationRequestException(exception.getMessage());
        }
        authorizationService.require(action, scope);
        return AuthorizationDecision.grant();
    }
}
