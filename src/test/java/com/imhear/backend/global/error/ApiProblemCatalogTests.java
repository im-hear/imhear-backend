package com.imhear.backend.global.error;

import static org.assertj.core.api.Assertions.*;

import fixtures.errors.BusinessFixtures.PublicError;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;

class ApiProblemCatalogTests {
    @Test
    void duplicateCodesAcrossDomainsAndCommonCodesFailBeforeServingRequests() {
        var one = ApiProblemCatalog.of(new PublicError("EXAMPLE_REJECTED", HttpStatus.CONFLICT, "확인해 주세요.", false));
        assertThatThrownBy(() -> new GlobalExceptionHandler(List.of(one, one)))
                .isInstanceOf(IllegalArgumentException.class);
        var reserved = ApiProblemCatalog.of(ApiErrorCode.INTERNAL_ERROR);
        assertThatThrownBy(() -> new GlobalExceptionHandler(List.of(reserved)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void malformedApiMetadataCannotCreateSuccessOrUnsafeErrorResponses() {
        for (var error : List.of(
                new PublicError("private code", HttpStatus.BAD_REQUEST, "안내", false),
                new PublicError("EXAMPLE_REJECTED", HttpStatus.OK, "안내", false),
                new PublicError("EXAMPLE_REJECTED", HttpStatus.BAD_REQUEST, "", false))) {
            assertThatThrownBy(() -> new GlobalExceptionHandler(List.of(ApiProblemCatalog.of(error))))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new BusinessException(() -> "private code"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void catalogSnapshotsMutableMappingsAtRegistration() throws Exception {
        var mapping = new MutableMapping();
        var handler = new GlobalExceptionHandler(List.of(ApiProblemCatalog.of(mapping)));
        mapping.status = HttpStatus.OK;
        mapping.code = "MUTATED_REASON";
        mapping.detail = "private-data";
        var request = new org.springframework.web.context.request.ServletWebRequest(
                new org.springframework.mock.web.MockHttpServletRequest(),
                new org.springframework.mock.web.MockHttpServletResponse());
        var response = handler.business(new BusinessException(() -> "EXAMPLE_REJECTED"), request);
        var body = (ProblemDetail) response.getBody();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(body.getDetail()).isEqualTo("다시 확인해 주세요.");
        assertThat(body.getProperties()).containsEntry("code", "EXAMPLE_REJECTED");
    }

    private static class MutableMapping implements ApiProblemType {
        String code = "EXAMPLE_REJECTED";
        HttpStatus status = HttpStatus.CONFLICT;
        String detail = "다시 확인해 주세요.";

        public String code() {
            return code;
        }

        public HttpStatusCode status() {
            return status;
        }

        public String detail() {
            return detail;
        }

        public boolean retryable() {
            return false;
        }
    }
}
