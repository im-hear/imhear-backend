package com.imhear.backend.domain.order.controller;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import java.util.HashMap;
import java.util.Set;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

@JsonDeserialize(using = DraftRequest.Decoder.class)
public record DraftRequest(
        @NotBlank @Schema(example = "005930") String symbol,
        @NotBlank @Schema(allowableValues = {"BUY", "SELL"}) String side,
        @NotBlank @Schema(allowableValues = {"LIMIT", "MARKET"}) String orderType,
        @Schema(description = "지정가일 때만 원 단위 정수 문자열", example = "70000") String limitPrice,
        @NotBlank @Schema(description = "주 단위 양의 정수 문자열", example = "1") String quantity) {

    // 이 요청에 한해서 숫자 자동 변환, 중복 키, 승인 플래그 등 정의되지 않은 입력을 거부한다.
    public static final class Decoder extends ValueDeserializer<DraftRequest> {
        private static final Set<String> FIELDS = Set.of("symbol", "side", "orderType", "limitPrice", "quantity");

        @Override
        public DraftRequest deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.currentToken() != JsonToken.START_OBJECT) {
                return context.reportInputMismatch(this, "Expected draft object");
            }
            var values = new HashMap<String, String>();
            while (parser.nextToken() != JsonToken.END_OBJECT) {
                if (parser.currentToken() != JsonToken.PROPERTY_NAME) {
                    return context.reportInputMismatch(this, "Expected draft field");
                }
                var field = parser.currentName();
                if (!FIELDS.contains(field) || values.containsKey(field)) {
                    return context.reportInputMismatch(this, "Unknown or repeated draft field");
                }
                var value = parser.nextToken();
                if (value == JsonToken.VALUE_NULL && field.equals("limitPrice")) {
                    values.put(field, null);
                } else if (value == JsonToken.VALUE_STRING) {
                    values.put(field, parser.getString());
                } else {
                    return context.reportInputMismatch(this, "Expected string draft field");
                }
            }
            return new DraftRequest(
                    values.get("symbol"),
                    values.get("side"),
                    values.get("orderType"),
                    values.get("limitPrice"),
                    values.get("quantity"));
        }
    }
}
