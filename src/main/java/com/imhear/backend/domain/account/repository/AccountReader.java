package com.imhear.backend.domain.account.repository;

import com.imhear.backend.domain.account.dto.Balance;
import com.imhear.backend.domain.account.dto.Holding;
import com.imhear.backend.domain.account.dto.PaperReceipt;
import com.imhear.backend.domain.account.dto.TradingLimits;
import java.time.Instant;
import java.util.List;

public interface AccountReader {
    Balance balance();

    List<Holding> holdings();

    TradingLimits limits(String symbol, boolean buy, String limitPrice);

    PaperReceipt submitPaper(String symbol, boolean buy, String limitPrice, String quantity, Instant expiresAt);
}
