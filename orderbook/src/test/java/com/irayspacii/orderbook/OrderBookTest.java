package com.irayspacii.orderbook;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

public class OrderBookTest {

    @Test
    void emptyBookHasNoBestBidAndNoBestAsk() {
        OrderBook book = new OrderBook();
        assertEquals(null, book.getBestBid());
        assertEquals(null, book.getBestAsk());
    }

    @Test
    void singleBidIsTheBestBid() {
        OrderBook book = new OrderBook();
        book.add(new Order("BID", new BigDecimal("100")));
        assertEquals(new BigDecimal("100"), book.getBestBid());
    }

    @Test
    void bestBidIsTheHighestBidPrice() {
        OrderBook book = new OrderBook();
        book.add(new Order("BID", new BigDecimal("100")));
        book.add(new Order("BID", new BigDecimal("102")));
        book.add(new Order("BID", new BigDecimal("101")));
        assertEquals(new BigDecimal("102"), book.getBestBid());
    }

    @Test
    void bestAskIsTheLowestAskPrice() {
        OrderBook book = new OrderBook();
        book.add(new Order("ASK", new BigDecimal("101")));
        book.add(new Order("ASK", new BigDecimal("100")));
        book.add(new Order("ASK", new BigDecimal("102")));
        assertEquals(new BigDecimal("100"), book.getBestAsk());
    }

    @Test
    void bidBelowAskDoesNotTrade() {
        OrderBook book = new OrderBook();
        book.add(new Order("ASK", new BigDecimal("101")));
        book.add(new Order("BID", new BigDecimal("100")));
        assertEquals(new BigDecimal("100"), book.getBestBid());
        assertEquals(new BigDecimal("101"), book.getBestAsk());
    }

    @Test
    void bidAtAskDoesTrade() {
        OrderBook book = new OrderBook();
        book.add(new Order("ASK", new BigDecimal("101")));
        book.add(new Order("BID", new BigDecimal("101")));
        assertEquals(null, book.getBestBid());
        assertEquals(null, book.getBestAsk());
    }

    @Test
    void bidAboveAskDoesTrade() {
        OrderBook book = new OrderBook();
        book.add(new Order("ASK", new BigDecimal("101")));
        book.add(new Order("BID", new BigDecimal("102")));
        assertEquals(null, book.getBestBid());
        assertEquals(null, book.getBestAsk());
    }

    @Test
    void askAtBidDoesTrade() {
        OrderBook book = new OrderBook();
        book.add(new Order("BID", new BigDecimal("100")));
        book.add(new Order("ASK", new BigDecimal("100")));
        assertEquals(null, book.getBestAsk());
        assertEquals(null, book.getBestBid());
    }

    @Test
    void askBelowBidDoesTrade() {
        OrderBook book = new OrderBook();
        book.add(new Order("BID", new BigDecimal("100")));
        book.add(new Order("ASK", new BigDecimal("99")));
        assertEquals(null, book.getBestAsk());
        assertEquals(null, book.getBestBid());
    }

    @Test
    void askAboveBidDoesNotTrade() {
        OrderBook book = new OrderBook();
        book.add(new Order("BID", new BigDecimal("100")));
        book.add(new Order("ASK", new BigDecimal("101")));
        assertEquals(new BigDecimal("100"), book.getBestBid());
        assertEquals(new BigDecimal("101"), book.getBestAsk());
    }

    @Test
    void incomingAskTradesWithHighestBid() {
        OrderBook book = new OrderBook();
        book.add(new Order("BID", new BigDecimal("100")));
        book.add(new Order("BID", new BigDecimal("99")));
        book.add(new Order("ASK", new BigDecimal("99")));
        assertEquals(new BigDecimal("99"), book.getBestBid());
        assertEquals(null, book.getBestAsk());
    }

    @Test 
    void incomingBidTradesWithLowestAsk() {
        OrderBook book = new OrderBook();
        book.add(new Order("ASK", new BigDecimal("102")));
        book.add(new Order("ASK", new BigDecimal("103")));
        book.add(new Order("BID", new BigDecimal("103")));
        assertEquals(new BigDecimal("103"), book.getBestAsk());
        assertEquals(null, book.getBestBid());
    }

}
