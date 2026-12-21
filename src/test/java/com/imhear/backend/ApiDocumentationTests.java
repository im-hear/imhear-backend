package com.imhear.backend;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ApiDocumentationTests {
    @Autowired
    MockMvc mvc;

    @Test
    void openApiDescribesMarketQueriesAndFailuresWithoutDatabase() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("info.title").value("ImHear Market API"))
                .andExpect(
                        jsonPath("paths['/api/v1/quotes/{symbol}'].get.summary").value("종목 현재가 조회"))
                .andExpect(jsonPath("paths['/api/v1/quotes/{symbol}'].get.responses['404']")
                        .exists())
                .andExpect(jsonPath("paths['/api/v1/quotes/{symbol}/snapshot'].get.responses['503']")
                        .exists())
                .andExpect(jsonPath("components.schemas.Quote.properties.changeRate")
                        .exists())
                .andExpect(jsonPath("components.schemas.Quote.properties.previousCloseDate")
                        .exists())
                .andExpect(jsonPath("components.schemas.Quote.properties.previousCloseStatus")
                        .exists())
                .andExpect(jsonPath("components.schemas.Quote.properties.orderKey.type")
                        .value(org.hamcrest.Matchers.containsInAnyOrder("string", "null")))
                .andExpect(jsonPath("components.schemas.Quote.properties.sourceEventId")
                        .exists())
                .andExpect(jsonPath("paths['/api/v1/bars/{symbol}'].get.responses['400']")
                        .exists())
                .andExpect(jsonPath("paths['/api/v1/bars/{symbol}'].get.responses['503']")
                        .exists());
    }

    @Test
    void swaggerUiAndConfigurationAreServed() throws Exception {
        mvc.perform(get("/swagger-ui.html"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", containsString("/swagger-ui/index.html")));
        mvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("swagger-ui")));
        mvc.perform(get("/v3/api-docs/swagger-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("url").value("/v3/api-docs"));
    }
}
