package com.skull.logbook.service;

import com.skull.logbook.entity.AuthSession;
import com.skull.logbook.entity.User;
import com.skull.logbook.repository.AuthSessionRepository;
import com.skull.logbook.repository.UserRepository;
import com.skull.logbook.security.JwtTokenProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthSessionServiceTest {

    private AuthSessionRepository repository;
    private User user;
    private AuthSession session;
    private AuthSessionService service;

    @BeforeEach
    void setUp() {
        repository = mock(AuthSessionRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        JwtTokenProvider jwtTokenProvider = mock(JwtTokenProvider.class);
        user = User.builder().id(7L).loginId("user").role(com.skull.logbook.constant.Role.USER).build();
        session = session(null, null);
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));
        when(jwtTokenProvider.createToken(any())).thenReturn("access");
        when(repository.findByRefreshTokenHash(anyString())).thenAnswer(call -> Optional.of(session));
        when(repository.save(any(AuthSession.class))).thenAnswer(call -> call.getArgument(0));
        when(repository.replace(eq(1L), any(), any())).thenReturn(1);
        service = new AuthSessionService(repository, userRepository, jwtTokenProvider);
    }

    @Test
    void refreshRotatesToken() {
        AuthSessionService.RefreshResult result = service.refresh("old");

        assertThat(result.accessToken()).isEqualTo("access");
        assertThat(result.refreshToken()).isNotNull().isNotEqualTo("old");
    }

    @Test
    void loggedOutSessionCannotRefresh() {
        service.revoke("old");

        assertThatThrownBy(() -> service.refresh("old")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void justReplacedTokenKeepsCookieForConcurrentTabs() {
        session = session(LocalDateTime.now().minusSeconds(5), 2L);

        assertThat(service.refresh("old")).isEqualTo(new AuthSessionService.RefreshResult("access", null));
    }

    @Test
    void oldReplacedTokenIsRejected() {
        session = session(LocalDateTime.now().minusMinutes(5), 2L);

        assertThatThrownBy(() -> service.refresh("old")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void suspendedOrDeletedUserCannotRefresh() {
        user.suspendUntil(LocalDateTime.now().plusDays(1));
        assertThatThrownBy(() -> service.refresh("old")).isInstanceOf(IllegalArgumentException.class);

        user.suspendUntil(null);
        user.softDelete();
        assertThatThrownBy(() -> service.refresh("old")).isInstanceOf(IllegalArgumentException.class);
    }

    private static AuthSession session(LocalDateTime revokedAt, Long replacedBy) {
        LocalDateTime now = LocalDateTime.now();
        return AuthSession.builder().id(1L).userId(7L).refreshTokenHash("h")
                .issuedAt(now).lastUserAt(now).idleExpiredAt(now.plusDays(3)).absoluteExpiresAt(now.plusDays(7))
                .revokedAt(revokedAt).replacedBySessionId(replacedBy).build();
    }
}
