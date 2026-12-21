package com.imhear.backend.domain.market.repository;

import com.imhear.backend.domain.market.exception.MarketFailure;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
public class NaverMarketClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int LIMIT = 65536;

    public JsonNode get(URI uri) {
        if (!"https".equals(uri.getScheme()) || !"polling.finance.naver.com".equals(uri.getRawAuthority()))
            throw new IllegalArgumentException("Unsupported market origin");
        try {
            var connection = (HttpURLConnection) uri.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(2000);
            connection.setReadTimeout(3000);
            try {
                if (connection.getResponseCode() != 200) throw MarketFailure.unavailable();
                try (var input = connection.getInputStream()) {
                    byte[] bytes = input.readNBytes(LIMIT + 1);
                    if (bytes.length > LIMIT) throw MarketFailure.unavailable();
                    return JSON.readTree(bytes);
                }
            } finally {
                connection.disconnect();
            }
        } catch (IOException | JacksonException e) {
            throw MarketFailure.unavailable(e);
        }
    }
}
