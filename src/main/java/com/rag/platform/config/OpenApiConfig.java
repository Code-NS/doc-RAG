package com.rag.platform.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI ragOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("RAG Platform API")
                        .version("1.0.0")
                        .description("Production-grade Retrieval-Augmented-Generation platform — V1 (vector) and V2 (structured) pipelines.")
                        .contact(new Contact().name("RAG Platform"))
                        .license(new License().name("Apache 2.0")));
    }
}
