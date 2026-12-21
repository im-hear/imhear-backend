package fixtures.market.service;

import org.springframework.http.HttpStatus;

public record InvalidService(HttpStatus dependency) {}
