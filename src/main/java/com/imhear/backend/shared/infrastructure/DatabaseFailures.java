package com.imhear.backend.shared.infrastructure;

import java.sql.SQLException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;

/** SQLState를 우선하며 복구 가능성이 확인되지 않은 DB 오류는 내부 결함으로 남긴다. */
public final class DatabaseFailures {
    private static final Set<String> TEMPORARY_STATES =
            Set.of("08001", "08003", "08006", "40001", "40P01", "55P03", "57014", "57P01", "57P02", "57P03", "53300");

    private DatabaseFailures() {}

    public static boolean isTemporary(DataAccessException error) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        boolean temporary =
                error instanceof TransientDataAccessException || error instanceof RecoverableDataAccessException;
        var pending = new ArrayDeque<Throwable>();
        pending.add(error);
        while (!pending.isEmpty()) {
            Throwable cause = pending.removeFirst();
            if (!visited.add(cause) || visited.size() > 32) return false;
            if (cause instanceof SQLException sql) {
                if (sql.getNextException() != null) pending.addLast(sql.getNextException());
                String state = sql.getSQLState();
                if (state != null && !state.isBlank()) {
                    if (!TEMPORARY_STATES.contains(state)) return false;
                    temporary = true;
                } else if (sql instanceof SQLTransientException || sql instanceof SQLRecoverableException) {
                    temporary = true;
                }
            }
            if (cause.getCause() != null) pending.addLast(cause.getCause());
        }
        return temporary;
    }
}
