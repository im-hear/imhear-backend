package com.imhear.backend.global.error;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import fixtures.errors.ValidationFixtures.ValidationController;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

@SpringBootTest
@AutoConfigureMockMvc
@Import(ValidationApiTests.FixtureConfiguration.class)
class ValidationApiTests {
    @Autowired
    MockMvc mvc;

    @Autowired
    ValidationController controller;

    @BeforeEach
    void reset() {
        controller.calls.set(0);
    }

    @Test
    void validInputReachesController() throws Exception {
        mvc.perform(
                        post("/contract/validation/body")
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.user("mvc-contract"))
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"valid\",\"quantity\":1}"))
                .andExpect(status().isOk());
        assertThat(controller.calls.get()).isEqualTo(1);
    }

    @Test
    void bodyValidationProvidesSafeFieldGuidanceBeforeController() throws Exception {
        var result = mvc.perform(
                        post("/contract/validation/body")
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.user("mvc-contract"))
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"\",\"quantity\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'name')].code").value("REQUIRED"))
                .andExpect(
                        jsonPath("$.fieldErrors[?(@.field == 'quantity')].code").value("OUT_OF_RANGE"))
                .andReturn();
        assertThat(result.getResolvedException()).isInstanceOf(MethodArgumentNotValidException.class);
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("필수 항목을 입력해 주세요.", "입력 범위를 확인해 주세요.")
                .doesNotContain("private-message", "rejectedValue");
        assertThat(controller.calls.get()).isZero();
    }

    @Test
    void nativeMethodInputValidationRemains400() throws Exception {
        var result = mvc.perform(
                        get("/contract/validation/parameter?limit=0")
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.user("mvc-contract")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("limit"))
                .andExpect(jsonPath("$.fieldErrors[0].code").value("OUT_OF_RANGE"))
                .andReturn();
        assertThat(result.getResolvedException()).isInstanceOf(HandlerMethodValidationException.class);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("private-message");
        assertThat(controller.calls.get()).isZero();
    }

    @Test
    void invalidReturnValueIsAnInternalErrorNotAnInputMistake() throws Exception {
        var result = mvc.perform(
                        get("/contract/validation/return")
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.user("mvc-contract")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.fieldErrors").doesNotExist())
                .andReturn();
        assertThat(result.getResolvedException()).isInstanceOf(HandlerMethodValidationException.class);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("private-message");
    }

    @Test
    void mapKeysAndRejectedValuesAreNotReflectedAndErrorsAreBounded() throws Exception {
        String children = String.join(",", Collections.nCopies(30, "{\"label\":\"\"}"));
        var response = mvc.perform(
                        post("/contract/validation/nested")
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.user("mvc-contract"))
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"entries\":{\"private-map-key\":{\"label\":\"\"}},\"children\":[" + children
                                        + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.length()").value(20))
                .andReturn()
                .getResponse();
        assertThat(response.getContentAsString()).doesNotContain("private-map-key", "private-message", "rejectedValue");
        assertThat(controller.calls.get()).isZero();
    }

    @Test
    void parameterGuidanceUsesThePublicAlias() throws Exception {
        mvc.perform(
                        get("/contract/validation/alias?count=0")
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.user("mvc-contract")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("count"));
        assertThat(controller.calls.get()).isZero();
    }

    @Test
    void nestedMapErrorsUseOnlyTheDeclaredRoot() throws Exception {
        var response = mvc.perform(
                        post("/contract/validation/nested")
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.user("mvc-contract"))
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"entries\":{\"private-map-key\":{\"label\":\"\"}},\"children\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("entries"))
                .andReturn()
                .getResponse();
        assertThat(response.getContentAsString()).doesNotContain("private-map-key", "private-message");
    }

    @Test
    void malformedJsonDoesNotExposeItsContent() throws Exception {
        var response = mvc.perform(
                        post("/contract/validation/body")
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.user("mvc-contract"))
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"private-input\",\"quantity\":\"private-input\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andReturn()
                .getResponse();
        assertThat(response.getContentAsString()).doesNotContain("private-input");
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixtureConfiguration {
        @Bean
        ValidationController validationController() {
            return new ValidationController();
        }
    }
}
