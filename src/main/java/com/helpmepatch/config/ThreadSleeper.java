package com.helpmepatch.config;

import org.springframework.stereotype.Component;

@Component
class ThreadSleeper implements Sleeper {
    @Override
    public void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
