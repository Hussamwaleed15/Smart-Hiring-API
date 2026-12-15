package com.smarthiring.security;

public record SecurityErrorResponse(String status, String code, String message) {
    public static SecurityErrorResponse of(String code, String message) {
        return new SecurityErrorResponse("error", code, message);
    }
}
