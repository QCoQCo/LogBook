package com.skull.logbook.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

@Configuration
public class LLMConfig {

    @Value("${llm.google.api-key}")
    private String googleApiKey;

    @Value("#{'${llm.google.models}'.split(',')}")
    private java.util.List<String> googleModels;

    @Bean
    public WebClient googleWebClient() {
        return WebClient.builder()
                .baseUrl("https://generativelanguage.googleapis.com")
                .defaultHeader("Content-Type", "application/json")
                .build();
    }

    @Bean
    public String googleApiKey() {
        return googleApiKey;
    }

    @Bean
    public java.util.List<String> googleModels() {
        return googleModels;
    }
}
