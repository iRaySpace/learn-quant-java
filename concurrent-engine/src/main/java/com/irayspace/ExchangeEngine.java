package com.irayspace;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

public class ExchangeEngine {

    private ExchangeStats stats;
    private BlockingQueue<Integer> queue;
    private List<Thread> consumers;

    private int consumersCapacity;

    public ExchangeEngine(int consumersCapacity) {
        this.stats = new ExchangeStats();
        this.consumers = new ArrayList<>(consumersCapacity);
        this.consumersCapacity = consumersCapacity;
    }

    public void processEvent(Integer event) throws InterruptedException {
        queue.put(event);
    }

    public void processEvents(List<Integer> events) throws InterruptedException {
        if (this.queue == null || this.queue.isEmpty()) {
            this.queue = new ArrayBlockingQueue<>(events.size());
        }

        for (int event : events) {
            processEvent(event);
        }

        // NOTE: Fill the queue first
        if (this.consumers.isEmpty()) {
            for (int idx = 0; idx < consumersCapacity; idx++) {
                ExchangeConsumer consumer = new ExchangeConsumer(this.stats, this.queue);
                Thread thread = new Thread(consumer);
                thread.start();
                this.consumers.add(thread);
            }
        }

        for (Thread consumer : consumers) {
            consumer.join();
        }
    }

    public ExchangeStats getStats() {
        return this.stats;
    }

}
