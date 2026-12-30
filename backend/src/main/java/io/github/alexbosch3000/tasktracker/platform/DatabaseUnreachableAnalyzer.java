package io.github.alexbosch3000.tasktracker.platform;

import java.sql.SQLException;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Replaces a long stack trace when PostgreSQL is absent, or refuses the user, for the whole wait at the start. */
class DatabaseUnreachableAnalyzer extends AbstractFailureAnalyzer<SQLException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, SQLException cause) {
        String state = cause.getSQLState() == null ? "" : cause.getSQLState();
        // 08: no connection. 28: user or password refused. 3D: unknown database. 57P: PostgreSQL starts or stops.
        if (!state.startsWith("08") && !state.startsWith("28") && !state.startsWith("3D") && !state.startsWith("57P")) {
            return null;
        }
        return new FailureAnalysis("The database cannot be used: " + cause.getMessage(),
                "Check that PostgreSQL runs, then DATABASE_URL, DATABASE_USER and DATABASE_PASSWORD.", cause);
    }
}
