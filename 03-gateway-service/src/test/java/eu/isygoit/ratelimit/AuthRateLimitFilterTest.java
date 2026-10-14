package eu.isygoit.ratelimit;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A9: burst from one IP gets 429 + Retry-After; the real client IP is used.
 */
class AuthRateLimitFilterTest {

    private static final String AUTHENTICATE = "/ims/api/v1/public/auth/authenticate";

    private final AtomicInteger passedThrough = new AtomicInteger();
    private final GatewayFilterChain chain = exchange -> {
        passedThrough.incrementAndGet();
        return Mono.empty();
    };
    private final AtomicLong clock = new AtomicLong(1_000_000L);

    private AuthRateLimitFilter filter(int trustedProxies) {
        RateLimitProperties properties = new RateLimitProperties();
        properties.setTrustedProxies(trustedProxies);
        return new AuthRateLimitFilter(properties, clock::get);
    }

    private MockServerWebExchange post(String path, String remoteIp, String forwardedFor) {
        MockServerHttpRequest.BaseBuilder<?> builder = MockServerHttpRequest.post(path)
                .remoteAddress(new InetSocketAddress(remoteIp, 50000));
        if (forwardedFor != null) {
            builder.header("X-Forwarded-For", forwardedFor);
        }
        return MockServerWebExchange.from(builder);
    }

    private HttpStatus send(AuthRateLimitFilter filter, MockServerWebExchange exchange) {
        filter.filter(exchange, chain).block();
        return exchange.getResponse().getStatusCode() == null ? HttpStatus.OK
                : HttpStatus.valueOf(exchange.getResponse().getStatusCode().value());
    }

    @Test
    void burstOnAuthenticateIsBlockedWith429AndRetryAfter() {
        AuthRateLimitFilter filter = filter(1);
        for (int i = 0; i < 10; i++) {
            assertEquals(HttpStatus.OK, send(filter, post(AUTHENTICATE, "10.0.0.1", "203.0.113.7")));
        }

        MockServerWebExchange blocked = post(AUTHENTICATE, "10.0.0.1", "203.0.113.7");
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, send(filter, blocked));

        String retryAfter = blocked.getResponse().getHeaders().getFirst("Retry-After");
        assertNotNull(retryAfter);
        assertTrue(Long.parseLong(retryAfter) >= 1);
        assertEquals(10, passedThrough.get());
    }

    @Test
    void budgetResetsAfterTheWindow() {
        AuthRateLimitFilter filter = filter(1);
        for (int i = 0; i < 11; i++) {
            send(filter, post(AUTHENTICATE, "10.0.0.1", "203.0.113.7"));
        }
        clock.addAndGet(61_000L);

        assertEquals(HttpStatus.OK, send(filter, post(AUTHENTICATE, "10.0.0.1", "203.0.113.7")));
    }

    @Test
    void differentClientIpsHaveSeparateBudgets() {
        AuthRateLimitFilter filter = filter(1);
        for (int i = 0; i < 11; i++) {
            send(filter, post(AUTHENTICATE, "10.0.0.1", "203.0.113.7"));
        }

        assertEquals(HttpStatus.OK, send(filter, post(AUTHENTICATE, "10.0.0.1", "203.0.113.8")));
    }

    @Test
    void spoofedLeftmostForwardedForEntryCannotEvadeTheLimit() {
        AuthRateLimitFilter filter = filter(1);
        for (int i = 0; i < 10; i++) {
            send(filter, post(AUTHENTICATE, "10.0.0.1", "spoof-" + i + ", 203.0.113.7"));
        }

        assertEquals(HttpStatus.TOO_MANY_REQUESTS,
                send(filter, post(AUTHENTICATE, "10.0.0.1", "spoof-new, 203.0.113.7")));
    }

    @Test
    void withNoTrustedProxyTheForwardedHeaderIsIgnored() {
        AuthRateLimitFilter filter = filter(0);
        for (int i = 0; i < 10; i++) {
            send(filter, post(AUTHENTICATE, "10.0.0.1", "spoof-" + i));
        }

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, send(filter, post(AUTHENTICATE, "10.0.0.1", "spoof-new")));
    }

    @Test
    void pathVariantsShareTheSameBudget() {
        AuthRateLimitFilter filter = filter(1);
        for (int i = 0; i < 5; i++) {
            send(filter, post(AUTHENTICATE, "10.0.0.1", "203.0.113.7"));
            send(filter, post("/ims//api/v1/public/auth/authenticate;x=1", "10.0.0.1", "203.0.113.7"));
        }

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, send(filter, post(AUTHENTICATE, "10.0.0.1", "203.0.113.7")));
    }

    @Test
    void unrelatedPathsAndPreflightRequestsAreNotCounted() {
        AuthRateLimitFilter filter = filter(1);
        for (int i = 0; i < 50; i++) {
            assertEquals(HttpStatus.OK, send(filter, post("/ims/api/v1/private/account", "10.0.0.1", "203.0.113.7")));
        }
        for (int i = 0; i < 50; i++) {
            MockServerWebExchange preflight = MockServerWebExchange.from(
                    MockServerHttpRequest.options(AUTHENTICATE).remoteAddress(new InetSocketAddress("10.0.0.1", 1)));
            assertEquals(HttpStatus.OK, send(filter, preflight));
        }
        assertEquals(HttpStatus.OK, send(filter, post(AUTHENTICATE, "10.0.0.1", "203.0.113.7")));
    }

    @Test
    void kmsPublicPasswordEndpointsAreThrottled() {
        AuthRateLimitFilter filter = filter(1);
        String path = "/kms/api/v1/public/password/matches/OTP";
        for (int i = 0; i < 5; i++) {
            assertEquals(HttpStatus.OK, send(filter, post(path, "10.0.0.1", "203.0.113.7")));
        }

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, send(filter, post(path, "10.0.0.1", "203.0.113.7")));
    }

    @Test
    void disabledFilterLetsEverythingThrough() {
        RateLimitProperties properties = new RateLimitProperties();
        properties.setEnabled(false);
        AuthRateLimitFilter filter = new AuthRateLimitFilter(properties, clock::get);
        for (int i = 0; i < 50; i++) {
            assertEquals(HttpStatus.OK, send(filter, post(AUTHENTICATE, "10.0.0.1", "203.0.113.7")));
        }
    }
}
