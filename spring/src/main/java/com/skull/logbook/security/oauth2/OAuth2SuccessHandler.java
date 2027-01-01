package com.skull.logbook.security.oauth2;

import com.skull.logbook.security.JwtTokenProvider;
import com.skull.logbook.security.PrincipalDetails;
import com.skull.logbook.security.RefreshTokenCookieFactory;
import com.skull.logbook.service.AuthSessionService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
@RequiredArgsConstructor
public class OAuth2SuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private final JwtTokenProvider jwtTokenProvider;
    private final AuthSessionService authSessionService;
    private final RefreshTokenCookieFactory refreshTokenCookieFactory;
    private final OAuth2RedirectUriResolver redirectUriResolver;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
            Authentication authentication) throws IOException, ServletException {

        // JWT 토큰 생성
        String token = jwtTokenProvider.createToken(authentication);

        // 일반 로그인과 같이 refresh 세션을 만들어 토큰을 갱신할 수 있게 함
        PrincipalDetails principal = (PrincipalDetails) authentication.getPrincipal();
        String refreshToken = authSessionService.createSession(principal.getId());
        response.addHeader(HttpHeaders.SET_COOKIE, refreshTokenCookieFactory.create(refreshToken).toString());

        // 프래그먼트(#)는 서버로 전송되지 않아 접속 로그와 Referer에 토큰이 남지 않음
        String targetUrl = redirectUriResolver.resolve(request) + "#token=" + token;
        getRedirectStrategy().sendRedirect(request, response, targetUrl);
    }
}
