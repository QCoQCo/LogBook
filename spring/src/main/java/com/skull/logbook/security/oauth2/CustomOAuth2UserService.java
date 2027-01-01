package com.skull.logbook.security.oauth2;

import com.skull.logbook.constant.AuthProvider;
import com.skull.logbook.entity.Blog;
import com.skull.logbook.entity.User;
import com.skull.logbook.repository.BlogRepository;
import com.skull.logbook.repository.UserRepository;
import com.skull.logbook.security.PrincipalDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
public class CustomOAuth2UserService extends DefaultOAuth2UserService {

    private final UserRepository userRepository;
    private final BlogRepository blogRepository;

    @Override
    @Transactional
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        OAuth2User oAuth2User = super.loadUser(userRequest);

        // 제공자 식별 (google 등)
        String provider = userRequest.getClientRegistration().getRegistrationId();

        OAuth2UserInfo oAuth2UserInfo = null;
        if (provider.equals("google")) {
            oAuth2UserInfo = new GoogleUserInfo(oAuth2User.getAttributes());
        } else if (provider.equals("kakao")) {
            oAuth2UserInfo = new KakaoUserInfo(oAuth2User.getAttributes());
        } else if (provider.equals("naver")) {
            oAuth2UserInfo = new NaverUserInfo(oAuth2User.getAttributes());
        }

        if (oAuth2UserInfo == null) {
            throw new OAuth2AuthenticationException("지원하지 않는 소셜 로그인입니다.");
        }

        User user = findOrCreateUser(AuthProvider.valueOf(provider.toUpperCase()), oAuth2UserInfo);
        return new PrincipalDetails(user, oAuth2User.getAttributes());
    }

    User findOrCreateUser(AuthProvider provider, OAuth2UserInfo userInfo) {
        String providerId = userInfo.getProviderId();
        String email = userInfo.getEmail();

        // 유저 찾기 또는 생성 (제공자와 제공자 아이디로 고유 식별)
        User user = userRepository.findByProviderAndProviderId(provider, providerId).orElse(null);
        if (user == null) {
            // 이메일은 필수 항목이라, 동의하지 않으면 가입할 수 없음
            if (email == null || email.isBlank()) {
                throw new OAuth2AuthenticationException("email_required");
            }
            user = userRepository.save(User.builder()
                    .loginId(provider.name().toLowerCase() + "_" + providerId) // 소셜 로그인용 유니크 아이디 생성
                    .password(UUID.randomUUID().toString())
                    .nickName(availableNickName(userInfo.getName()))
                    .userEmail(email)
                    .profilePhoto(userInfo.getImageUrl())
                    .provider(provider)
                    .providerId(providerId)
                    .build());
        } else {
            if (user.isDeleted() || user.isSuspended()) {
                throw new OAuth2AuthenticationException("account_blocked");
            }
            // 이미 가입된 유저라면 정보 업데이트 (이메일 등 반영)
            user.updateUserEmail(email);
        }

        // 예전에 블로그 없이 가입된 소셜 회원도 여기서 만들어 줌
        if (blogRepository.findByUserId(user.getId()).isEmpty()) {
            blogRepository.save(Blog.builder().user(user).layout(Blog.DEFAULT_LAYOUT).build());
        }
        return user;
    }

    private String availableNickName(String name) {
        String base = name == null || name.isBlank() ? "user" : name.trim();
        String nickName = base;
        while (userRepository.existsByNickName(nickName)) {
            nickName = base + "_" + ThreadLocalRandom.current().nextInt(1000, 10000);
        }
        return nickName;
    }
}
