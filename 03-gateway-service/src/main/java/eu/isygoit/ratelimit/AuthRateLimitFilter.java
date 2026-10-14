package eu.isygoit.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.support.ipresolver.XForwardedRemoteAddressResolver;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * Interim edge throttle for the public authentication endpoints: per client IP and per path group, answering
 * 429 with a Retry-After header once the budget is exhausted.
 */
@Component
public class AuthRateLimitFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(AuthRateLimitFilter.class);
    private static final Pattern PATH_PARAMS = Pattern.compile(";[^/]*");
    private static final Pattern MULTI_SLASH = Pattern.compile("/{2,}");
    private static final byte[] BODY =
            "{\"status\":429,\"error\":\"Too Many Requests\"}".getBytes(StandardCharsets.UTF_8);

    private final RateLimitProperties properties;
    private final FixedWindowRateLimiter limiter;
    private final AntPathMatcher matcher = new AntPathMatcher();
    private final XForwardedRemoteAddressResolver forwardedResolver;

    @Autowired
    public AuthRateLimitFilter(RateLimitProperties properties) {
        this(properties, System::currentTimeMillis);
    }

    AuthRateLimitFilter(RateLimitProperties properties, LongSupplier clockMillis) {
        this.properties = properties;
        this.limiter = new FixedWindowRateLimiter(clockMillis);
        this.forwardedResolver = properties.getTrustedProxies() > 0
                ? XForwardedRemoteAddressResolver.maxTrustedIndex(properties.getTrustedProxies())
                : null;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!properties.isEnabled() || HttpMethod.OPTIONS.equals(exchange.getRequest().getMethod())) {
            return chain.filter(exchange);
        }

        String path = normalize(exchange.getRequest().getPath().value());
        RateLimitProperties.Rule rule = findRule(path);
        if (rule == null) {
            return chain.filter(exchange);
        }

        String client = clientIp(exchange);
        FixedWindowRateLimiter.Decision decision =
                limiter.tryAcquire(rule.getPattern() + "|" + client, rule.getLimit(), rule.getWindowSeconds() * 1000L);
        if (decision.allowed()) {
            return chain.filter(exchange);
        }

        if (decision.firstBlock()) {
            log.warn("Rate limit exceeded: client={} rule={} limit={}/{}s", client, rule.getPattern(),
                    rule.getLimit(), rule.getWindowSeconds());
        }
        var response = exchange.getResponse();
        response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
        response.getHeaders().set("Retry-After", String.valueOf(decision.retryAfterSeconds()));
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(BODY)));
    }

    private RateLimitProperties.Rule findRule(String path) {
        List<RateLimitProperties.Rule> rules = properties.getRules();
        if (rules == null) {
            return null;
        }
        for (RateLimitProperties.Rule rule : rules) {
            if (matcher.match(rule.getPattern().toLowerCase(Locale.ROOT), path)) {
                return rule;
            }
        }
        return null;
    }

    /**
     * Strips path parameters (";x=1"), collapses repeated slashes, drops a trailing slash and lower-cases, so
     * trivial variants of a throttled path cannot dodge the matcher.
     */
    static String normalize(String path) {
        String normalized = PATH_PARAMS.matcher(path).replaceAll("");
        normalized = MULTI_SLASH.matcher(normalized).replaceAll("/");
        if (normalized.length() > 1 && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized.toLowerCase(Locale.ROOT);
    }

    private String clientIp(ServerWebExchange exchange) {
        InetSocketAddress address = forwardedResolver != null
                ? forwardedResolver.resolve(exchange)
                : exchange.getRequest().getRemoteAddress();
        return address == null ? "unknown" : address.getHostString();
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
