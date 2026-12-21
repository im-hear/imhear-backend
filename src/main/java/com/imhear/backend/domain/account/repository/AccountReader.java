package com.imhear.backend.domain.account.repository;

import com.imhear.backend.domain.account.dto.Balance;
import com.imhear.backend.domain.account.dto.Holding;
import com.imhear.backend.domain.account.dto.TradingLimits;
import java.util.List;

public interface AccountReader {
    Balance balance();

    List<Holding> holdings();

    TradingLimits limits(String symbol, boolean buy, String limitPrice);
}
