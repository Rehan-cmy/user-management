package com.example.usermanagement.service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Service;

@Service
public class StatsService {
    private static final int MAX_TIMES = 20;

    private final AtomicInteger total = new AtomicInteger();
    private final AtomicInteger hits = new AtomicInteger();
    private final AtomicInteger misses = new AtomicInteger();
    private final ConcurrentLinkedDeque<Long> times = new ConcurrentLinkedDeque<>();

    public long record(long millis) {
        total.incrementAndGet();
        if (millis < 100) {
            hits.incrementAndGet();
        } else {
            misses.incrementAndGet();
        }
        times.addLast(millis);
        while (times.size() > MAX_TIMES) {
            times.pollFirst();
        }
        return millis;
    }

    public Stats snapshot() {
        return new Stats(total.get(), hits.get(), misses.get(), new ArrayList<>(times));
    }

    public record Stats(int total, int hits, int misses, List<Long> responseTimesMs) {}
}