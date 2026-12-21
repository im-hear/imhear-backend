package fixtures.market.controller;

import org.springframework.jdbc.core.JdbcTemplate;

public record InvalidController(JdbcTemplate dependency) {}
