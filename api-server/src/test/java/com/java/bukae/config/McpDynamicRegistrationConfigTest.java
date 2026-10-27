package com.java.bukae.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class McpDynamicRegistrationConfigTest {
    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withUserConfiguration(Application.class)
            .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
            .withBean(RegisteredClientRepository.class, () -> mock(RegisteredClientRepository.class))
            .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class));

    @Test
    void defaultOffAndAuthOffNeverFallThroughToController() {
        for (String[] flags : new String[][] {{}, {"app.mcp.dcr.enabled=true"}, {"app.mcp.auth.enabled=true"}}) {
            runner.withPropertyValues(flags).run(context -> {
                var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
                mvc.perform(post("/oauth2/register").header("Host", "mcp.example").contentType("application/json").content("{}"))
                        .andExpect(status().isNotFound()).andExpect(header().string("Cache-Control", "no-store"));
            });
        }
    }

    @Test
    void dedicatedEnabledChainPermitsOnlyHostPostJsonWithoutCsrfOrSession() {
        runner.withPropertyValues("app.mcp.auth.enabled=true", "app.mcp.dcr.enabled=true", "app.mcp.auth.issuer=https://mcp.example")
                .run(context -> {
                    var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
                    mvc.perform(post("/oauth2/register").header("Host", "mcp.example").contentType("application/json").content("{}"))
                            .andExpect(status().isCreated()).andExpect(header().doesNotExist("Set-Cookie"));
                    mvc.perform(post("/oauth2/register").header("Host", "web.example").contentType("application/json").content("{}"))
                            .andExpect(status().isNotFound());
                    mvc.perform(get("/oauth2/register").header("Host", "mcp.example"))
                            .andExpect(status().isMethodNotAllowed());
                    mvc.perform(post("/oauth2/register").header("Host", "mcp.example").contentType("text/plain").content("{}"))
                            .andExpect(status().isBadRequest());
                    mvc.perform(post("/connect/register").header("Host", "mcp.example").contentType("application/json").content("{}"))
                            .andExpect(status().isNotFound());
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebSecurity
    @EnableWebMvc
    @ImportAutoConfiguration(PropertyPlaceholderAutoConfiguration.class)
    @Import({McpDynamicRegistrationConfig.class, RegistrationProbe.class})
    static class Application {}

    @RestController
    static class RegistrationProbe {
        @PostMapping("/oauth2/register")
        @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
        String register() { return "{}"; }
    }
}
