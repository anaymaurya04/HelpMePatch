package com.helpmepatch.test;

import com.helpmepatch.config.Sleeper;

import java.util.ArrayList;
import java.util.List;

public class FakeSleeper implements Sleeper {
    private final List<Long> sleeps = new ArrayList<>();

    @Override
    public void sleep(long millis) {
        sleeps.add(millis);
    }

    public List<Long> slept() {
        return sleeps;
    }
}
