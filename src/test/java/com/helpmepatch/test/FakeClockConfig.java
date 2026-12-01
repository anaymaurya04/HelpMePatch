package com.helpmepatch.test;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Instant;

@TestConfiguration(proxyBeanMethods = false)
public class FakeClockConfig {
    @Bean
    @Primary
    FakeClock fakeClock() {
        return new FakeClock(Instant.now());
    }
}
