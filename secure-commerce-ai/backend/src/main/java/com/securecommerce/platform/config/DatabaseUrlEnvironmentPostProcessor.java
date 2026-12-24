package com.securecommerce.platform.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Profiles;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Map;

/**
 * Lets the hosting platform link its database: DATABASE_URL (postgresql://user:password@host/db) is
 * translated to the JDBC settings Spring needs and takes precedence over them. Production only.
 */
public class DatabaseUrlEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String databaseUrl = environment.getProperty("DATABASE_URL");
        if (databaseUrl == null || databaseUrl.isBlank() || !environment.acceptsProfiles(Profiles.of("prod"))) {
            return;
        }
        URI uri = parse(databaseUrl.trim());
        String[] credentials = uri.getRawUserInfo().split(":", 2);
        String jdbcUrl = "jdbc:postgresql://" + uri.getHost() + ":" + (uri.getPort() == -1 ? 5432 : uri.getPort())
                + uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        environment.getPropertySources().addFirst(new MapPropertySource("linkedDatabaseUrl", Map.of(
                "spring.datasource.url", jdbcUrl,
                "spring.datasource.username", decode(credentials[0]),
                "spring.datasource.password", decode(credentials[1]))));
    }

    /** The URL holds a password, so errors never include it or the parser's message. */
    private static URI parse(String databaseUrl) {
        URI uri = null;
        try {
            uri = new URI(databaseUrl);
        } catch (URISyntaxException ignored) {
            // reported below without the value
        }
        if (uri == null || uri.getHost() == null || uri.getScheme() == null || !uri.getScheme().matches("postgres(ql)?")
                || uri.getRawUserInfo() == null || !uri.getRawUserInfo().contains(":")
                || uri.getRawPath() == null || uri.getRawPath().length() < 2) {
            throw new IllegalStateException("DATABASE_URL must look like postgresql://user:password@host/database");
        }
        return uri;
    }

    private static String decode(String raw) {
        return URI.create("x://h/?" + raw).getQuery();
    }
}
