package com.skull.logbook.security.oauth2;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Arrays;
import java.util.List;

/** 소셜 로그인이 끝난 뒤 돌아갈 프론트 주소를 허용 목록에서 고른다. */
@Component
public class OAuth2RedirectUriResolver {

    private final List<String> redirectUris;

    public OAuth2RedirectUriResolver(@Value("${app.oauth2.authorized-redirect-uris}") String redirectUris) {
        this.redirectUris = Arrays.stream(redirectUris.split(",")).map(String::trim).toList();
    }

    public String resolve(HttpServletRequest request) {
        String referer = request.getHeader("Referer");
        if (referer != null) {
            for (String uri : redirectUris) {
                // URI의 프로토콜과 호스트 부분이 Referer에 포함되어 있는지 확인
                if (referer.contains(uri.replace("/oauth2/redirect", ""))) {
                    return uri;
                }
            }
        }
        // 동의 화면을 거치면 Referer가 소셜 서비스 주소이므로, 콜백을 받은 호스트와 같은 주소를 고른다
        for (String uri : redirectUris) {
            if (request.getServerName().equalsIgnoreCase(URI.create(uri).getHost())) {
                return uri;
            }
        }
        return redirectUris.get(0);
    }
}
