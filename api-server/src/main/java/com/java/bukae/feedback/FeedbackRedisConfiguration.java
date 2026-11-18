package com.java.bukae.feedback;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.SocketOptions;
import io.lettuce.core.TimeoutOptions;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.concurrent.locks.ReentrantLock;

/** Separate ACL and client lifecycle; Redis failure never blocks startup of the web API. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"app.feedback.enabled", "app.auth-state.enabled"}, havingValue = "true")
@Conditional(FeedbackRedisConfiguration.CredentialsPresent.class)
class FeedbackRedisConfiguration {

    @Bean(destroyMethod = "close")
    Connection feedbackRedisConnection(
            @Value("${app.feedback.redis.host:localhost}") String host,
            @Value("${app.feedback.redis.port:6379}") int port,
            @Value("${app.feedback.redis.username}") String username,
            @Value("${app.feedback.redis.password}") String password,
            @Value("${app.feedback.redis.ssl:false}") boolean ssl) {
        var timeout = Duration.ofMillis(500);
        var uri = RedisURI.Builder.redis(host, port).withAuthentication(username, password)
                .withTimeout(timeout).withSsl(ssl).build();
        RedisClient client = RedisClient.create(uri);
        client.setOptions(ClientOptions.builder()
                .autoReconnect(false).requestQueueSize(64)
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                .socketOptions(SocketOptions.builder().connectTimeout(timeout).build())
                .timeoutOptions(TimeoutOptions.enabled(timeout)).build());
        return new Connection(client);
    }

    @Bean
    FeedbackQueue feedbackQueue(Connection connection, ObjectMapper json) {
        return new FeedbackQueue(connection::commands, json);
    }

    @Bean(initMethod = "start", destroyMethod = "close")
    FeedbackWorker feedbackWorker(FeedbackQueue queue, FeedbackWriter writer) {
        return new FeedbackWorker(queue, writer);
    }

    static final class CredentialsPresent implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var environment = context.getEnvironment();
            return StringUtils.hasText(environment.getProperty("app.feedback.redis.username"))
                    && StringUtils.hasText(environment.getProperty("app.feedback.redis.password"));
        }
    }

    static final class Connection implements AutoCloseable {
        private final RedisClient client;
        private final ReentrantLock connectLock = new ReentrantLock();
        private volatile StatefulRedisConnection<String, String> connection;
        private volatile boolean closed;

        Connection(RedisClient client) {
            this.client = client;
        }

        RedisCommands<String, String> commands() {
            var current = connection;
            if (current != null && current.isOpen() && !closed) return current.sync();
            // One bounded handshake can run at a time; fail fast for concurrent callers.
            if (!connectLock.tryLock()) throw new IllegalStateException("Feedback Redis reconnecting");
            try {
                if (closed) throw new IllegalStateException("Feedback Redis closed");
                if (connection == null || !connection.isOpen()) {
                    if (connection != null) connection.close();
                    connection = client.connect();
                }
                return connection.sync();
            } finally {
                connectLock.unlock();
            }
        }

        @Override
        public void close() {
            connectLock.lock();
            try {
                closed = true;
                if (connection != null) connection.close();
                client.shutdown();
            } finally {
                connectLock.unlock();
            }
        }
    }
}
