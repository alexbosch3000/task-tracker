package io.github.alexbosch3000.tasktracker.fixture.domain;

import java.sql.Connection;

/** Breaks the rule of the domain on purpose. */
public record UsesJdbc(Connection connection) {
}
