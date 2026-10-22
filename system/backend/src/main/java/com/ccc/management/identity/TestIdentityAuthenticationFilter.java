package com.ccc.management.identity;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public final class TestIdentityAuthenticationFilter extends OncePerRequestFilter {

    public static final String TEST_EMPLOYEE_HEADER = "X-Test-Employee-No";

    private final IdentityProviderPort identityProvider;

    public TestIdentityAuthenticationFilter(IdentityProviderPort identityProvider) {
        this.identityProvider = identityProvider;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String employeeNo = request.getHeader(TEST_EMPLOYEE_HEADER);
        if (employeeNo != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            identityProvider.resolveTestIdentity(employeeNo).ifPresent(identity -> {
                var principal = new AuthenticatedEmployee(
                        identity.employeeNo(),
                        identity.displayName(),
                        identity.departmentId());
                var authentication =
                        UsernamePasswordAuthenticationToken.authenticated(principal, null, java.util.List.of());
                SecurityContextHolder.getContext().setAuthentication(authentication);
            });
        }
        filterChain.doFilter(request, response);
    }
}
