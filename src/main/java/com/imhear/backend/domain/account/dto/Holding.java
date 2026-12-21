package com.imhear.backend.domain.account.dto;

public record Holding(
        String symbol,
        String name,
        String quantity,
        String orderableQuantity,
        String averagePurchasePrice,
        String currentPrice,
        String evaluationAmount,
        String profitLoss,
        String profitLossRate) {}
