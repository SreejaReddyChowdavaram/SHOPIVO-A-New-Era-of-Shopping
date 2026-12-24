package com.securecommerce.platform.security.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.security.service.RateLimiterService;
import com.securecommerce.platform.security.service.RateLimiterService.RateLimitResult;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Every visitor behind Cloudflare arrives from a few shared addresses; a limit must follow the visitor. */
class RateLimitingFilterClientIpTest {

    private static final String EDGE = "172.68.10.20";

    private final RateLimiterService limiter = mock(RateLimiterService.class);
    private final RateLimitingFilter filter = new RateLimitingFilter(limiter, new ObjectMapper());

    @Test
    void visitorsBehindCloudflareAreLimitedSeparately() {
        assertThat(filter.resolveClientIp(request("/auth/login", EDGE, "106.51.72.100"))).isEqualTo("106.51.72.100");
        assertThat(filter.resolveClientIp(request("/auth/login", EDGE, "49.37.10.5"))).isEqualTo("49.37.10.5");
    }

    @Test
    void spoofedEntryDoesNotEscapeTheLimit() {
        assertThat(filter.resolveClientIp(request("/auth/login", EDGE, "8.8.8.8, 106.51.72.100")))
                .isEqualTo("106.51.72.100");
        when(limiter.isTrustedProxyEnabled()).thenReturn(true);
        assertThat(filter.resolveClientIp(request("/auth/login", "10.0.0.1", "8.8.8.8, 106.51.72.100, 10.0.1.5")))
                .isEqualTo("106.51.72.100");
    }

    @Test
    void passwordResetIsLimitedPerVisitorBehindCloudflare() throws Exception {
        when(limiter.isEnabled()).thenReturn(true);
        when(limiter.checkPasswordResetLimit(anyString())).thenReturn(RateLimitResult.allowed());
        filter.doFilter(request("/auth/forgot-password/send-otp", EDGE, "106.51.72.100"),
                new MockHttpServletResponse(), new MockFilterChain());
        verify(limiter).checkPasswordResetLimit("106.51.72.100");
    }

    @Test
    void passwordResetIsNotLimitedOnAnUnknownProxyAddress() throws Exception {
        when(limiter.isEnabled()).thenReturn(true);
        filter.doFilter(request("/auth/forgot-password/send-otp", "10.0.0.1", "106.51.72.100"),
                new MockHttpServletResponse(), new MockFilterChain());
        filter.doFilter(request("/auth/forgot-password/send-otp", "203.0.113.9", "106.51.72.100"),
                new MockHttpServletResponse(), new MockFilterChain());
        filter.doFilter(request("/auth/forgot-password/send-otp", EDGE, null),
                new MockHttpServletResponse(), new MockFilterChain());
        verify(limiter, never()).checkPasswordResetLimit(anyString());
    }

    private static MockHttpServletRequest request(String path, String peer, String forwardedFor) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setRemoteAddr(peer);
        if (forwardedFor != null) request.addHeader("X-Forwarded-For", forwardedFor);
        return request;
    }
}
