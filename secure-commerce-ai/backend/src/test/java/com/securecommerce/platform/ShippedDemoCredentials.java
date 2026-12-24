package com.securecommerce.platform;

import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the demo administrator's published credential out of V19 at run time, so that no test
 * source, assertion message or log line ever has to contain it.
 */
final class ShippedDemoCredentials {

    static final String ADMIN_EMAIL = "admin@shopivo.com";
    private static final String V19 = read("db/migration/V19__demo_seed_expansion.sql");

    private ShippedDemoCredentials() {}

    static String adminHash() {
        return find("'" + Pattern.quote(ADMIN_EMAIL) + "',\\s*'(\\$2[aby]\\$[^']+)'");
    }

    static String adminPassword() {
        return find("--\\s+Admin password:\\s+(\\S+)");
    }

    private static String find(String regex) {
        Matcher m = Pattern.compile(regex).matcher(V19);
        if (!m.find()) throw new IllegalStateException("V19 no longer has the expected demo administrator entry");
        return m.group(1);
    }

    private static String read(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
