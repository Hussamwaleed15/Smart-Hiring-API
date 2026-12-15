package com.smarthiring.security;

import jakarta.servlet.http.HttpServletRequest;

public final class ClientIpResolver {
    public String resolve(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String first = forwarded.split(",")[0].trim();
            if (!first.isBlank()) {
                return sanitize(first);
            }
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return sanitize(realIp.trim());
        }
        String remoteAddr = request.getRemoteAddr();
        if (remoteAddr != null && !remoteAddr.isBlank()) {
            return sanitize(remoteAddr.trim());
        }
        return "unknown";
    }

    private static String sanitize(String ip) {
        StringBuilder out = new StringBuilder(ip.length());
        for (int i = 0; i < ip.length(); i++) {
            char c = ip.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '.' || c == '-' || c == '_') {
                out.append(c);
            } else if (c == ':') {
                out.append('_');
            }
        }
        return out.isEmpty() ? "unknown" : out.toString();
    }
}
