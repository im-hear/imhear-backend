package com.imhear.backend.domain.documents.controller;

import com.imhear.backend.domain.documents.dto.DocumentData;
import com.imhear.backend.domain.documents.service.DocumentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(path = "/api/v1", produces = "application/json")
@Tag(name = "뉴스·공시", description = "PostgreSQL에 수집한 종목별 뉴스 검색 결과와 DART 공시 목록")
@ApiResponses({
    @ApiResponse(
            responseCode = "400",
            description = "종목·페이지 크기·커서 오류",
            content =
                    @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = DocumentProblem.class))),
    @ApiResponse(
            responseCode = "503",
            description = "저장소 미설정·장애 또는 잘못된 저장 데이터",
            content =
                    @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = DocumentProblem.class))),
    @ApiResponse(
            responseCode = "500",
            description = "내부 처리 오류",
            content =
                    @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = DocumentProblem.class)))
})
class DocumentController {
    private final DocumentService service;

    DocumentController(DocumentService service) {
        this.service = service;
    }

    @GetMapping("/companies")
    @Operation(
            summary = "뉴스·공시 회사 검색",
            description =
                    "DART 기업 목록의 종목코드가 있는 기업을 이름 일부 또는 코드 접두어로 조회합니다. 공백·대소문자·일부 한글/영문 표기를 정규화하며 시장·거래 상태를 추측하지 않습니다.")
    ResponseEntity<DocumentData.Companies> companies(
            @Parameter(description = "회사명 또는 코드, 최대100자", example = "삼성") @RequestParam String query,
            @Parameter(description = "결과 수1~100") @RequestParam(defaultValue = "10") int limit) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.companies(query, limit));
    }

    @GetMapping("/news")
    @Operation(
            summary = "종목 뉴스 조회",
            description = "게시 시각·기사 ID 내림차순. summary는 요청 종목의 대표 검색 설명이며 AI 요약이나 기사 본문이 아닙니다. 빈 목록은200, DB 미연결은503입니다.")
    ResponseEntity<DocumentData.Page<DocumentData.News>> news(
            @Parameter(description = "6자리 KRX 종목 코드", example = "005930") @RequestParam String symbol,
            @Parameter(description = "페이지 크기1~100") @RequestParam(defaultValue = "20") int limit,
            @Parameter(description = "이전 응답의 nextCursor. 같은 API·종목에만 사용") @RequestParam(required = false)
                    String cursor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.news(symbol, limit, cursor));
    }

    @GetMapping("/disclosures")
    @Operation(summary = "종목 공시 조회", description = "DART 접수일·접수번호 내림차순. publishedDate는 날짜 정밀도이며 임의의 게시 시각을 생성하지 않습니다.")
    ResponseEntity<DocumentData.Page<DocumentData.Disclosure>> disclosures(
            @Parameter(description = "6자리 KRX 종목 코드", example = "005930") @RequestParam String symbol,
            @Parameter(description = "페이지 크기1~100") @RequestParam(defaultValue = "20") int limit,
            @Parameter(description = "이전 응답의 nextCursor. 같은 API·종목에만 사용") @RequestParam(required = false)
                    String cursor) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.disclosures(symbol, limit, cursor));
    }
}
