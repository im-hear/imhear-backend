package fixtures.errors;

import com.imhear.backend.domain.market.exception.MarketErrorCode;
import com.imhear.backend.global.error.BusinessException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

public final class MarketDefinitionFixtures {
    @RestController
    public static class FailureController {
        public MarketErrorCode reason;

        @GetMapping("/contract/market-definition")
        public void failure() {
            throw new BusinessException(reason);
        }
    }
}
