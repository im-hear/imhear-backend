package com.imhear.backend.global.error;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import fixtures.errors.BusinessFixtures;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(BusinessExceptionApiTests.FixtureConfiguration.class)
class BusinessExceptionApiTests {
    @Autowired
    MockMvc mvc;

    @Test
    void twoDomainsReachOneGlobalHandlerWithoutDomainAdvice() throws Exception {
        var member = mvc.perform(
                        get("/contract/business/member")
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.user("mvc-contract")))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"))
                .andExpect(jsonPath("$.retryable").value(false))
                .andReturn()
                .getResponse();
        assertThat(member.getContentAsString(StandardCharsets.UTF_8))
                .contains("회원을 찾을 수 없어요.")
                .contains("urn:uuid:" + member.getHeader("X-Trace-Id"))
                .doesNotContain("private-data");
        mvc.perform(
                        get("/contract/business/order")
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.user("mvc-contract")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ORDER_REJECTED"));
    }

    @Test
    void anUnregisteredBusinessReasonFailsClosed() throws Exception {
        var response = mvc.perform(
                        get("/contract/business/unknown")
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.user("mvc-contract")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.retryable").value(false))
                .andReturn()
                .getResponse();
        assertThat(response.getContentAsString()).doesNotContain("PRIVATE_REASON", "private-data");
    }

    @Test
    void domainFailurePreservesCauseWithoutEmbeddingItsMessage() {
        var cause = new IllegalStateException("private-data");
        var error = new BusinessException(BusinessFixtures.MemberCode.MEMBER_NOT_FOUND, cause);
        assertThat(error.getCause()).isSameAs(cause);
        assertThat(error.code()).isEqualTo("MEMBER_NOT_FOUND");
        assertThat(error.getMessage()).doesNotContain("private-data");
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixtureConfiguration {
        @Bean
        ApiProblemCatalog memberProblems() {
            return BusinessFixtures.members();
        }

        @Bean
        ApiProblemCatalog orderProblems() {
            return BusinessFixtures.orders();
        }

        @Bean
        BusinessFixtures.BusinessController businessController() {
            return new BusinessFixtures.BusinessController(new BusinessFixtures.BusinessService());
        }
    }
}
