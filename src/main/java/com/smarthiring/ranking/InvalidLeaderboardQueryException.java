package com.smarthiring.ranking;

/**
 * Raised when leaderboard query parameters violate API contract bounds or formats.
 */
public class InvalidLeaderboardQueryException extends RuntimeException {

    public InvalidLeaderboardQueryException(String message) {
        super(message);
    }

    public String getErrorCode() {
        return "VALIDATION_ERROR";
    }
}
