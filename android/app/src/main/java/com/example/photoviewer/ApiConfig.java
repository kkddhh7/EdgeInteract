package com.example.photoviewer;

/**
 * Central place to read server configuration that is injected via BuildConfig.
 * Set SERVER_URL, SERVER_TOKEN, and EDGE_ID in local.properties to avoid hard-coding secrets.
 */
public final class ApiConfig {
    private ApiConfig() {}

    public static String getBaseUrl() {
        return BuildConfig.API_BASE_URL;
    }

    public static String getToken() {
        return BuildConfig.API_TOKEN;
    }

    public static String getEdgeId() {
        return BuildConfig.EDGE_ID;
    }
}
