package com.imhear.backend.domain.account.repository;

import com.imhear.backend.domain.account.dto.Balance;
import com.imhear.backend.domain.account.dto.Holding;
import java.util.List;

public interface AccountReader {
    Balance balance();

    List<Holding> holdings();
}
