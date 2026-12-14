package com.imhear.backend.global.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {
    @Bean
    OpenAPI marketOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("ImHear Market API")
                        .version("v1")
                        .description("수집 파이프라인의 현재가·분봉 읽기 API. 가격은 원화 문자열이며 시각은 UTC/오프셋을 포함합니다. "
                                + "freshness는 표시 정책이며 주문 허가가 아닙니다. DB 미연결은 503, 수신 시세 없음은 404를 반환합니다."));
    }
}
