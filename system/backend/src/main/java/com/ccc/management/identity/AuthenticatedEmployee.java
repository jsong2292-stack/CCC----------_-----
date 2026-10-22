package com.ccc.management.identity;

public record AuthenticatedEmployee(
        String employeeNo,
        String displayName,
        String departmentId) {
}
