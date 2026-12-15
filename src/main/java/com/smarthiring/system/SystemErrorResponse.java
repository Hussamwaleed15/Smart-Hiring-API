package com.smarthiring.system;

public record SystemErrorResponse(String status, String code, String message) {
    public static SystemErrorResponse unavailable(String message) {
        return new SystemErrorResponse("error", "UNAVAILABLE", message);
    }
}
