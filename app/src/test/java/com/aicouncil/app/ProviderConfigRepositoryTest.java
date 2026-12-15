package com.aicouncil.app;

import org.junit.Test;

import static org.junit.Assert.*;

public class ProviderConfigRepositoryTest {
    @Test
    public void endpointMatchingIgnoresSchemeHostCaseAndTrailingSlash() {
        assertTrue(ProviderConfigRepository.endpointsMatch(
                "https://api.example.com/v1/", "HTTPS://API.EXAMPLE.COM/v1"));
    }

    @Test
    public void endpointMatchingDoesNotCrossProviders() {
        assertFalse(ProviderConfigRepository.endpointsMatch(
                "https://api.example.com/v1", "https://other.example.com/v1"));
        assertFalse(ProviderConfigRepository.endpointsMatch(
                "https://api.example.com/V1", "https://api.example.com/v1"));
        assertFalse(ProviderConfigRepository.endpointsMatch(
                "https://api.example.com/v1", "http://api.example.com/v1"));
        assertFalse(ProviderConfigRepository.endpointsMatch("", "https://api.example.com/v1"));
        assertFalse(ProviderConfigRepository.endpointsMatch(null, "https://api.example.com/v1"));
    }
}
