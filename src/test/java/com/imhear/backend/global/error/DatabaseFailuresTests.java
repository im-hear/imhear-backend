package com.imhear.backend.global.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.*;

class DatabaseFailuresTests {
    static Stream<DataAccessException> temporary() {
        return Stream.of(
                new QueryTimeoutException("timeout"),
                new TransientDataAccessResourceException("temporary"),
                new RecoverableDataAccessException("recoverable", new SQLRecoverableException()),
                new DataAccessResourceFailureException("connect", new SQLException("secret", "08006")),
                new DataAccessResourceFailureException("shutdown", new SQLException("secret", "57P01")),
                new ConcurrencyFailureException("serialization", new SQLException("secret", "40001")),
                new DataAccessResourceFailureException("driver temporary", new SQLTransientException()),
                hikariConnectionFailure(),
                classifiedSqlWrapper(false),
                classifiedSqlWrapper(true));
    }

    static Stream<DataAccessException> permanent() {
        return Stream.of(
                new DataAccessResourceFailureException("unknown"),
                new DataAccessResourceFailureException("auth", new SQLException("secret", "28P01")),
                new QueryTimeoutException("misleading", new SQLException("secret", "42703")),
                new DataAccessResourceFailureException("missing db", new SQLException("secret", "3D000")),
                new DataAccessResourceFailureException("protocol", new SQLException("secret", "08P01")),
                new DataAccessResourceFailureException("unknown state", new SQLException("secret", "99999")),
                new DataIntegrityViolationException("integrity"),
                chainedPermanentFailure(),
                unclassifiedSqlLeaf(null, false),
                unclassifiedSqlLeaf("", true),
                unclassifiedSqlLeaf(" ", false),
                new QueryTimeoutException("typed wrapper", new SQLException("unclassified")),
                unclassifiedSqlWithUnclassifiedCause(),
                new QueryTimeoutException("wrapper", new java.sql.SQLSyntaxErrorException("private")),
                new QueryTimeoutException("wrapper", new java.sql.SQLIntegrityConstraintViolationException("private")),
                new QueryTimeoutException("wrapper", new java.sql.SQLInvalidAuthorizationSpecException("private")),
                new QueryTimeoutException("wrapper", new java.sql.SQLDataException("private")),
                new QueryTimeoutException("wrapper", new java.sql.SQLFeatureNotSupportedException("private")),
                new QueryTimeoutException("wrapper", new DataIntegrityViolationException("private")),
                new DataIntegrityViolationException("private", new SQLTransientException()),
                cyclicFailure());
    }

    static DataAccessException unclassifiedSqlLeaf(String state, boolean asCause) {
        var connection = new SQLException("connection", "08006");
        var unknown = new SQLException("unclassified", state);
        if (asCause) {
            connection.initCause(unknown);
        } else {
            connection.setNextException(unknown);
        }
        return new DataAccessResourceFailureException("mixed errors", connection);
    }

    private static DataAccessException classifiedSqlWrapper(boolean linked) {
        var wrapper = new SQLException("context wrapper");
        var network = new SQLException("known connection failure", "08006");
        if (linked) {
            wrapper.setNextException(network);
        } else {
            wrapper.initCause(new RuntimeException("intermediate wrapper", network));
        }
        return new DataAccessResourceFailureException("wrapped error", wrapper);
    }

    private static DataAccessException unclassifiedSqlWithUnclassifiedCause() {
        var connection = new SQLException("connection", "08006");
        var unknown = new SQLException("unclassified", new IllegalStateException("unclassified cause"));
        connection.setNextException(unknown);
        return new DataAccessResourceFailureException("mixed errors", connection);
    }

    private static DataAccessException hikariConnectionFailure() {
        var network = new SQLException("private", "08006");
        var timeout = new java.sql.SQLTransientConnectionException("pool timeout", "08006", 0, network);
        timeout.setNextException(network);
        return new org.springframework.jdbc.CannotGetJdbcConnectionException("failed", timeout);
    }

    private static DataAccessException cyclicFailure() {
        var first = new SQLException("private", "08006");
        var second = new SQLException("private", "08006");
        first.initCause(second);
        second.initCause(first);
        return new DataAccessResourceFailureException("cycle", first);
    }

    private static DataAccessException chainedPermanentFailure() {
        var sql = new SQLException("connection", "08006");
        sql.setNextException(new SQLException("permission", "42501"));
        return new DataAccessResourceFailureException("multiple errors", sql);
    }

    @ParameterizedTest
    @MethodSource("temporary")
    void recognizesKnownTemporaryFailures(DataAccessException error) {
        assertThat(DatabaseFailures.isTemporary(error)).isTrue();
    }

    @ParameterizedTest
    @MethodSource("permanent")
    void defaultsToPermanentWhenRecoveryIsNotEstablished(DataAccessException error) {
        assertThat(DatabaseFailures.isTemporary(error)).isFalse();
    }
}
