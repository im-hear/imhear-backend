package com.imhear.backend.global.error;

import java.sql.*;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import org.springframework.dao.*;

/** SQLState와 영구 오류 타입을 함께 확인하며 미분류 오류는 내부 결함으로 남긴다. */
public final class DatabaseFailures {
    private static final Set<String> TEMPORARY_STATES =
            Set.of("08001", "08003", "08006", "40001", "40P01", "55P03", "57014", "57P01", "57P02", "57P03", "53300");

    private DatabaseFailures() {}

    private record Visit(Throwable error, boolean exiting) {}

    public static boolean isTemporary(DataAccessException error) {
        Set<Throwable> examined = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Throwable> active = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Throwable> temporary = Collections.newSetFromMap(new IdentityHashMap<>());
        var pending = new ArrayDeque<Visit>();
        pending.push(new Visit(error, false));
        while (!pending.isEmpty()) {
            Visit visit = pending.pop();
            Throwable cause = visit.error();
            if (visit.exiting()) {
                // 하위 원인이 확인된 래퍼와 독립적인 미분류 SQL 오류를 구별한다.
                boolean classified = temporary.contains(cause)
                        || temporary.contains(cause.getCause())
                        || (cause instanceof SQLException sql && temporary.contains(sql.getNextException()));
                if (cause instanceof SQLException && !classified) {
                    return false;
                }
                if (classified) {
                    temporary.add(cause);
                }
                active.remove(cause);
                continue;
            }
            if (active.contains(cause)) return false;
            if (!examined.add(cause)) continue;
            if (examined.size() > 32 || intrinsicallyPermanent(cause)) return false;
            active.add(cause);
            pending.push(new Visit(cause, true));
            if (cause instanceof TransientDataAccessException || cause instanceof RecoverableDataAccessException) {
                temporary.add(cause);
            }

            if (cause instanceof SQLException sql) {
                String state = sql.getSQLState();
                if (state != null && !state.isBlank()) {
                    if (!TEMPORARY_STATES.contains(state)) return false;
                    temporary.add(cause);
                } else if (sql instanceof SQLTransientException || sql instanceof SQLRecoverableException) {
                    temporary.add(cause);
                }
                if (sql.getNextException() != null) pending.push(new Visit(sql.getNextException(), false));
            }
            if (cause.getCause() != null) pending.push(new Visit(cause.getCause(), false));
        }
        return temporary.contains(error);
    }

    private static boolean intrinsicallyPermanent(Throwable cause) {
        // 연결/미분류 래퍼는 내부 SQLState로 판단한다. 문법·제약·권한 등 확정 신호는 우선한다.
        if (cause instanceof NonTransientDataAccessException
                && !(cause instanceof DataAccessResourceFailureException)
                && !(cause instanceof UncategorizedDataAccessException)) return true;
        if (!(cause instanceof SQLNonTransientException)) return false;
        return !(cause instanceof SQLNonTransientConnectionException connection
                && connection.getSQLState() != null
                && TEMPORARY_STATES.contains(connection.getSQLState()));
    }
}
