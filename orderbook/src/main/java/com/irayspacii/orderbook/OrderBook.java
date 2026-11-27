package com.irayspacii.orderbook;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class OrderBook {

    private List<Order> bidOrders = new ArrayList<>();
    private List<Order> askOrders = new ArrayList<>();

    public void add(Order order) {
        String side = order.getSide();
        if (side.contentEquals("BID")) {
            this.addBidOrder(order);
        } else if (side.contentEquals("ASK")) {
            this.addAskOrder(order);
        } else {
            throw new RuntimeException("Unsupported side " + order.getSide());
        }
    }

    public BigDecimal getBestBid() {
        if (bidOrders.isEmpty()) {
            return null;
        }

        Order order = bidOrders.get(0);
        if (order == null) {
            return null;
        }

        return order.getPrice();
    }

    public BigDecimal getBestAsk() {
        if (askOrders.isEmpty()) {
            return null;
        }

        Order order = askOrders.get(0);
        if (order == null) {
            return null;
        }

        return order.getPrice();
    }

    private void addBidOrder(Order order) {
        if (matchOrder(order)) {
            return;
        }
        bidOrders.add(order);
        bidOrders.sort(Comparator.comparing(Order::getPrice).reversed());
    }

    private void addAskOrder(Order order) {
        if (matchOrder(order)) {
            return;
        }
        askOrders.add(order);
        askOrders.sort(Comparator.comparing(Order::getPrice));
    }

    private boolean matchOrder(Order order) {
        String side = order.getSide();
        if (side.contentEquals("BID")) {
            BigDecimal bestAsk = this.getBestAsk();
            if (bestAsk != null && order.getPrice().compareTo(bestAsk) >= 0) {
                askOrders.remove(0);
                return true;
            }
        } else if (side.contentEquals("ASK")) {
            BigDecimal bestBid = this.getBestBid();
            if (bestBid != null && order.getPrice().compareTo(bestBid) <= 0) {
                bidOrders.remove(0);
                return true;
            }
        }
        return false;
    }
}
