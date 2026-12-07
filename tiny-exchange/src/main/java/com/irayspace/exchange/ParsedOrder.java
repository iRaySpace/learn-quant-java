package com.irayspace.exchange;

public record ParsedOrder(Side side, long qty, long priceTicks) {
}