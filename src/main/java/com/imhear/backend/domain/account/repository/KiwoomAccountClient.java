package com.imhear.backend.domain.account.repository;

import static com.imhear.backend.domain.account.exception.AccountError.*;

import com.imhear.backend.domain.account.dto.Balance;
import com.imhear.backend.domain.account.dto.Holding;
import com.imhear.backend.domain.account.dto.PaperOrderRow;
import com.imhear.backend.domain.account.dto.PaperReceipt;
import com.imhear.backend.domain.account.dto.TradingLimits;
import com.imhear.backend.global.error.BusinessException;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.Supplier;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 한 인스턴스는 한 계좌에만 바인딩한다. 토큰과 호출 간격은 회원 요청 간에 공유한다. */
public final class KiwoomAccountClient implements AccountReader {
    private static final URI PAPER = URI.create("https://mockapi.kiwoom.com");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(3))
            .build();
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private static final DateTimeFormatter EXPIRY =
            DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withResolverStyle(ResolverStyle.STRICT);
    private static final Map<String, String> KRX = Map.of("qry_tp", "1", "dmst_stex_tp", "KRX");
    private final String appKey;
    private final String secretKey;
    private final String accountNumber;
    private final URI endpoint;
    private final ReentrantLock lock = new ReentrantLock();
    private String token;
    private long nextRead;
    private long deadline;
    private Instant expiry = Instant.EPOCH;

    public KiwoomAccountClient(String appKey, String secretKey, String accountNumber) {
        this(appKey, secretKey, accountNumber, PAPER);
    }

    KiwoomAccountClient(String appKey, String secretKey, String accountNumber, URI endpoint) {
        if (!PAPER.equals(endpoint) && !endpoint.toString().matches("http://127\\.0\\.0\\.1:[0-9]+")) {
            throw new IllegalArgumentException("Only the mock account API is allowed");
        }
        if (appKey.isBlank() || secretKey.isBlank() || !accountNumber.matches("[0-9]{10}")) {
            throw new IllegalArgumentException("Invalid mock account configuration");
        }
        this.appKey = appKey;
        this.secretKey = secretKey;
        this.accountNumber = accountNumber;
        this.endpoint = endpoint;
    }

    @Override
    public Balance balance() {
        return verified(() -> {
            var deposit = read("kt00001", Map.of("qry_tp", "2"), "").data();
            var cash = nonnegative(deposit, "entr");
            var valuation = read("kt00004", KRX, "").data();
            return new Balance(cash, nonnegative(valuation, "aset_evlt_amt"));
        });
    }

    @Override
    public List<Holding> holdings() {
        return verified(this::holdingPages);
    }

    @Override
    public List<PaperOrderRow> orders(LocalDate date) {
        String day = date.format(DateTimeFormatter.BASIC_ISO_DATE);
        var query = Map.of(
                "ord_dt",
                day,
                "qry_tp",
                "1",
                "stk_bond_tp",
                "1",
                "sell_tp",
                "0",
                "stk_cd",
                "",
                "fr_ord_no",
                "",
                "dmst_stex_tp",
                "KRX");
        // 한 주문의 분할 체결은 체결량과 잔량이 달라도 원래 주문 조건은 같아야 한다.
        var firstByNumber = new HashMap<String, PaperOrderRow>();
        return verified(() -> pages("kt00007", query, "acnt_ord_cntr_prps_dtl", row -> {
            var order = orderRow(row, day);
            var first = firstByNumber.putIfAbsent(order.orderNumber(), order);
            if (first != null
                    && (!first.symbol().equals(order.symbol())
                            || !first.side().equals(order.side())
                            || first.quantity() != order.quantity()
                            || first.price() != order.price())) throw invalid();
            return order;
        }));
    }

    @Override
    public TradingLimits limits(String symbol, boolean buy, String limitPrice) {
        return verified(() -> currentLimits(symbol, buy, limitPrice));
    }

    @Override
    public PaperReceipt submitPaper(String symbol, boolean buy, String limitPrice, String quantity, Instant expiresAt) {
        if (symbol == null
                || !symbol.matches("[0-9]{6}")
                || quantity == null
                || !quantity.matches("[1-9][0-9]{0,11}")
                || (limitPrice != null && !limitPrice.matches("[1-9][0-9]{0,11}"))
                || expiresAt == null) throw new BusinessException(INVALID_ORDER);
        if (!expiresAt.isAfter(Instant.now())) throw new BusinessException(EXPIRED);
        return verified(() -> {
            var limits = currentLimits(symbol, buy, limitPrice);
            var shares = new BigInteger(quantity);
            var amount = shares.multiply(new BigInteger(limits.referencePrice()));
            if (shares.compareTo(new BigInteger(limits.availableQuantity())) > 0
                    || amount.compareTo(new BigInteger(limits.availableAmount())) > 0)
                throw new BusinessException(CAPACITY_EXCEEDED);
            String apiId = buy ? "kt10000" : "kt10001";
            var builder = authenticated("/api/dostk/ordr", apiId, "").version(HttpClient.Version.HTTP_1_1);
            var payload = Map.of(
                    "dmst_stex_tp",
                    "KRX",
                    "stk_cd",
                    symbol,
                    "ord_qty",
                    quantity,
                    "ord_uv",
                    limitPrice == null ? "" : limitPrice,
                    "trde_tp",
                    limitPrice == null ? "3" : "0",
                    "cond_uv",
                    "");
            var order = request(builder, orderBody(JSON.writeValueAsBytes(payload), expiresAt));
            long timeout = remainingTime();
            if (!expiresAt.isAfter(Instant.now())) throw new BusinessException(EXPIRED);
            // 전송 시점부터 통신 실패나 모순된 응답은 접수 여부를 확정할 수 없다. 재전송하지 않는다.
            try {
                return receipt(exchange(order, timeout), apiId);
            } catch (RuntimeException ignored) {
                // 금융 응답 원문이나 인증 정보를 예외에 포함하지 않는다.
                return new PaperReceipt("UNKNOWN", null);
            }
        });
    }

    static HttpRequest.BodyPublisher orderBody(byte[] bytes, Instant expiresAt) {
        // JDK의 내부 재시도도 같은 본문을 다시 읽을 수 없게 한다. 두 번째 구독은 null 스트림으로 실패한다.
        var source = new AtomicReference<>(new ByteArrayInputStream(bytes));
        var once = HttpRequest.BodyPublishers.ofInputStream(
                () -> expiresAt.isAfter(Instant.now()) ? source.getAndSet(null) : null);
        return HttpRequest.BodyPublishers.fromPublisher(once, bytes.length);
    }

    private static PaperReceipt receipt(Response response, String apiId) {
        var headers = response.headers();
        if (!headers.allValues("api-id").equals(List.of(apiId))
                || headers.allValues("cont-yn").stream().anyMatch(value -> !"N".equals(value))
                || headers.allValues("next-key").stream().anyMatch(value -> !value.isBlank())) throw invalid();
        var data = response.data();
        if (data.has("dmst_stex_tp") && !"KRX".equals(required(data, "dmst_stex_tp"))) throw invalid();
        var number = data.path("ord_no");
        // 미접수를 보증하는 코드가 확인되기 전에는 외부 오류 문구만으로 계좌 잠금을 풀지 않는다.
        if (data.path("return_code").asInt() != 0) return new PaperReceipt("UNKNOWN", null);
        if (!number.isString()
                || !number.asString().matches("[0-9]{1,20}")
                || number.asString().matches("0+")) throw invalid();
        return new PaperReceipt("ACCEPTED", number.asString());
    }

    private TradingLimits currentLimits(String symbol, boolean buy, String limitPrice) {
        var stock = read("ka10001", Map.of("stk_cd", symbol), "").data();
        if (!symbol.equals(required(stock, "stk_cd"))) throw invalid();
        var current = price(stock, "cur_prc");
        var lower = price(stock, "lst_pric");
        var upper = price(stock, "upl_pric");
        if (current.compareTo(lower) < 0 || current.compareTo(upper) > 0) throw invalid();
        var reference = limitPrice == null ? current : new BigInteger(limitPrice);
        if (reference.compareTo(lower) < 0 || reference.compareTo(upper) > 0)
            throw new BusinessException(PRICE_OUT_OF_RANGE);
        if (!buy) return sellLimits(symbol, reference);
        // 시장가 예상액은 현재가로 표시하되 매수 여력은 상한가 기준으로 조회한다.
        return buyLimits(symbol, reference, limitPrice == null ? upper : reference);
    }

    private TradingLimits sellLimits(String symbol, BigInteger reference) {
        var quantity = holdingPages().stream()
                .filter(row -> row.symbol().equals(symbol))
                .map(row -> new BigInteger(row.orderableQuantity()))
                .findFirst()
                .orElse(BigInteger.ZERO);
        return new TradingLimits(
                reference.toString(), reference.multiply(quantity).toString(), quantity.toString());
    }

    private TradingLimits buyLimits(String symbol, BigInteger reference, BigInteger unitPrice) {
        var data = read("kt00011", Map.of("stk_cd", symbol, "uv", unitPrice.toString()), "")
                .data();
        // 현금 100% 한도와 미수 없는 한도를 모두 만족하도록 금액과 수량을 각각 제한한다.
        var available = unsigned(data, "profa_100ord_alow_amt")
                .min(unsigned(data, "min_ord_alow_amt"))
                .min(unsigned(data, "ord_alowa"));
        var quantity = unsigned(data, "profa_100ord_alowq")
                .min(unsigned(data, "min_ord_alowq"))
                .min(available.divide(unitPrice));
        return new TradingLimits(reference.toString(), available.toString(), quantity.toString());
    }

    private static BigInteger price(JsonNode data, String key) {
        var value = amount(data, key).abs().toPlainString();
        if (!value.matches("[1-9][0-9]{0,11}")) throw invalid();
        return new BigInteger(value);
    }

    private static BigInteger unsigned(JsonNode data, String key) {
        var value = nonnegative(data, key);
        if (value.contains(".")) throw invalid();
        return new BigInteger(value);
    }

    private <T> T verified(Supplier<T> query) {
        try {
            if (!lock.tryLock(4, TimeUnit.SECONDS)) throw new BusinessException(PROVIDER_UNAVAILABLE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(PROVIDER_UNAVAILABLE, e);
        }
        try {
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(28);
            if (token == null || !expiry.isAfter(Instant.now().plusSeconds(90))) authenticate();
            // 계좌번호는 TR 요청 인자가 아니다. 동일 토큰의 실제 계좌를 먼저 대조한다.
            String actual = required(read("ka00001", Map.of(), "").data(), "acctNo");
            if (!accountNumber.equals(actual)) throw new BusinessException(ACCOUNT_MISMATCH);
            return query.get();
        } finally {
            lock.unlock();
        }
    }

    private List<Holding> holdingPages() {
        var symbols = new HashSet<String>();
        return pages("kt00018", KRX, "acnt_evlt_remn_indv_tot", row -> {
            var holding = holding(row);
            if (!symbols.add(holding.symbol())) throw invalid();
            return holding;
        });
    }

    private <T> List<T> pages(String id, Map<String, String> query, String field, Function<JsonNode, T> parse) {
        var result = new ArrayList<T>();
        var cursors = new HashSet<String>();
        String cursor = "";
        for (int page = 0; page < 20; page++) {
            var response = read(id, query, cursor);
            var headers = response.headers();
            if ("kt00007".equals(id) && !headers.allValues("api-id").equals(List.of(id))) throw invalid();
            var rows = response.data().path(field);
            if (!rows.isArray() || rows.size() > 1000 || result.size() + rows.size() > 10000) {
                throw invalid();
            }
            for (var row : rows) result.add(parse.apply(row));
            cursor = nextCursor(headers);
            if (cursor.isEmpty()) return List.copyOf(result);
            if (!cursors.add(cursor)) throw invalid();
        }
        throw invalid();
    }

    private static String nextCursor(HttpHeaders headers) {
        var flags = headers.allValues("cont-yn");
        var keys = headers.allValues("next-key");
        if (flags.isEmpty() && keys.isEmpty()) return "";
        if (flags.size() != 1 || keys.size() > 1) throw invalid();
        var key = keys.isEmpty() ? "" : keys.getFirst();
        if ("N".equals(flags.getFirst()) && key.isEmpty()) return "";
        if (!"Y".equals(flags.getFirst()) || !key.matches("[ -~]{1,50}") || key.isBlank()) throw invalid();
        return key;
    }

    private static PaperOrderRow orderRow(JsonNode row, String day) {
        if (row.has("ord_dt") && !day.equals(required(row, "ord_dt"))) throw invalid();
        if (row.has("dmst_stex_tp") && !"KRX".equals(required(row, "dmst_stex_tp"))) throw invalid();
        var number = required(row, "ord_no");
        var symbol = required(row, "stk_cd");
        if (!number.matches("[0-9]{7}") || number.equals("0000000") || !symbol.matches("A?[0-9]{6}")) throw invalid();
        var side =
                switch (required(row, "io_tp_nm")) {
                    case "현금매수", "매수" -> "BUY";
                    case "현금매도", "매도" -> "SELL";
                    default -> throw invalid();
                };
        long quantity = orderValue(row, "ord_qty");
        long price = orderValue(row, "ord_uv");
        long filled = orderValue(row, "cntr_qty");
        long remaining = orderValue(row, "ord_remnq");
        if (quantity == 0 || filled + remaining > quantity) throw invalid();
        return new PaperOrderRow(
                number, symbol.substring(symbol.length() - 6), side, quantity, price, filled, remaining);
    }

    private static long orderValue(JsonNode row, String field) {
        String value = required(row, field);
        if (value.length() > 10 || !value.matches("[+]?[0-9]+")) throw invalid();
        return Long.parseLong(value);
    }

    private static Holding holding(JsonNode row) {
        String symbol = required(row, "stk_cd");
        if (!symbol.matches("A?[0-9]{6}")) throw invalid();
        String quantity = nonnegative(row, "rmnd_qty");
        String available = nonnegative(row, "trde_able_qty");
        if (quantity.contains(".")
                || available.contains(".")
                || new BigDecimal(available).compareTo(new BigDecimal(quantity)) > 0) throw invalid();
        return new Holding(
                symbol.substring(symbol.length() - 6),
                required(row, "stk_nm"),
                quantity,
                available,
                nonnegative(row, "pur_pric"),
                amount(row, "cur_prc").abs().toPlainString(),
                nonnegative(row, "evlt_amt"),
                amount(row, "evltv_prft").toPlainString(),
                amount(row, "prft_rt").toPlainString());
    }

    private void authenticate() {
        var data = post(
                        HttpRequest.newBuilder(endpoint.resolve("/oauth2/token")),
                        Map.of("grant_type", "client_credentials", "appkey", appKey, "secretkey", secretKey))
                .data();
        String candidate = required(data, "token");
        if (!required(data, "token_type").equalsIgnoreCase("bearer") || !candidate.matches("[!-~]{1,1000}"))
            throw invalid();
        try {
            expiry = LocalDateTime.parse(required(data, "expires_dt"), EXPIRY)
                    .atZone(ZoneId.of("Asia/Seoul"))
                    .toInstant();
        } catch (DateTimeException e) {
            throw invalid();
        }
        var now = Instant.now();
        if (!expiry.isAfter(now.plusSeconds(90)) || expiry.isAfter(now.plusSeconds(172800))) {
            expiry = Instant.EPOCH;
            throw invalid();
        }
        token = candidate;
    }

    private Response read(String id, Map<String, String> payload, String cursor) {
        String path = id.equals("ka10001") ? "/api/dostk/stkinfo" : "/api/dostk/acnt";
        return post(authenticated(path, id, cursor), payload);
    }

    private HttpRequest.Builder authenticated(String path, String id, String cursor) {
        // 조회와 주문의 호출 간격을 공유한다. 테스트용 루프백은 실제 증권사 호출이 없다.
        if (PAPER.equals(endpoint)) {
            long wait = nextRead - System.nanoTime();
            try {
                if (nextRead != 0 && wait > 0) TimeUnit.NANOSECONDS.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new BusinessException(PROVIDER_UNAVAILABLE, e);
            }
            nextRead = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1050);
        }
        return HttpRequest.newBuilder(endpoint.resolve(path))
                .header("authorization", "Bearer " + token)
                .header("api-id", id)
                .header("cont-yn", cursor.isEmpty() ? "N" : "Y")
                .header("next-key", cursor);
    }

    private record Response(HttpHeaders headers, JsonNode data) {}

    private Response post(HttpRequest.Builder builder, Map<String, String> payload) {
        var body = HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(payload));
        var response = exchange(request(builder, body), remainingTime());
        if (response.data().path("return_code").asInt() != 0) {
            token = null;
            throw new BusinessException(PROVIDER_UNAVAILABLE);
        }
        return response;
    }

    private static HttpRequest request(HttpRequest.Builder builder, HttpRequest.BodyPublisher body) {
        return builder.timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json;charset=UTF-8")
                .POST(body)
                .build();
    }

    private long remainingTime() {
        long remaining = Math.min(deadline - System.nanoTime(), TimeUnit.SECONDS.toNanos(5));
        if (remaining <= 0) throw new BusinessException(PROVIDER_UNAVAILABLE);
        return remaining;
    }

    private Response exchange(HttpRequest request, long remaining) {
        var pending = HTTP.sendAsync(request, info -> new LimitedBody());
        try {
            var response = pending.get(remaining, TimeUnit.NANOSECONDS);
            if (response.statusCode() != 200) {
                if (response.statusCode() == 401 || response.statusCode() == 403) token = null;
                throw new BusinessException(PROVIDER_UNAVAILABLE);
            }
            var data = JSON.readTree(response.body());
            if (data == null
                    || !data.path("return_code").isIntegralNumber()
                    || !data.path("return_code").canConvertToInt()) throw invalid();
            return new Response(response.headers(), data);
        } catch (JacksonException e) {
            // 파싱 예외에는 금융 응답 원문이 포함될 수 있다.
            throw invalid();
        } catch (InterruptedException e) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw new BusinessException(PROVIDER_UNAVAILABLE, e);
        } catch (ExecutionException | TimeoutException e) {
            pending.cancel(true);
            throw new BusinessException(PROVIDER_UNAVAILABLE);
        }
    }

    private static String required(JsonNode node, String field) {
        if (!node.path(field).isString()) throw invalid();
        String value = node.path(field).asString().trim();
        if (value.isEmpty() || value.length() > 1000) throw invalid();
        return value;
    }

    private static BigDecimal amount(JsonNode node, String field) {
        String value = required(node, field);
        if (!value.matches("[+-]?[0-9]{1,18}(\\.[0-9]{1,8})?")) throw invalid();
        return new BigDecimal(value).stripTrailingZeros();
    }

    private static String nonnegative(JsonNode node, String field) {
        var value = amount(node, field);
        if (value.signum() < 0) throw invalid();
        return value.toPlainString();
    }

    private static BusinessException invalid() {
        return new BusinessException(INVALID_RESPONSE);
    }
}
