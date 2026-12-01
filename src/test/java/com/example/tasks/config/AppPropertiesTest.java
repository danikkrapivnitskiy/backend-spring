package com.example.tasks.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class AppPropertiesTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AppProperties.class)
    static class PropsConfig {}

    // Loads the real application.yml with the dev profile, so the shipped defaults are what is
    // validated
    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withUserConfiguration(PropsConfig.class)
                    .withPropertyValues("spring.profiles.active=dev");

    @Test
    void shippedDevDefaultsAreValid() {
        runner.run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx.getBean(AppProperties.class).pagination().maxSize()).isEqualTo(100);
        });
    }

    @Test
    void zeroMaxPageSizeStopsStartup() {
        runner.withPropertyValues("app.pagination.max-size=0")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("maxSize");
                });
    }

    @Test
    void defaultSizeAboveMaxStopsStartup() {
        runner.withPropertyValues("app.pagination.default-size=101")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).hasStackTraceContaining("must not exceed");
                });
    }

    @Test
    void missingPublicKeyLocationStopsStartup() {
        // Neither dev nor prod: the required key location is absent
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(PropsConfig.class)
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).hasStackTraceContaining("field 'security'");
                });
    }
}
