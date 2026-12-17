package com.smarthiring.security;

import java.util.regex.Pattern;

public final class SecurityRouteMatcher {
    private static final String API_PREFIX = "/api/v1";
    private static final Pattern APPLY_JSON_ROUTE =
            Pattern.compile("^/api/v1/jobs/[^/]+/applications/?$");
    private static final Pattern APPLY_UPLOAD_ROUTE =
            Pattern.compile("^/api/v1/jobs/[^/]+/applications/upload/?$");
    private static final Pattern APPLY_BATCH_ROUTE =
            Pattern.compile("^/api/v1/jobs/[^/]+/applications/batch/?$");
    /** Candidate tracking link: the unguessable status token is itself the credential. */
    private static final Pattern CANDIDATE_STATUS_ROUTE =
            Pattern.compile("^/api/v1/bonus/(candidate-status|track)/[A-Za-z0-9_-]{16,128}/?$");

    private SecurityRouteMatcher() {
    }

    public static boolean isPublicCandidateSubmission(String method, String path) {
        if (!"POST".equalsIgnoreCase(method) || path == null) {
            return false;
        }
        return APPLY_JSON_ROUTE.matcher(path).matches()
                || APPLY_UPLOAD_ROUTE.matcher(path).matches()
                || APPLY_BATCH_ROUTE.matcher(path).matches();
    }

    public static boolean requiresApiKey(String method, String path) {
        if (path == null || "OPTIONS".equalsIgnoreCase(method)) {
            return false;
        }
        if (!path.equals(API_PREFIX) && !path.startsWith(API_PREFIX + "/")) {
            return false;
        }
        return !isPublicCandidateSubmission(method, path) && !isCandidateStatusLookup(method, path);
    }

    public static boolean isCandidateStatusLookup(String method, String path) {
        return "GET".equalsIgnoreCase(method) && path != null && CANDIDATE_STATUS_ROUTE.matcher(path).matches();
    }

    public static boolean isRateLimited(String method, String path) {
        if (!"POST".equalsIgnoreCase(method) || path == null) {
            return false;
        }
        return APPLY_JSON_ROUTE.matcher(path).matches()
                || APPLY_UPLOAD_ROUTE.matcher(path).matches();
    }
}
