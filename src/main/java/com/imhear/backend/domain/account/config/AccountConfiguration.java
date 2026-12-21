package com.imhear.backend.domain.account.config;

import com.imhear.backend.domain.account.repository.KiwoomAccountClient;
import com.imhear.backend.domain.account.service.AccountService;
import com.imhear.backend.domain.account.service.AccountService.Connection;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
class AccountConfiguration {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    @Bean
    AccountService accountService(@Value("${kiwoom.accounts.file:}") String file, Clock clock) {
        if (file.isBlank()) return new AccountService(List.of(), clock);
        try (var input = Files.newInputStream(Path.of(file))) {
            var bytes = input.readNBytes(65537);
            if (bytes.length > 65536) throw invalid();
            return new AccountService(bindings(JSON.readTree(bytes)), clock);
        } catch (IOException | JacksonException e) {
            // 파싱 예외의 메시지에는 키와 계좌번호가 들어갈 수 있다.
            throw invalid();
        }
    }

    private static List<Connection> bindings(JsonNode rows) {
        if (rows == null || !rows.isArray() || rows.isEmpty()) throw invalid();
        var accounts = new ArrayList<Connection>();
        var numbers = new HashSet<String>();
        var keys = new HashSet<String>();
        for (var row : rows) {
            if (!row.isObject() || row.size() != 5) throw invalid();
            var memberId = uuid(row, "memberId");
            var accountId = uuid(row, "accountId");
            var number = field(row, "accountNumber");
            var key = field(row, "appKey");
            var secret = field(row, "secretKey");
            if (memberId.equals(accountId) || !numbers.add(number) || !keys.add(key)) throw invalid();
            accounts.add(new Connection(memberId, accountId, new KiwoomAccountClient(key, secret, number)));
        }
        return accounts;
    }

    private static String field(JsonNode row, String name) {
        if (!row.path(name).isString()) throw invalid();
        String value = row.get(name).asString();
        if (!value.matches("[!-~]{1,512}")) throw invalid();
        return value;
    }

    private static String uuid(JsonNode row, String name) {
        var id = field(row, name);
        if (!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) throw invalid();
        return id;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid Kiwoom paper account bindings");
    }
}
