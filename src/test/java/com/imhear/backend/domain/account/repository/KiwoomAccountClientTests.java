package com.imhear.backend.domain.account.repository;

import static com.imhear.backend.domain.account.exception.AccountError.*;
import static org.assertj.core.api.Assertions.*;

import com.imhear.backend.domain.account.dto.PaperOrderRow;
import com.imhear.backend.domain.account.dto.PaperReceipt;
import com.imhear.backend.domain.account.dto.TradingLimits;
import com.imhear.backend.domain.account.exception.AccountError;
import com.imhear.backend.global.error.BusinessException;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Flow;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class KiwoomAccountClientTests {
    private static final String ACCOUNT = "0000000001";
    private static final String FIRST =
            """
            {"stk_cd":"A005930","stk_nm":"예시","rmnd_qty":"00002","trde_able_qty":"00001",
             "pur_pric":"060000.5000","cur_prc":"-000061000","evlt_amt":"122000",
             "evltv_prft":"-0001999","prft_rt":"-1.66"}
            """;
    private static final LocalDate ORDER_DATE = LocalDate.of(2026, 12, 21);
    private static final String BUY =
            """
            {"ord_dt":"20261221","dmst_stex_tp":"KRX","ord_no":"0000050","stk_cd":"A069500","io_tp_nm":"현금매수","ord_qty":"0000000005",
             "ord_uv":"0000060000","cntr_qty":"0000000002","ord_remnq":"0000000003"}
            """;
    private static final String SELL =
            """
            {"ord_no":"0000051","stk_cd":"A005930","io_tp_nm":"현금매도","ord_qty":"0000000001",
             "ord_uv":"0000000000","cntr_qty":"0000000001","ord_remnq":"0000000000"}
            """;
    private String firstOrders = orderPage(BUY);
    private String secondOrders = orderPage(SELL);
    private Consumer<Headers> historyHeaders = headers -> {};
    private int secondPageStatus = 200;
    private final List<String> calls = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private KiwoomAccountClient client;
    private String actual = ACCOUNT;
    private String cash = "+009007199254740993";
    private String firstRow = FIRST;
    private String secondRow = FIRST.replace("A005930", "000660");
    private String next = "cursor";
    private boolean loop;
    private int status = 200;
    private String tokenError;
    private String stock =
            """
            {"return_code":0,"stk_cd":"005930","cur_prc":"-00061000","upl_pric":"+0078000","lst_pric":"-0042000"}
            """;
    private String available =
            """
            {"return_code":0,"profa_100ord_alow_amt":"000500000","min_ord_alow_amt":"00490000",
             "ord_alowa":"00480000","profa_100ord_alowq":"000008","min_ord_alowq":"000007"}
            """;
    private String unitPrice = "60000";
    private String orderResponse = "{\"return_code\":0,\"ord_no\":\"0000421\"}";
    private volatile String orderBody;
    private int orderStatus = 200;
    private String responseApiId;
    private boolean dropOrderResponse;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        client = new KiwoomAccountClient(
                "test-key",
                "test-secret",
                ACCOUNT,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static String orderPage(String rows) {
        return "{\"return_code\":0,\"acnt_ord_cntr_prps_dtl\":[" + rows + "]}";
    }

    @Test
    void readsBothKrxOrderPagesAfterAccountVerificationAndPreservesOrderNumbers() {
        assertThat(client.orders(ORDER_DATE))
                .containsExactly(
                        new PaperOrderRow("0000050", "069500", "BUY", 5, 60000, 2, 3),
                        new PaperOrderRow("0000051", "005930", "SELL", 1, 0, 1, 0));
        assertThat(calls).containsExactly("token", "ka00001", "kt00007", "kt00007");
    }

    @Test
    void keepsSplitFillRowsWithTheSameOrderNumberForReconciliation() {
        secondOrders = orderPage(BUY.replace("0000000002", "0000000001").replace("0000000003", "0000000002"));
        assertThat(client.orders(ORDER_DATE))
                .containsExactly(
                        new PaperOrderRow("0000050", "069500", "BUY", 5, 60000, 2, 3),
                        new PaperOrderRow("0000050", "069500", "BUY", 5, 60000, 1, 2));
    }

    @Test
    void preservesIdenticalSplitRowsAndAcceptsPositiveSignsWithinTenCharacters() {
        secondOrders = orderPage(BUY.replace("0000060000", "+000060000"));
        var row = new PaperOrderRow("0000050", "069500", "BUY", 5, 60000, 2, 3);
        assertThat(client.orders(ORDER_DATE)).containsExactly(row, row);
    }

    @ParameterizedTest
    @CsvSource({"A069500,A005930", "현금매수,현금매도", "0000000005,0000000006", "0000060000,0000061000"})
    void conflictingTermsForSameOrderNumberInvalidateAllPages(String oldValue, String newValue) {
        secondOrders = orderPage(BUY.replace(oldValue, newValue));
        rejects(() -> client.orders(ORDER_DATE), INVALID_RESPONSE);
        assertThat(calls).containsExactly("token", "ka00001", "kt00007", "kt00007");
    }

    @Test
    void permitsSinglePageWhenBothOptionalHeadersAreAbsent() {
        next = null;
        historyHeaders = headers -> headers.remove("cont-yn");
        assertThat(client.orders(ORDER_DATE)).hasSize(1);
        assertThat(calls).containsExactly("token", "ka00001", "kt00007");
    }

    @ParameterizedTest
    @ValueSource(strings = {"api-id", "cont-yn", "next-key"})
    void rejectsMissingHeadersOnContinuingPage(String name) {
        historyHeaders = headers -> headers.remove(name);
        rejects(() -> client.orders(ORDER_DATE), INVALID_RESPONSE);
        assertThat(calls).containsExactly("token", "ka00001", "kt00007");
    }

    @ParameterizedTest
    @ValueSource(strings = {"api-id", "cont-yn", "next-key"})
    void rejectsDuplicateHistoryHeaders(String name) {
        historyHeaders = headers -> headers.add(name, headers.getFirst(name));
        rejects(() -> client.orders(ORDER_DATE), INVALID_RESPONSE);
        assertThat(calls).containsExactly("token", "ka00001", "kt00007");
    }

    @ParameterizedTest
    @ValueSource(strings = {"N", "X"})
    void rejectsContradictoryCursorFlag(String flag) {
        historyHeaders = headers -> headers.set("cont-yn", flag);
        rejects(() -> client.orders(ORDER_DATE), INVALID_RESPONSE);
        assertThat(calls).containsExactly("token", "ka00001", "kt00007");
    }

    @Test
    void secondPageHttpFailureDoesNotPublishPartialHistoryOrRetry() {
        secondPageStatus = 503;
        rejects(() -> client.orders(ORDER_DATE), PROVIDER_UNAVAILABLE);
        assertThat(calls).containsExactly("token", "ka00001", "kt00007", "kt00007");
    }

    @Test
    void secondPageBusinessFailureDoesNotBecomeAnEmptyResult() {
        secondOrders = "{\"return_code\":1,\"return_msg\":\"private-details\",\"acnt_ord_cntr_prps_dtl\":[]}";
        rejects(() -> client.orders(ORDER_DATE), PROVIDER_UNAVAILABLE);
        assertThat(calls).containsExactly("token", "ka00001", "kt00007", "kt00007");
    }

    @Test
    void recognizesExplicitlyEmptyOrderList() {
        firstOrders = orderPage("");
        next = null;
        assertThat(client.orders(ORDER_DATE)).isEmpty();
        assertThat(calls).containsExactly("token", "ka00001", "kt00007");
    }

    @Test
    void mismatchedAccountCannotReadOrders() {
        actual = "0000000002";
        rejects(() -> client.orders(ORDER_DATE), ACCOUNT_MISMATCH);
        assertThat(calls).containsExactly("token", "ka00001");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"return_code\":0}",
                "{\"return_code\":0,\"acnt_ord_cntr_prps_dtl\":null}",
                "{\"return_code\":0,\"acnt_ord_cntr_prps_dtl\":{}}",
                "{\"return_code\":0,\"acnt_ord_cntr_prps_dtl\":[{}]}"
            })
    void invalidSecondPageNeverReturnsPartialOrderHistory(String response) {
        secondOrders = response;
        rejects(() -> client.orders(ORDER_DATE), INVALID_RESPONSE);
        assertThat(calls).containsExactly("token", "ka00001", "kt00007", "kt00007");
    }

    @ParameterizedTest
    @CsvSource({
        "20261221,20261220",
        "KRX,NXT",
        "0000050,0000000",
        "0000050,000000X",
        "0000050,000050",
        "A069500,A0695000",
        "현금매수,무효",
        "0000000005,0000000000",
        "0000060000,-60000",
        "0000060000,+0000060000",
        "0000000002,1.5",
        "0000000003,0000000004"
    })
    void invalidOrderTermsOrInconsistentFillCountsAreRejected(String field, String invalid) {
        firstOrders = orderPage(BUY.replace(field, invalid));
        next = null;
        rejects(() -> client.orders(ORDER_DATE), INVALID_RESPONSE);
    }

    @Test
    void rejectsOrderHistoryWithoutContinuationKey() {
        next = "";
        rejects(() -> client.orders(ORDER_DATE), INVALID_RESPONSE);
        assertThat(calls).containsExactly("token", "ka00001", "kt00007");
    }

    @Test
    void stopsBeforeRequestingTheSameOrderPageTwice() {
        loop = true;
        rejects(() -> client.orders(ORDER_DATE), INVALID_RESPONSE);
        assertThat(calls).containsExactly("token", "ka00001", "kt00007", "kt00007");
    }

    @Test
    void rejectsHistoryResponseForDifferentApi() {
        responseApiId = "kt00018";
        next = null;
        rejects(() -> client.orders(ORDER_DATE), INVALID_RESPONSE);
    }

    @Test
    void limitBuyChecksCashBeforeSingleKrxSubmission() {
        assertThat(client.submitPaper("005930", true, "60000", "7", Instant.MAX))
                .isEqualTo(new PaperReceipt("ACCEPTED", "0000421"));
        assertThat(calls).containsExactly("token", "ka00001", "ka10001", "kt00011", "kt10000");
        assertThat(orderBody)
                .contains(
                        "\"dmst_stex_tp\":\"KRX\"",
                        "\"stk_cd\":\"005930\"",
                        "\"ord_qty\":\"7\"",
                        "\"ord_uv\":\"60000\"",
                        "\"trde_tp\":\"0\"",
                        "\"cond_uv\":\"\"");
    }

    @Test
    void marketSellUsesTradableSharesAndNeverInfersRejectionFromFreeText() {
        orderResponse = "{\"return_code\":1,\"return_msg\":\"private-details\"}";
        assertThat(client.submitPaper("005930", false, null, "1", Instant.MAX))
                .isEqualTo(new PaperReceipt("UNKNOWN", null));
        assertThat(calls).containsExactly("token", "ka00001", "ka10001", "kt00018", "kt00018", "kt10001");
        assertThat(orderBody).contains("\"ord_qty\":\"1\"", "\"ord_uv\":\"\"", "\"trde_tp\":\"3\"");
    }

    @Test
    void invalidTermsExpiryAndAccountMismatchPreventDispatch() {
        rejects(() -> client.submitPaper("005930", true, null, "0", Instant.MAX), INVALID_ORDER);
        rejects(() -> client.submitPaper("005930", true, null, "1", Instant.EPOCH), EXPIRED);
        assertThat(calls).isEmpty();
        actual = "0000000002";
        rejects(() -> client.submitPaper("005930", true, null, "1", Instant.MAX), ACCOUNT_MISMATCH);
        assertThat(calls).containsExactly("token", "ka00001");
    }

    @Test
    void rechecksReducedCashAndSellableQuantityWithoutDispatch() {
        client.limits("005930", true, "60000");
        available = available.replace("00480000", "00419999");
        rejects(() -> client.submitPaper("005930", true, "60000", "7", Instant.MAX), CAPACITY_EXCEEDED);
        rejects(() -> client.submitPaper("005930", false, null, "2", Instant.MAX), CAPACITY_EXCEEDED);
        assertThat(calls)
                .containsExactly(
                        "token", "ka00001", "ka10001", "kt00011", "ka00001", "ka10001", "kt00011", "ka00001", "ka10001",
                        "kt00018", "kt00018");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "private-details",
                "{\"return_code\":0}",
                "{\"return_code\":0,\"ord_no\":\"00000\"}",
                "{\"return_code\":0,\"ord_no\":\"42\",\"dmst_stex_tp\":\"NXT\"}",
                "{\"return_code\":1}",
                "{\"return_code\":1,\"return_msg\":\"  \"}",
                "{\"return_code\":1,\"return_msg\":\"주문 처리 중\"}",
                "{\"return_code\":1,\"return_msg\":\"Gateway Time Out\"}",
                "{\"return_code\":1,\"return_msg\":\"응답 시간 초과\"}",
                "{\"return_code\":1,\"ord_no\":\"42\"}",
                "{\"return_code\":1,\"return_code\":0,\"ord_no\":\"42\"}"
            })
    void ambiguousReceiptDoesNotRetry(String value) {
        orderResponse = value;
        assertThat(client.submitPaper("005930", true, "60000", "1", Instant.MAX))
                .isEqualTo(new PaperReceipt("UNKNOWN", null));
        assertThat(calls).containsExactly("token", "ka00001", "ka10001", "kt00011", "kt10000");
    }

    @Test
    void bodyCannotBeReplayedByAnInternalHttpRetry() {
        var bytes = "order".getBytes(StandardCharsets.UTF_8);
        var body = KiwoomAccountClient.orderBody(bytes, Instant.MAX);
        assertThat(body.contentLength()).isEqualTo(bytes.length);
        var first = new BodyProbe();
        body.subscribe(first);
        assertThat(first.size).isEqualTo(bytes.length);
        assertThat(first.failed).isFalse();
        var retry = new BodyProbe();
        body.subscribe(retry);
        assertThat(retry.size).isZero();
        assertThat(retry.failed).isTrue();
        var expired = new BodyProbe();
        KiwoomAccountClient.orderBody(bytes, Instant.EPOCH).subscribe(expired);
        assertThat(expired.size).isZero();
        assertThat(expired.failed).isTrue();
    }

    private static class BodyProbe implements Flow.Subscriber<ByteBuffer> {
        private int size;
        private boolean failed;

        public void onSubscribe(Flow.Subscription subscription) {
            subscription.request(Long.MAX_VALUE);
        }

        public void onNext(ByteBuffer data) {
            size += data.remaining();
        }

        public void onError(Throwable error) {
            failed = true;
        }

        public void onComplete() {}
    }

    @Test
    void serverDropsConnectionAfterReadingCompleteOrder() {
        dropOrderResponse = true;
        assertThat(client.submitPaper("005930", true, "60000", "1", Instant.MAX))
                .isEqualTo(new PaperReceipt("UNKNOWN", null));
        assertThat(orderBody).contains("\"ord_qty\":\"1\"", "\"ord_uv\":\"60000\"");
        assertThat(calls).containsExactly("token", "ka00001", "ka10001", "kt00011", "kt10000");
    }

    @ParameterizedTest
    @ValueSource(strings = {"kt10001", ""})
    void missingOrMismatchedResponseIdCannotConfirmSubmission(String value) {
        responseApiId = value;
        assertThat(client.submitPaper("005930", true, "60000", "1", Instant.MAX))
                .isEqualTo(new PaperReceipt("UNKNOWN", null));
        assertThat(calls).containsExactly("token", "ka00001", "ka10001", "kt00011", "kt10000");
    }

    @Test
    void httpFailureAfterDispatchDoesNotRetry() {
        orderStatus = 503;
        assertThat(client.submitPaper("005930", true, "60000", "1", Instant.MAX))
                .isEqualTo(new PaperReceipt("UNKNOWN", null));
        assertThat(calls).containsExactly("token", "ka00001", "ka10001", "kt00011", "kt10000");
    }

    @Test
    void limitBuyCombinesProviderCashAndQuantityCaps() {
        assertThat(client.limits("005930", true, "60000")).isEqualTo(new TradingLimits("60000", "480000", "7"));
        assertThat(calls).containsExactly("token", "ka00001", "ka10001", "kt00011");
    }

    @Test
    void marketBuyUsesUpperPriceForCapacityAndCurrentPriceForEstimate() {
        unitPrice = "78000";
        assertThat(client.limits("005930", true, null)).isEqualTo(new TradingLimits("61000", "480000", "6"));
    }

    @Test
    void sellUsesOnlyTradableQuantityEvenOnSubsequentPages() {
        stock = stock.replace("005930", "000660");
        assertThat(client.limits("000660", false, null)).isEqualTo(new TradingLimits("61000", "61000", "1"));
        assertThat(calls).containsExactly("token", "ka00001", "ka10001", "kt00018", "kt00018");
    }

    @Test
    void sellIsZeroOnlyAfterReadingAllHoldings() {
        firstRow = FIRST.replace("A005930", "035420");
        assertThat(client.limits("005930", false, "60000")).isEqualTo(new TradingLimits("60000", "0", "0"));
        secondRow = "{}";
        rejects(() -> client.limits("005930", false, "60000"), INVALID_RESPONSE);
    }

    @Test
    void accountMismatchStopsBeforeLookingUpTheStock() {
        actual = "0000000002";
        rejects(() -> client.limits("005930", true, null), ACCOUNT_MISMATCH);
        assertThat(calls).containsExactly("token", "ka00001");
    }

    @ParameterizedTest
    @ValueSource(strings = {"41999", "78001"})
    void rejectsOutsideDailyBandBeforeQueryingAvailableFunds(String limitPrice) {
        rejects(() -> client.limits("005930", true, limitPrice), PRICE_OUT_OF_RANGE);
        assertThat(calls).containsExactly("token", "ka00001", "ka10001");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "0", "+99999", "61000.5"})
    void invalidMarketPriceDoesNotProduceAnEstimate(String value) {
        stock = stock.replace("-00061000", value);
        rejects(() -> client.limits("005930", true, null), INVALID_RESPONSE);
    }

    @Test
    void rejectsWrongStock() {
        stock = stock.replace("005930", "000660");
        rejects(() -> client.limits("005930", false, null), INVALID_RESPONSE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "-1", "0.5"})
    void invalidProviderLimitDoesNotBecomeAZeroBalance(String value) {
        available = available.replace("000007", value);
        rejects(() -> client.limits("005930", true, "60000"), INVALID_RESPONSE);
    }

    @Test
    void productionEndpointAndTruncatedNumberAreRejectedBeforeHttp() {
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> new KiwoomAccountClient("key", "secret", ACCOUNT, URI.create("https://api.kiwoom.com")));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new KiwoomAccountClient("key", "secret", ACCOUNT.substring(0, 8)));
    }

    @Test
    void keepsExactAmountsAndNormalizesOnlyThePriceDirection() {
        var balance = client.balance();
        assertThat(balance.cashBalance()).isEqualTo("9007199254740993");
        assertThat(balance.totalEvaluation()).isEqualTo("1244000");
        var holdings = client.holdings();
        assertThat(holdings).hasSize(2);
        var first = holdings.getFirst();
        assertThat(first.symbol()).isEqualTo("005930");
        assertThat(first.quantity()).isEqualTo("2");
        assertThat(first.orderableQuantity()).isEqualTo("1");
        assertThat(first.averagePurchasePrice()).isEqualTo("60000.5");
        assertThat(first.currentPrice()).isEqualTo("61000");
        assertThat(first.profitLoss()).isEqualTo("-1999");
        assertThat(first.profitLossRate()).isEqualTo("-1.66");
        assertThat(holdings.getLast().symbol()).isEqualTo("000660");
        assertThat(calls).containsExactly("token", "ka00001", "kt00001", "kt00004", "ka00001", "kt00018", "kt00018");
    }

    @Test
    void neverReadsFinancialDataWhenOnlySuffixDiffers() {
        actual = "0000000002";
        rejects(client::balance, ACCOUNT_MISMATCH);
        rejects(client::holdings, ACCOUNT_MISMATCH);
        assertThat(calls).containsExactly("token", "ka00001", "ka00001");
    }

    @Test
    void explicitEmptyArrayIsNotAProviderFailure() {
        firstRow = "";
        next = null;
        assertThat(client.holdings()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "NaN", "1e6", "1,000", "1.000000001", "-1"})
    void invalidCashCannotTurnIntoZero(String value) {
        cash = value;
        rejects(client::balance, INVALID_RESPONSE);
        assertThat(calls).containsExactly("token", "ka00001", "kt00001");
    }

    @Test
    void malformedSecondPageDoesNotExposePartialHoldings() {
        secondRow = "{}";
        rejects(client::holdings, INVALID_RESPONSE);
    }

    @Test
    void duplicateSymbolCannotBeDoubleCounted() {
        secondRow = FIRST.replace("A005930", "005930");
        rejects(client::holdings, INVALID_RESPONSE);
    }

    @Test
    void rejectsImpossibleTradableQuantity() {
        firstRow = FIRST.replace("00001", "00003");
        rejects(client::holdings, INVALID_RESPONSE);
    }

    @Test
    void rejectsMissingContinuationCursor() {
        next = "";
        rejects(client::holdings, INVALID_RESPONSE);
    }

    @Test
    void rejectsRepeatingCursor() {
        loop = true;
        rejects(client::holdings, INVALID_RESPONSE);
        assertThat(calls).containsExactly("token", "ka00001", "kt00018", "kt00018");
    }

    @Test
    void rejectsBusinessErrorWithoutLeakingResponse() {
        tokenError = "{\"return_code\":1,\"return_msg\":\"private-details\"}";
        rejects(client::balance, PROVIDER_UNAVAILABLE);
        assertThat(calls).containsExactly("token");
    }

    @Test
    void invalidJsonCannotLeakProviderBody() {
        tokenError = "private-details";
        rejects(client::holdings, INVALID_RESPONSE);
    }

    @ParameterizedTest
    @ValueSource(ints = {302, 401, 429, 503})
    void doesNotRedirectOrRetry(int code) {
        status = code;
        rejects(client::balance, PROVIDER_UNAVAILABLE);
        assertThat(calls).containsExactly("token");
    }

    private static void rejects(Runnable work, AccountError expected) {
        var failure = catchThrowableOfType(BusinessException.class, work::run);
        assertThat(failure).isNotNull().hasNoCause();
        assertThat(failure.code()).isEqualTo(expected.code());
        assertThat(failure.getMessage()).doesNotContain("private-details", "test-secret");
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (!"POST".equals(exchange.getRequestMethod())) throw new AssertionError();
            String path = exchange.getRequestURI().toString();
            String value;
            if (path.equals("/oauth2/token")) {
                calls.add("token");
                assertThat(body).contains("client_credentials", "appkey", "secretkey", "test-key", "test-secret");
                String expiration = LocalDateTime.now(ZoneId.of("Asia/Seoul"))
                        .plusHours(12)
                        .format(DateTimeFormatter.ofPattern("uuuuMMddHHmmss"));
                value = tokenError != null
                        ? tokenError
                        : """
                        {"return_code":0,"token_type":"bearer","token":"mock-token","expires_dt":"%s"}
                        """
                                .formatted(expiration);
            } else {
                var headers = exchange.getRequestHeaders();
                assertThat(headers.getFirst("authorization")).isEqualTo("Bearer mock-token");
                assertThat(body).doesNotContain(ACCOUNT, "test-secret", "mock-token");
                String id = headers.getFirst("api-id");
                assertThat(path)
                        .isEqualTo(
                                switch (id) {
                                    case "kt10000", "kt10001" -> "/api/dostk/ordr";
                                    case "ka10001" -> "/api/dostk/stkinfo";
                                    default -> "/api/dostk/acnt";
                                });
                calls.add(id);
                value = switch (id) {
                    case "kt10000", "kt10001" -> {
                        assertThat(headers.getFirst("Content-Length"))
                                .isEqualTo(Integer.toString(body.getBytes(StandardCharsets.UTF_8).length));
                        orderBody = body;
                        if (dropOrderResponse) throw new IOException("Dropped after complete order");
                        String apiId = responseApiId == null ? id : responseApiId;
                        if (!apiId.isEmpty()) exchange.getResponseHeaders().add("api-id", apiId);
                        status = orderStatus;
                        yield orderResponse;
                    }
                    case "ka10001" -> {
                        assertThat(body).contains("\"stk_cd\"");
                        yield stock;
                    }
                    case "kt00011" -> {
                        assertThat(body).contains("\"uv\":\"" + unitPrice + "\"", "\"stk_cd\":\"005930\"");
                        yield available;
                    }
                    case "ka00001" -> "{\"return_code\":0,\"acctNo\":\"" + actual + "\"}";
                    case "kt00001" -> "{\"return_code\":0,\"entr\":\"" + cash + "\"}";
                    case "kt00004" -> "{\"return_code\":0,\"aset_evlt_amt\":\"0001244000\"}";
                    case "kt00007" -> {
                        assertThat(body)
                                .contains(
                                        "\"ord_dt\":\"20261221\"",
                                        "\"qry_tp\":\"1\"",
                                        "\"stk_bond_tp\":\"1\"",
                                        "\"sell_tp\":\"0\"",
                                        "\"stk_cd\":\"\"",
                                        "\"fr_ord_no\":\"\"",
                                        "\"dmst_stex_tp\":\"KRX\"");
                        String continuation = headers.getFirst("cont-yn");
                        assertThat(continuation).isIn("N", "Y");
                        boolean subsequent = "Y".equals(continuation);
                        if (subsequent) assertThat(headers.getFirst("next-key")).isEqualTo(next);
                        boolean more = next != null && (!subsequent || loop);
                        exchange.getResponseHeaders().add("api-id", responseApiId == null ? id : responseApiId);
                        exchange.getResponseHeaders().add("cont-yn", more ? "Y" : "N");
                        if (more) exchange.getResponseHeaders().add("next-key", next);
                        historyHeaders.accept(exchange.getResponseHeaders());
                        if (subsequent) status = secondPageStatus;
                        yield subsequent ? secondOrders : firstOrders;
                    }
                    case "kt00018" -> {
                        assertThat(body).contains("qry_tp", "dmst_stex_tp", "KRX");
                        boolean subsequent = "Y".equals(headers.getFirst("cont-yn"));
                        if (subsequent) assertThat(headers.getFirst("next-key")).isEqualTo(next);
                        if (next != null && (!subsequent || loop)) {
                            exchange.getResponseHeaders().add("cont-yn", "Y");
                            exchange.getResponseHeaders().add("next-key", next);
                        }
                        yield "{\"return_code\":0,\"acnt_evlt_remn_indv_tot\":[" + (subsequent ? secondRow : firstRow)
                                + "]}";
                    }
                    default -> throw new AssertionError();};
            }
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            if (status == 302) exchange.getResponseHeaders().add("Location", "/oauth2/token");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
