package fixtures.market.domain;

import org.springframework.web.context.request.WebRequest;

public record InvalidDomain(WebRequest dependency) {}
