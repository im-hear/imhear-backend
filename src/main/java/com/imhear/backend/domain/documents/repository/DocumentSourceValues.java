package com.imhear.backend.domain.documents.repository;

import com.imhear.backend.domain.documents.exception.DocumentFailure;
import com.imhear.backend.domain.documents.exception.DocumentFailure.Reason;
import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;

/** 출처 URL·식별자의 제공/소비 공통 프로필. 브라우저의 암묵적 보정에 의존하지 않는다. */
final class DocumentSourceValues {
    private DocumentSourceValues() {}

    static String hash(String value) {
        return hash(value, Reason.NEWS_CONTENT_HASH_INVALID);
    }

    static String hash(String value, Reason reason) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw DocumentFailure.invalidData(reason, invalid());
        }
        return value;
    }

    static String nullableHash(String value) {
        return value == null ? null : hash(value, Reason.NEWS_SUMMARY_HASH_INVALID);
    }

    static String corpCode(String value) {
        if (value == null || !value.matches("[0-9]{8}")) {
            throw DocumentFailure.invalidData(Reason.DISCLOSURE_CORP_CODE_INVALID, invalid());
        }
        return value;
    }

    static String url(String value, Reason reason) {
        try {
            return checkedUrl(value);
        } catch (IllegalArgumentException cause) {
            throw DocumentFailure.invalidData(reason, cause);
        }
    }

    private static String checkedUrl(String value) {
        if (value == null
                || value.isBlank()
                || value.length() > 2048
                || value.codePoints()
                        .anyMatch(c -> Character.isWhitespace(c)
                                || Character.isSpaceChar(c)
                                || Character.isISOControl(c)
                                || c == 0xfeff)) {
            throw invalid();
        }
        try {
            URI uri = new URI(value);
            String authority = uri.getRawAuthority();
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    || authority == null
                    || authority.isBlank()
                    || authority.contains("@")
                    || authority.contains("%")
                    || authority.codePoints().anyMatch(c -> Character.getType(c) == Character.FORMAT)) {
                throw invalid();
            }
            boolean ipv6 = authority.startsWith("[");
            int split = ipv6 ? authority.indexOf(']') + 1 : authority.lastIndexOf(':');
            String host = ipv6 ? authority.substring(0, split) : split < 0 ? authority : authority.substring(0, split);
            String port = ipv6 ? authority.substring(split) : split < 0 ? "" : authority.substring(split);
            if (!port.isEmpty() && !port.matches(":[0-9]+")) {
                throw invalid();
            }
            String ascii = ipv6 ? host : IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES);
            URI server = new URI(uri.getScheme() + "://" + ascii + port).parseServerAuthority();
            if (server.getHost() == null || server.getPort() > 65535) {
                throw invalid();
            }
            if (!ipv6) {
                if (ascii.matches("[0-9.]+")) {
                    String[] octets = ascii.split("\\.", -1);
                    if (octets.length != 4 || !host.equals(ascii)) {
                        throw invalid();
                    }
                    for (String octet : octets) {
                        if (!octet.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(octet) > 255) {
                            throw invalid();
                        }
                    }
                } else {
                    String name = ascii.endsWith(".") ? ascii.substring(0, ascii.length() - 1) : ascii;
                    String[] labels = name.split("\\.");
                    if (name.length() > 253 || !labels[labels.length - 1].matches("[A-Za-z].*")) {
                        throw invalid();
                    }
                    for (String label : labels) {
                        if (label.regionMatches(true, 0, "xn--", 0, 4)
                                && IDN.toUnicode(label).equalsIgnoreCase(label)) {
                            throw invalid();
                        }
                    }
                }
            }
            return value;
        } catch (URISyntaxException | IllegalArgumentException error) {
            throw invalid();
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid source field");
    }
}
