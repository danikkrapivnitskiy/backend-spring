package com.example.tasks.config;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AppProperties.class)
public class AppConfig {

    // Injected wherever "now" matters so tests can pin time
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
