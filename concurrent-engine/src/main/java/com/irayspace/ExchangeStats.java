package com.irayspace;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class ExchangeStats {

    private AtomicInteger processed = new AtomicInteger(0);
    private AtomicLong total = new AtomicLong(0L);

    public void processEvent(Integer event) {
        this.processed.incrementAndGet();
        this.total.addAndGet(event);
    }

    public int getProcessed() {
        return this.processed.get();
    }

    public long getTotal() {
        return this.total.get();
    }

}
