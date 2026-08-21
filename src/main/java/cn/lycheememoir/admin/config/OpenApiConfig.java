package cn.lycheememoir.admin.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI adminOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Aha Admin API")
                        .version("v1")
                        .description("Aha administrator APIs. Operations require an authenticated administrator session.")
                        .contact(new Contact().name("Aha").url("https://www.aha-idea.com/admin/")))
                .servers(List.of(new Server()
                        .url("https://www.aha-idea.com")
                        .description("Production")))
                .components(new Components().addSecuritySchemes("adminSession",
                        new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.COOKIE)
                                .name("JSESSIONID")
                                .description("Administrator session cookie issued by the admin login flow.")));
    }
}
