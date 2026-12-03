package com.helpmepatch.test;

import com.helpmepatch.config.Sleeper;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Advances the fake clock instead of sleeping, so settle windows are instant and correct. */
@TestConfiguration(proxyBeanMethods = false)
public class AdvancingSleeperConfig {
    @Bean
    @Primary
    Sleeper advancingSleeper(FakeClock clock) {
        return clock::advanceMillis;
    }
}
