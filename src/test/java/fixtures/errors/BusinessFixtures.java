package fixtures.errors;

import com.imhear.backend.global.error.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.bind.annotation.*;

public final class BusinessFixtures {
    public enum MemberCode implements BusinessErrorCode {
        MEMBER_NOT_FOUND;

        public String code() {
            return name();
        }
    }

    public enum OrderCode implements BusinessErrorCode {
        ORDER_REJECTED;

        public String code() {
            return name();
        }
    }

    public record PublicError(String code, HttpStatusCode status, String detail, boolean retryable)
            implements ApiProblemType {}

    public static ApiProblemCatalog members() {
        return ApiProblemCatalog.of(
                new PublicError(MemberCode.MEMBER_NOT_FOUND.code(), HttpStatus.NOT_FOUND, "회원을 찾을 수 없어요.", false));
    }

    public static ApiProblemCatalog orders() {
        return ApiProblemCatalog.of(new PublicError(
                OrderCode.ORDER_REJECTED.code(), HttpStatus.UNPROCESSABLE_ENTITY, "주문 조건을 확인해 주세요.", false));
    }

    public static final class BusinessService {
        public void member() {
            throw new BusinessException(MemberCode.MEMBER_NOT_FOUND, new IllegalStateException("private-data"));
        }

        public void order() {
            throw new BusinessException(OrderCode.ORDER_REJECTED);
        }

        public void unknown() {
            throw new BusinessException(() -> "PRIVATE_REASON");
        }
    }

    @RestController
    public static class BusinessController {
        private final BusinessService service;

        public BusinessController(BusinessService service) {
            this.service = service;
        }

        @GetMapping("/contract/business/member")
        public void member() {
            service.member();
        }

        @GetMapping("/contract/business/order")
        public void order() {
            service.order();
        }

        @GetMapping("/contract/business/unknown")
        public void unknown() {
            service.unknown();
        }
    }
}
