package com.legacyvault.exception;

public class PlanUpgradeRequiredException extends RuntimeException {

    private final String code;

    public PlanUpgradeRequiredException(String message) {
        this("PLAN_UPGRADE_REQUIRED", message);
    }

    public PlanUpgradeRequiredException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
