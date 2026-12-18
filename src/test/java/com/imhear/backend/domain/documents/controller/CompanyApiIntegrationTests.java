package com.imhear.backend.domain.documents.controller;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.imhear.backend.domain.documents.DocumentPgFixture;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;

@EnabledIfEnvironmentVariable(named = "DOCUMENTS_INTEGRATION", matches = "true")
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CompanyApiIntegrationTests {
    private static final DocumentPgFixture FIXTURE = new DocumentPgFixture();

    @Autowired
    MockMvc mvc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("documents.store.enabled", () -> true);
        registry.add("documents.store.db-url", FIXTURE::readerUrl);
        registry.add("documents.store.db-user", FIXTURE::readerUser);
        registry.add("documents.store.db-password", FIXTURE::readerPassword);
    }

    @BeforeAll
    static void prepare() throws Exception {
        FIXTURE.start();
        try (var sql = FIXTURE.owner().createStatement()) {
            sql.execute(
                    """
    UPDATE dart_corporations SET name='삼성전자' WHERE stock_code='005930';
    INSERT INTO dart_corporations VALUES
      ('09990001','005930','Old Samsung','2020-01-01',now()),
      ('09990002','032830','삼성생명','2026-12-14',now()),
      ('09990003','000660','SK하이닉스','2026-12-14',now()),
      ('09990004','035420','NAVER','2026-12-14',now()),
      ('09990005',null,'삼성비상장','2026-12-14',now()),
      ('09990006','123456','기업_%!','2026-12-14',now()),
      ('09990007','989001','네이버모빌리티','2026-12-14',now()),
      ('09990008','989002','NAVER모빌리티','2026-12-14',now()),
      ('09990009','989003','엘지모빌리티','2026-12-14',now()),
      ('09990010','989004','LG모빌리티','2026-12-14',now()),
      ('09990011','989005','에스케이모빌리티','2026-12-14',now()),
      ('09990012','989006','SK모빌리티','2026-12-14',now());
    """);
        }
    }

    @AfterAll
    static void cleanup() throws Exception {
        FIXTURE.close();
    }

    @Test
    void partialNamesCodesUnicodeAndAliasesUseTheCatalog() throws Exception {
        mvc.perform(get("/api/v1/companies").param("query", "삼성").param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("items", hasSize(1)))
                .andExpect(jsonPath("hasMore").value(true));
        mvc.perform(get("/api/v1/companies").param("query", " 삼성 전자 "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("items", hasSize(1)))
                .andExpect(jsonPath("items[0].symbol").value("005930"))
                .andExpect(jsonPath("items[0].companyName").value("삼성전자"));
        mvc.perform(get("/api/v1/companies").param("query", "ｓｋ 하이닉스"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("items[0].symbol").value("000660"));
        mvc.perform(get("/api/v1/companies").param("query", "네이버"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("items[0].companyName").value("NAVER"));
        mvc.perform(get("/api/v1/companies").param("query", "0059"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("items", hasSize(1)));
    }

    @Test
    void unlistedAndOldNamesAreExcludedAndWildcardsAreLiteral() throws Exception {
        for (String query : new String[] {"Old Samsung", "삼성비상장", "' OR true --"}) {
            mvc.perform(get("/api/v1/companies").param("query", query))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("items", hasSize(0)));
        }
        for (String query : new String[] {"%", "_", "!"}) {
            mvc.perform(get("/api/v1/companies").param("query", query))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("items", hasSize(1)))
                    .andExpect(jsonPath("items[0].symbol").value("123456"));
        }
    }

    @Test
    void literalCompanyNamesRemainSearchableAlongsideAliases() throws Exception {
        for (String name : new String[] {"네이버모빌리티", "NAVER모빌리티", "엘지모빌리티", "LG모빌리티", "에스케이모빌리티", "SK모빌리티"}) {
            mvc.perform(get("/api/v1/companies").param("query", name))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("items", hasSize(2)))
                    .andExpect(jsonPath("items[0].companyName").value(name));
        }
    }

    @Test
    void companyErrorsAndSwaggerFollowTheSameDocumentContract() throws Exception {
        mvc.perform(get("/api/v1/companies"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("fieldErrors[0].field").value("query"));
        mvc.perform(get("/api/v1/companies").param("query", " "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("fieldErrors[0].field").value("query"));
        mvc.perform(
                        post("/api/v1/companies")
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.csrf())
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.user("mvc-contract"))
                                .param("query", "삼성"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("code").value("INVALID_REQUEST"));
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("paths['/api/v1/companies'].get").exists());
    }
}
