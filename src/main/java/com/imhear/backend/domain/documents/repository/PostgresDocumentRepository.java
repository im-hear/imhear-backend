package com.imhear.backend.domain.documents.repository;

import com.imhear.backend.domain.documents.domain.CompanyQuery;
import com.imhear.backend.domain.documents.domain.DocumentQuery;
import com.imhear.backend.domain.documents.dto.DocumentData;
import com.imhear.backend.domain.documents.exception.DocumentFailure;
import com.imhear.backend.domain.documents.exception.DocumentFailure.Reason;
import com.imhear.backend.global.error.DatabaseFailures;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.List;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** Consumes DATA-owned tables without migrations, writes or a separate query per item. */
public final class PostgresDocumentRepository implements DocumentRepository {
    private final NamedParameterJdbcTemplate jdbc;

    public PostgresDocumentRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final String NEWS =
            """
            SELECT d.document_id,d.original_url,d.fingerprint,d.revision,d.published_at,d.last_collected_at,
              d.payload->>'title' AS title,d.payload->>'providerUrl' AS provider_url,
              company.name AS company_name,match.summary,match.summary_type,match.search_query,
              match.summary_observed_at,match.summary_content_hash
            FROM (
              SELECT d.* FROM naver_news_documents d
              WHERE EXISTS(SELECT 1 FROM naver_news_symbols m
                WHERE m.document_id=d.document_id AND m.symbol=:symbol)
              %s
              ORDER BY d.published_at DESC,d.document_id DESC LIMIT :fetch
            ) d
            LEFT JOIN LATERAL(
              SELECT s.payload->>'summary' AS summary,s.payload->>'summaryType' AS summary_type,
                m.search_query,s.collected_at AS summary_observed_at,
                s.payload->>'contentHash' AS summary_content_hash
              FROM naver_news_symbols m
              JOIN naver_news_search_snapshots s ON s.document_id=m.document_id
                AND s.symbol=m.symbol AND s.query_hash=m.query_hash
              WHERE m.document_id=d.document_id AND m.symbol=:symbol
              ORDER BY s.collected_at DESC NULLS LAST,m.query_hash DESC LIMIT 1
            ) match ON true
            LEFT JOIN LATERAL(
              SELECT name FROM dart_corporations WHERE stock_code=:symbol
              ORDER BY modified_on DESC,corp_code DESC LIMIT 1
            ) company ON true
            ORDER BY d.published_at DESC,d.document_id DESC
            """;
    private static final String DISCLOSURES =
            """
            SELECT d.receipt_no,d.corp_code,d.stock_code,d.title,d.receipt_date,d.last_collected_at,d.revision,
              coalesce(nullif(d.payload->>'companyName',''),c.name) AS company_name
            FROM dart_disclosures d
            LEFT JOIN dart_corporations c ON c.corp_code=d.corp_code
            WHERE d.stock_code=:symbol %s
            ORDER BY d.receipt_date DESC,d.receipt_no DESC LIMIT :fetch
            """;

    @Override
    public List<DocumentData.Company> companies(CompanyQuery query) {
        String escaped = escapeLike(query.term());
        String aliasEscaped = escapeLike(query.alias());
        var parameters = new MapSqlParameterSource("term", query.term())
                .addValue("prefix", escaped + "%")
                .addValue("contains", "%" + escaped + "%")
                .addValue("aliasTerm", query.alias())
                .addValue("aliasPrefix", aliasEscaped + "%")
                .addValue("aliasContains", "%" + aliasEscaped + "%")
                .addValue("fetch", query.limit() + 1);
        try {
            return jdbc.query(
                    """
                WITH canonical AS (
                  SELECT DISTINCT ON (stock_code COLLATE "C") stock_code::text AS symbol,name
                  FROM dart_corporations
                  WHERE stock_code IS NOT NULL AND stock_code ~ '^[0-9A-Z]{6}$'
                    AND name IS NOT NULL AND btrim(name)<>''
                  ORDER BY stock_code COLLATE "C",modified_on DESC NULLS LAST,corp_code COLLATE "C" DESC
                ), searchable AS (
                  SELECT symbol,name,lower(regexp_replace(normalize(name,NFKC),'[[:space:]]+','','g')) AS match_name
                  FROM canonical
                )
                SELECT symbol,name FROM searchable
                WHERE match_name LIKE :contains ESCAPE '!' OR match_name LIKE :aliasContains ESCAPE '!'
                  OR lower(symbol) LIKE :prefix ESCAPE '!'
                ORDER BY CASE WHEN match_name=:term OR lower(symbol)=:term THEN 0
                              WHEN match_name=:aliasTerm THEN 1
                              WHEN match_name LIKE :prefix ESCAPE '!' THEN 2
                              WHEN match_name LIKE :aliasPrefix ESCAPE '!' THEN 3 ELSE 4 END,
                         char_length(match_name),match_name,symbol
                LIMIT :fetch
                """,
                    parameters,
                    (rs, row) -> new DocumentData.Company(
                            required(rs.getString("symbol"), 6, Reason.COMPANY_RECORD_INVALID),
                            required(rs.getString("name"), 300, Reason.COMPANY_RECORD_INVALID)));
        } catch (DataAccessException error) {
            throw storeFailure(error);
        } catch (IllegalArgumentException error) {
            throw DocumentFailure.invalidData(Reason.COMPANY_RECORD_INVALID, error);
        }
    }

