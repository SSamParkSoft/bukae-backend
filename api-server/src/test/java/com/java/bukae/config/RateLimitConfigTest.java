package com.java.bukae.config;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.local.LocalBucket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitConfigTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(RateLimitConfig.class);

    @Test
    void defaultsPreserveTwentyTokensPerSecond() {
        assertPolicy(20, 20);
    }

    @Test
    void customCapacityAndRefillAreIndependent() {
        assertPolicy(2000, 1200,
                "app.rate-limit.capacity=2000", "app.rate-limit.refill-tokens-per-second=1200");
    }

    @Test
    void runtimeEnvironmentNamesBindToPolicy() {
        contextRunner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                new SystemEnvironmentPropertySource("rate-limit-env", Map.of(
                        "APP_RATE_LIMIT_CAPACITY", "2000",
                        "APP_RATE_LIMIT_REFILL_TOKENS_PER_SECOND", "2000"))))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    LocalBucket bucket = (LocalBucket) context.getBean(RateLimitConfig.class).resolveBucket();
                    assertThat(bucket.getConfiguration().getBandwidths()[0].getCapacity()).isEqualTo(2000);
                    assertThat(bucket.getConfiguration().getBandwidths()[0].getRefillTokens()).isEqualTo(2000);
                });
    }

    @ParameterizedTest
    @CsvSource({"capacity,0", "capacity,-1", "capacity,10001", "capacity,abc",
            "refill-tokens-per-second,0", "refill-tokens-per-second,-1",
            "refill-tokens-per-second,10001", "refill-tokens-per-second,abc"})
    void invalidPolicyFailsStartup(String property, String value) {
        contextRunner.withPropertyValues("app.rate-limit." + property + "=" + value)
                .run(context -> assertThat(context).hasFailed());
    }

    private void assertPolicy(int capacity, int refill, String... properties) {
        contextRunner.withPropertyValues(properties).run(context -> {
            assertThat(context).hasNotFailed();
            Bucket bucket = context.getBean(RateLimitConfig.class).resolveBucket();
            Bandwidth bandwidth = ((LocalBucket) bucket).getConfiguration().getBandwidths()[0];
            assertThat(bandwidth.getCapacity()).isEqualTo(capacity);
            assertThat(bandwidth.getRefillTokens()).isEqualTo(refill);
            assertThat(bandwidth.getRefillPeriodNanos()).isEqualTo(Duration.ofSeconds(1).toNanos());
            assertThat(bandwidth.isRefillIntervally()).isFalse();
            assertThat(bucket.getAvailableTokens()).isEqualTo(capacity);
        });
    }
}
