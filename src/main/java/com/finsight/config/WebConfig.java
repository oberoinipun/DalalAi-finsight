package com.finsight.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Shared web beans: an HTTP client for the agents and the OpenAPI/Swagger spec.
 */
@Configuration
public class WebConfig {

    @Bean
    public RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }

    @Bean
    public OpenAPI finSightOpenAPI() {
        return new OpenAPI().info(new Info()
                .title("DalalAI API")
                .description("Autonomous Financial Intelligence Platform — multi-agent market monitoring, "
                        + "AI risk analysis, analyst reports and smart alerts.")
                .version("1.0.0")
                .contact(new Contact().name("DalalAI").email("hello@dalalai.com"))
                .license(new License().name("Internal — Upskilling Project")));
    }
}
