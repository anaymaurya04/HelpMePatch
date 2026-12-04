package com.helpmepatch.shop;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class ShopRuntimeLifecycle implements ApplicationRunner, AutoCloseable {
    private final ShopRuntimeManager runtime;

    public ShopRuntimeLifecycle(ShopRuntimeManager runtime) {
        this.runtime = runtime;
    }

    @Override
    public void run(ApplicationArguments args) {
        runtime.startIfEnabled();
    }

    @Override
    public void close() {
        runtime.stop();
    }
}
