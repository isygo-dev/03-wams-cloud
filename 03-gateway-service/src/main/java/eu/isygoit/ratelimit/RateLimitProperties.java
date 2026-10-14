package eu.isygoit.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Edge rate limiting for the public authentication endpoints (see {@link AuthRateLimitFilter}).
 * Patterns are Ant-style and are matched against the normalised path (so the gateway prefix, e.g. /ims, is covered
 * by the leading {@code /**}).
 */
@Component
@ConfigurationProperties(prefix = "app.gateway.rate-limit")
public class RateLimitProperties {

    /**
     * Master switch.
     */
    private boolean enabled = true;

    /**
     * Number of trusted reverse proxies in front of the gateway (nginx = 1). The client IP is the entry added by
     * the nearest trusted proxy in X-Forwarded-For, so a client cannot spoof it. Use 0 when clients connect
     * directly (X-Forwarded-For is then ignored).
     */
    private int trustedProxies = 1;

    private List<Rule> rules = defaultRules();

    private static List<Rule> defaultRules() {
        List<Rule> rules = new ArrayList<>();
        rules.add(new Rule("/**/public/auth/authenticate", 10, 60));
        rules.add(new Rule("/**/public/auth/authType", 20, 60));
        rules.add(new Rule("/**/public/auth/qr/**", 60, 60));
        rules.add(new Rule("/**/public/auth/register", 5, 60));
        rules.add(new Rule("/**/public/auth/password/**", 5, 60));
        rules.add(new Rule("/**/public/auth/accounts", 20, 60));
        rules.add(new Rule("/**/public/password/**", 5, 60));
        rules.add(new Rule("/**/public/user/**", 20, 60));
        return rules;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getTrustedProxies() {
        return trustedProxies;
    }

    public void setTrustedProxies(int trustedProxies) {
        this.trustedProxies = trustedProxies;
    }

    public List<Rule> getRules() {
        return rules;
    }

    public void setRules(List<Rule> rules) {
        this.rules = rules;
    }

    /**
     * One throttled path group: at most {@code limit} requests per {@code windowSeconds}, per client IP.
     */
    public static class Rule {
        private String pattern;
        private int limit;
        private int windowSeconds;

        public Rule() {
        }

        public Rule(String pattern, int limit, int windowSeconds) {
            this.pattern = pattern;
            this.limit = limit;
            this.windowSeconds = windowSeconds;
        }

        public String getPattern() {
            return pattern;
        }

        public void setPattern(String pattern) {
            this.pattern = pattern;
        }

        public int getLimit() {
            return limit;
        }

        public void setLimit(int limit) {
            this.limit = limit;
        }

        public int getWindowSeconds() {
            return windowSeconds;
        }

        public void setWindowSeconds(int windowSeconds) {
            this.windowSeconds = windowSeconds;
        }
    }
}
