package com.securecommerce.platform.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DatabaseUrlEnvironmentPostProcessorTest {

    @Test
    void linkedDatabaseReplacesSeparateSettings() {
        MockEnvironment env = prod("postgresql://shop_user:p%40ss%2B1@dpg-example-a:5432/shop")
                .withProperty("spring.datasource.url", "jdbc:postgresql://old-host/old")
                .withProperty("spring.datasource.password", "old");
        process(env);
        assertThat(env.getProperty("spring.datasource.url")).isEqualTo("jdbc:postgresql://dpg-example-a:5432/shop");
        assertThat(env.getProperty("spring.datasource.username")).isEqualTo("shop_user");
        assertThat(env.getProperty("spring.datasource.password")).isEqualTo("p@ss+1");
    }

    @Test
    void portIsOptionalAndQueryIsKept() {
        MockEnvironment env = prod("postgres://u:p@dpg-example-a/shop?sslmode=require");
        process(env);
        assertThat(env.getProperty("spring.datasource.url")).isEqualTo("jdbc:postgresql://dpg-example-a:5432/shop?sslmode=require");
    }

    @Test
    void ignoredOutsideProductionAndWhenUnset() {
        MockEnvironment dev = new MockEnvironment().withProperty("DATABASE_URL", "postgresql://u:p@h/db")
                .withProperty("spring.datasource.url", "jdbc:h2:mem:x");
        process(dev);
        assertThat(dev.getProperty("spring.datasource.url")).isEqualTo("jdbc:h2:mem:x");

        MockEnvironment unset = prod("").withProperty("spring.datasource.url", "jdbc:postgresql://h/db");
        process(unset);
        assertThat(unset.getProperty("spring.datasource.url")).isEqualTo("jdbc:postgresql://h/db");
    }

    @Test
    void invalidUrlFailsWithoutRevealingIt() {
        for (String bad : new String[]{"mysql://u:s3cret@h/db", "postgresql://u:s3 cret@h/db", "postgresql://h/db"}) {
            assertThatThrownBy(() -> process(prod(bad)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasNoCause()
                    .hasMessageContaining("DATABASE_URL")
                    .hasMessageNotContaining("cret");
        }
    }

    private static MockEnvironment prod(String url) {
        MockEnvironment env = new MockEnvironment().withProperty("DATABASE_URL", url);
        env.setActiveProfiles("prod");
        return env;
    }

    private static void process(MockEnvironment env) {
        new DatabaseUrlEnvironmentPostProcessor().postProcessEnvironment(env, new SpringApplication());
    }
}
