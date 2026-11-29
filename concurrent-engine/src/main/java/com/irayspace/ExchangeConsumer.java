package com.irayspace;

import java.util.concurrent.BlockingQueue;

public class ExchangeConsumer implements Runnable {

    private ExchangeStats stats;
    private BlockingQueue<Integer> queue;

    public ExchangeConsumer(ExchangeStats stats, BlockingQueue<Integer> queue) {
        this.stats = stats;
        this.queue = queue;
    }

    @Override
    public void run() {
        Integer event = this.queue.poll();
        while (event != null) {
            this.stats.processEvent(event);
            event = this.queue.poll();
        }
    }
    
}
