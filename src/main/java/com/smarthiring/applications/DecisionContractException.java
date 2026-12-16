package com.smarthiring.applications;

public class DecisionContractException extends RuntimeException {

    private final int httpStatus;
    private final String code;

    public DecisionContractException(int httpStatus, String code, String message) {
        super(message);
        this.httpStatus = httpStatus;
        this.code = code;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String code() {
        return code;
    }

    public ApiErrorResponse toErrorResponse() {
        return new ApiErrorResponse(ApiErrorResponse.ERROR_STATUS, code, getMessage());
    }
}
