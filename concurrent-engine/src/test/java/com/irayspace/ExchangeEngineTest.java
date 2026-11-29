package com.irayspace;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Timeout;

public class ExchangeEngineTest {
    
    @RepeatedTest(20)
    @Timeout(5)
    void processesEveryEventExactlyOnce() throws InterruptedException {
        ExchangeEngine engine = new ExchangeEngine(4);
        List<Integer> events = IntStream.rangeClosed(1, 10_000).boxed().toList();

        engine.processEvents(events);

        ExchangeStats stats = engine.getStats();
        assertEquals(10_000, stats.getProcessed());
        assertEquals(50_005_000L, stats.getTotal());
    }

    @RepeatedTest(50)
    void printsHowLongItTakes() throws InterruptedException {
        ExchangeEngine engine = new ExchangeEngine(1);
        List<Integer> events = IntStream.rangeClosed(1, 10_000).boxed().toList();

        long start = System.nanoTime();
        engine.processEvents(events);
        long diff = System.nanoTime() - start;

        System.out.println("Took " + diff / 1000 + " microseconds");
    }

    @RepeatedTest(50)
    void printsHowLongItTakesOptimizedAfterRepeatedRuns() throws InterruptedException {
        ExchangeEngine engine = new ExchangeEngine(1);
        List<Integer> events = IntStream.rangeClosed(1, 10_000).boxed().toList();

        long start = System.nanoTime();
        engine.processEvents(events);

        System.out.println("Took " + (System.nanoTime() - start) / 1000 + " microseconds");
    }
}
