package com.java.bukae.security.authstate;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.SocketOptions;
import io.lettuce.core.TimeoutOptions;
import io.lettuce.core.api.StatefulRedisConnection;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import java.time.Duration;

/** Dedicated opt-in lifecycle; no Redis starter/health contributor is installed when disabled. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.auth-state.enabled", havingValue = "true")
@EnableConfigurationProperties(AuthStateRedisConfiguration.Properties.class)
public class AuthStateRedisConfiguration {
    @Bean(destroyMethod = "shutdown")
    RedisClient authStateRedisClient(Properties properties) {
        properties.validate();
        RedisURI.Builder uri = RedisURI.Builder.redis(properties.host, properties.port)
                .withTimeout(properties.commandTimeout).withSsl(properties.ssl);
        if (!properties.username.isBlank()) uri.withAuthentication(properties.username, properties.password);
        else if (!properties.password.isEmpty()) uri.withPassword(properties.password.toCharArray());
        RedisClient client = RedisClient.create(uri.build());
        client.setOptions(ClientOptions.builder()
                .autoReconnect(true).requestQueueSize(64)
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                .socketOptions(SocketOptions.builder().connectTimeout(properties.commandTimeout).build())
                .timeoutOptions(TimeoutOptions.enabled(properties.commandTimeout)).build());
        return client;
    }

    @Lazy
    @Bean(destroyMethod = "close")
    StatefulRedisConnection<String, String> authStateRedisConnection(RedisClient authStateRedisClient) {
        return authStateRedisClient.connect();
    }

    @Bean
    AuthStateStore authStateStore(@Lazy StatefulRedisConnection<String, String> authStateRedisConnection) {
        return new RedisAuthStateStore(() -> authStateRedisConnection.sync(), Duration.ofMinutes(5));
    }

    @ConfigurationProperties("app.auth-state.redis")
    public static class Properties {
        private String host = "localhost";
        private int port = 6379;
        private String username = "";
        private String password = "";
        private boolean ssl;
        private Duration commandTimeout = Duration.ofMillis(500);

        private void validate() {
            if (host == null || host.isBlank() || port < 1 || port > 65535 || commandTimeout == null
                    || commandTimeout.compareTo(Duration.ofMillis(1)) < 0 || commandTimeout.compareTo(Duration.ofSeconds(5)) > 0) {
                throw new IllegalArgumentException("Invalid authentication Redis configuration");
            }
            if (!username.isBlank() && password.isEmpty()) throw new IllegalArgumentException("Redis ACL password required");
        }

        public String getHost() { return host; }
        public void setHost(String host) { this.host = host; }
        public int getPort() { return port; }
        public void setPort(int port) { this.port = port; }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public boolean isSsl() { return ssl; }
        public void setSsl(boolean ssl) { this.ssl = ssl; }
        public Duration getCommandTimeout() { return commandTimeout; }
        public void setCommandTimeout(Duration commandTimeout) { this.commandTimeout = commandTimeout; }
    }
}