    @Override
    public List<DocumentData.News> news(DocumentQuery query) {
        var parameters = parameters(query);
        String after = "";
        if (query.cursor() != null) {
            after = "AND (d.published_at,d.document_id)<(:afterDate,:afterId)";
            parameters.addValue(
                    "afterDate",
                    OffsetDateTime.ofInstant(Instant.parse(query.cursor().sortValue()), ZoneOffset.UTC));
        }
        try {
            return jdbc.query(NEWS.formatted(after), parameters, (rs, row) -> {
                String id = DocumentSourceValues.hash(rs.getString("document_id"), Reason.NEWS_DOCUMENT_ID_INVALID);
                String summary = rs.getString("summary");
                String type = rs.getString("summary_type");
                if (summary != null && summary.length() > 20000) {
                    throw DocumentFailure.invalidData(Reason.NEWS_SUMMARY_TOO_LONG, null);
                }
                if (summary != null && !"provider-search-snippet".equals(type)) {
                    throw DocumentFailure.invalidData(Reason.NEWS_SUMMARY_TYPE_INVALID, null);
                }
                return new DocumentData.News(
                        "naver-news:" + id,
                        query.symbol(),
                        rs.getString("company_name"),
                        required(rs.getString("title"), 2000, Reason.DOCUMENT_TITLE_INVALID),
                        instant(rs, "published_at"),
                        instant(rs, "last_collected_at"),
                        "naver-api-hub",
                        DocumentSourceValues.url(rs.getString("original_url"), Reason.NEWS_ORIGINAL_URL_INVALID),
                        DocumentSourceValues.url(rs.getString("provider_url"), Reason.NEWS_PROVIDER_URL_INVALID),
                        revision(rs),
                        DocumentSourceValues.hash(rs.getString("fingerprint")),
                        summary,
                        summary == null ? null : type,
                        rs.getString("search_query"),
                        optionalInstant(rs, "summary_observed_at"),
                        DocumentSourceValues.nullableHash(rs.getString("summary_content_hash")));
            });
        } catch (DataAccessException error) {
            throw storeFailure(error);
        } catch (IllegalArgumentException error) {
            throw DocumentFailure.invalidData(Reason.NEWS_RECORD_INVALID, error);
        }
    }

    @Override
    public List<DocumentData.Disclosure> disclosures(DocumentQuery query) {
        var parameters = parameters(query);
        String after = "";
        if (query.cursor() != null) {
            after = "AND (d.receipt_date,d.receipt_no)<(:afterDate,:afterId)";
            parameters.addValue("afterDate", LocalDate.parse(query.cursor().sortValue()));
        }
        try {
            return jdbc.query(DISCLOSURES.formatted(after), parameters, (rs, row) -> {
                String receipt = required(rs.getString("receipt_no"), 14, Reason.DISCLOSURE_RECEIPT_NO_INVALID);
                if (!receipt.matches("[0-9]{14}")) {
                    throw DocumentFailure.invalidData(Reason.DISCLOSURE_RECEIPT_NO_INVALID, null);
                }
                return new DocumentData.Disclosure(
                        "dart:" + receipt,
                        receipt,
                        query.symbol(),
                        DocumentSourceValues.corpCode(rs.getString("corp_code")),
                        rs.getString("company_name"),
                        required(rs.getString("title"), 1000, Reason.DOCUMENT_TITLE_INVALID),
                        receiptDate(rs),
                        instant(rs, "last_collected_at"),
                        "opendart",
                        "https://dart.fss.or.kr/dsaf001/main.do?rcpNo=" + receipt,
                        revision(rs));
            });
        } catch (DataAccessException error) {
            throw storeFailure(error);
        } catch (IllegalArgumentException error) {
            throw DocumentFailure.invalidData(Reason.DISCLOSURE_RECORD_INVALID, error);
        }
    }

    private static DocumentFailure storeFailure(DataAccessException cause) {
        return DatabaseFailures.isTemporary(cause)
                ? DocumentFailure.unavailable(cause)
                : DocumentFailure.queryFailed(cause);
    }

    private static LocalDate receiptDate(ResultSet rs) throws SQLException {
        LocalDate date = rs.getObject("receipt_date", LocalDate.class);
        if (date == null) {
            throw DocumentFailure.invalidData(Reason.DISCLOSURE_DATE_INVALID, null);
        }
        return date;
    }

    private static String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private static MapSqlParameterSource parameters(DocumentQuery query) {
        var values = new MapSqlParameterSource("symbol", query.symbol()).addValue("fetch", query.limit() + 1);
        if (query.cursor() != null) {
            values.addValue("afterId", query.cursor().id());
        }
        return values;
    }

    private static int revision(ResultSet rs) throws SQLException {
        int value = rs.getInt("revision");
        if (value < 1) {
            throw DocumentFailure.invalidData(Reason.DOCUMENT_REVISION_INVALID, null);
        }
        return value;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = optionalInstant(rs, column);
        if (value == null) {
            throw DocumentFailure.invalidData(Reason.DOCUMENT_TIMESTAMP_INVALID, null);
        }
        return value;
    }

    private static Instant optionalInstant(ResultSet rs, String column) throws SQLException {
        var value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static String required(String value, int maximum, Reason reason) {
        if (value == null || value.isBlank() || value.length() > maximum) {
            throw DocumentFailure.invalidData(reason, null);
        }
        return value;
    }
}
