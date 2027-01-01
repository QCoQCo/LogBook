package com.skull.logbook.security.oauth2;

import com.skull.logbook.constant.AuthProvider;
import com.skull.logbook.constant.Role;
import com.skull.logbook.entity.Blog;
import com.skull.logbook.entity.User;
import com.skull.logbook.repository.BlogRepository;
import com.skull.logbook.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CustomOAuth2UserServiceTest {

    private UserRepository userRepository;
    private BlogRepository blogRepository;
    private CustomOAuth2UserService service;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        blogRepository = mock(BlogRepository.class);
        when(userRepository.save(any(User.class))).thenAnswer(call -> call.getArgument(0));
        service = new CustomOAuth2UserService(userRepository, blogRepository);
    }

    @Test
    void newUserGetsBlogAndUniqueNickName() {
        when(userRepository.existsByNickName("홍길동")).thenReturn(true);

        User user = service.findOrCreateUser(AuthProvider.GOOGLE, google("a@example.com"));

        assertThat(user.getNickName()).startsWith("홍길동_");
        verify(blogRepository).save(any(Blog.class));
    }

    @Test
    void signupWithoutEmailIsRejected() {
        assertThatThrownBy(() -> service.findOrCreateUser(AuthProvider.GOOGLE, google(null)))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        e -> assertThat(e.getError().getErrorCode()).isEqualTo("email_required"));
        verify(userRepository, never()).save(any());
    }

    @Test
    void deletedUserCannotLogin() {
        User deleted = User.builder().id(7L).loginId("google_1").role(Role.USER).build();
        deleted.softDelete();
        when(userRepository.findByProviderAndProviderId(AuthProvider.GOOGLE, "1")).thenReturn(Optional.of(deleted));

        assertThatThrownBy(() -> service.findOrCreateUser(AuthProvider.GOOGLE, google("a@example.com")))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        e -> assertThat(e.getError().getErrorCode()).isEqualTo("account_blocked"));
    }

    private static OAuth2UserInfo google(String email) {
        return new GoogleUserInfo(email == null
                ? Map.of("sub", "1", "name", "홍길동")
                : Map.of("sub", "1", "name", "홍길동", "email", email));
    }
}
