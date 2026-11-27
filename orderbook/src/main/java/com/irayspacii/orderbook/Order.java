package com.irayspacii.orderbook;

import java.math.BigDecimal;

public class Order {

    private String side; // BID, ASK
    private BigDecimal price;

    public Order(String side, BigDecimal price) {
        this.side = side;
        this.price = price;
    }

    public String getSide() {
        return this.side;
    }

    public BigDecimal getPrice() {
        return this.price;
    }
}
