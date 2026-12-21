package com.imhear.backend.domain.account.config;

import static org.assertj.core.api.Assertions.*;

import com.imhear.backend.global.error.BusinessException;
import java.io.IOException;
import java.nio.file.*;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AccountConfigurationTests {
    private static final String MEMBER = "00000000-0000-4000-8000-000000000001";
    private static final String ROW =
            """
    {"memberId":"00000000-0000-4000-8000-000000000001","accountId":"00000000-0000-4000-8000-000000000002","accountNumber":"1111111111","appKey":"fixture","secretKey":"sample-secret"}
    """;
    private final AccountConfiguration config = new AccountConfiguration();

    @TempDir
    Path temp;

    @Test
    void disabledByDefault() {
        var service = config.accountService("", Clock.systemUTC());
        assertThatThrownBy(() -> service.accounts(MEMBER))
                .isInstanceOfSatisfying(
                        BusinessException.class, e -> assertThat(e.code()).isEqualTo("PAPER_ACCOUNT_DISABLED"));
    }

    @Test
    void validBindingNeedsNoNetworkForListing() throws IOException {
        var file = Files.writeString(temp.resolve("accounts.json"), "[" + ROW + "]");
        assertThat(config.accountService(file.toString(), Clock.systemUTC()).accounts(MEMBER))
                .hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"memberId", "accountId", "accountNumber", "appKey"})
    void preventsSharedCredentialsAndAmbiguousOwnership(String duplicate) throws IOException {
        var other = ROW.replace("0001\"", "0003\"")
                .replace("0002\"", "0004\"")
                .replace("1111111111", "2222222222")
                .replace("fixture", "other");
        String field =
                switch (duplicate) {
                    case "memberId" -> "0003";
                    case "accountId" -> "0004";
                    case "accountNumber" -> "2222222222";
                    default -> "other";
                };
        String original =
                switch (duplicate) {
                    case "memberId" -> "0001";
                    case "accountId" -> "0002";
                    case "accountNumber" -> "1111111111";
                    default -> "fixture";
                };
        rejects("[" + ROW + "," + other.replace(field + "\"", original + "\"") + "]");
    }

    @Test
    void malformedConfigFailsClosedWithoutPrintingSecrets() throws IOException {
        rejects("[]");
        rejects("[" + ROW.replace("1111111111", "11111111") + "]");
        rejects("[" + ROW.replace(MEMBER, "login-name") + "]");
        rejects("[" + ROW + "] trailing");
        rejects("[" + ROW.replace("sample-secret", "") + "]");
        rejects("[" + ROW.replace("sample-secret\"", "sample-secret\",\"appKey\":\"duplicate\"") + "]");
    }

    private void rejects(String data) throws IOException {
        var file = Files.writeString(temp.resolve("accounts.json"), data);
        assertThatThrownBy(() -> config.accountService(file.toString(), Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasNoCause()
                .hasMessageNotContaining("sample-secret");
    }
}
