package com.imhear.backend.shared.infrastructure;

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
                new DataAccessResourceFailureException("driver temporary", new SQLTransientException()));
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
                chainedPermanentFailure());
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
