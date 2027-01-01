package com.skull.logbook.security.oauth2;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 소셜 로그인 실패 시 프론트로 돌려보낸다. 안내 문구는 프론트가 오류 코드로 정한다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2FailureHandler implements AuthenticationFailureHandler {

    private final OAuth2RedirectUriResolver redirectUriResolver;

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException exception) throws IOException {
        log.warn("소셜 로그인 실패: {}", exception.getMessage());
        String code = exception instanceof OAuth2AuthenticationException e ? e.getError().getErrorCode() : "login_failed";
        response.sendRedirect(redirectUriResolver.resolve(request)
                + "#error=" + UriUtils.encodeQueryParam(code, StandardCharsets.UTF_8));
    }
}
