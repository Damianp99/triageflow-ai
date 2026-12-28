package com.damianp.triageflow.api;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI triageflowOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Triageflow Intake API")
                        .description("Ticket intake and orchestration for the triageflow-ai triage pipeline.")
                        .version("1.0.0")
                        .license(new License().name("MIT").url("https://opensource.org/licenses/MIT")));
    }
}
