package com.example.tasks.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

// Separate class so web-slice tests (which skip @Configuration scanning of JPA) are not forced to
// load JPA
@Configuration(proxyBeanMethods = false)
@EnableJpaAuditing
public class JpaAuditingConfig {}
