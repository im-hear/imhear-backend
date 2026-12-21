package com.imhear.backend.global.config;

import com.imhear.backend.domain.member.controller.MemberApiError;
import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.member.service.MemberTokenService;
import com.imhear.backend.global.error.*;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.*;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Component
public class MemberJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {
    private final ObjectProvider<MemberTokenService> tokens;

    public MemberJwtAuthenticationConverter(ObjectProvider<MemberTokenService> tokens) {
        this.tokens = tokens;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        try {
            var service = tokens.getIfAvailable();
            if (service == null) {
                throw new Failure(MemberApiError.ACCESS_TOKEN_INVALID, null);
            }
            service.assertAccess(jwt.getSubject(), jwt.getClaimAsString("sid"));
            return UsernamePasswordAuthenticationToken.authenticated(
                    new MemberIdentity(jwt.getSubject(), jwt.getClaimAsString("sid")),
                    null,
                    List.of(new SimpleGrantedAuthority("ROLE_MEMBER")));
        } catch (Failure error) {
            throw error;
        } catch (BusinessException error) {
            throw new Failure(
                    error.code().equals("AUTH_SERVICE_UNAVAILABLE")
                            ? MemberApiError.AUTH_SERVICE_UNAVAILABLE
                            : MemberApiError.ACCESS_TOKEN_INVALID,
                    error);
        } catch (RuntimeException error) {
            throw new Failure(ApiErrorCode.INTERNAL_ERROR, error);
        }
    }

    public static final class Failure extends AuthenticationException {
        private final ApiProblemType problem;

        Failure(ApiProblemType problem, Throwable cause) {
            super("Token authentication rejected", cause);
            this.problem = problem;
        }

        public ApiProblemType problem() {
            return problem;
        }
    }
}
