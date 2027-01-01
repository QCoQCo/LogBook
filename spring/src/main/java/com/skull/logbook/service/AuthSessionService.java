package com.skull.logbook.service;

import com.skull.logbook.entity.AuthSession;
import com.skull.logbook.entity.User;
import com.skull.logbook.repository.AuthSessionRepository;
import com.skull.logbook.repository.UserRepository;
import com.skull.logbook.security.JwtTokenProvider;
import com.skull.logbook.security.PrincipalDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.UUID;

/** refresh 토큰 세션 관리. 일반 로그인과 소셜 로그인이 함께 쓴다. */
@Service
@Transactional
@RequiredArgsConstructor
public class AuthSessionService {

    private static final long IDLE_HOURS = 72;
    private static final long ABSOLUTE_DAYS = 7;
    // 여러 탭이 같은 쿠키로 동시에 갱신하면 늦게 온 요청은 방금 교체된 토큰을 들고 있다
    private static final long ROTATION_GRACE_SECONDS = 30;

    private final AuthSessionRepository authSessionRepository;
    private final UserRepository userRepository;
    private final JwtTokenProvider jwtTokenProvider;

    /** refreshToken이 null이면 쿠키를 바꾸지 않는다. */
    public record RefreshResult(String accessToken, String refreshToken) {
    }

    /** 새 세션을 만들고 refresh 토큰 원문을 반환한다. DB에는 해시만 저장한다. */
    public String createSession(Long userId) {
        String refreshToken = UUID.randomUUID().toString();
        save(userId, refreshToken, LocalDateTime.now().plusDays(ABSOLUTE_DAYS));
        return refreshToken;
    }

    /** access 토큰을 새로 발급하고 refresh 토큰을 교체한다. */
    public RefreshResult refresh(String refreshToken) {
        AuthSession session = authSessionRepository.findByRefreshTokenHash(hash(refreshToken))
                .orElseThrow(() -> new IllegalArgumentException("유효하지 않은 리프레시 토큰입니다."));
        if (session.isExpired()) {
            throw new IllegalArgumentException("만료된 세션입니다.");
        }
        User user = userRepository.findById(session.getUserId())
                .orElseThrow(() -> new IllegalArgumentException("존재하지 않는 사용자입니다."));
        if (user.isDeleted() || user.isSuspended()) {
            throw new IllegalArgumentException("사용할 수 없는 계정입니다.");
        }

        if (session.getRevokedAt() != null) {
            boolean justReplaced = session.getReplacedBySessionId() != null
                    && session.getRevokedAt().isAfter(LocalDateTime.now().minusSeconds(ROTATION_GRACE_SECONDS));
            if (!justReplaced) {
                throw new IllegalArgumentException("폐기된 세션입니다.");
            }
            return new RefreshResult(createAccessToken(user), null);
        }

        String newRefreshToken = UUID.randomUUID().toString();
        // 최대 수명(7일)은 처음 로그인한 시각 기준으로 유지
        AuthSession next = save(user.getId(), newRefreshToken, session.getAbsoluteExpiresAt());
        if (authSessionRepository.replace(session.getId(), next.getId(), LocalDateTime.now()) == 0) {
            // 동시에 온 다른 요청이 먼저 교체함
            authSessionRepository.delete(next);
            return new RefreshResult(createAccessToken(user), null);
        }
        return new RefreshResult(createAccessToken(user), newRefreshToken);
    }

    public void revoke(String refreshToken) {
        authSessionRepository.findByRefreshTokenHash(hash(refreshToken)).ifPresent(AuthSession::revoke);
    }

    public void deleteAll(Long userId) {
        authSessionRepository.deleteByUserId(userId);
    }

    private AuthSession save(Long userId, String refreshToken, LocalDateTime absoluteExpiresAt) {
        LocalDateTime now = LocalDateTime.now();
        return authSessionRepository.save(AuthSession.builder()
                .userId(userId)
                .refreshTokenHash(hash(refreshToken))
                .issuedAt(now)
                .lastUserAt(now)
                .idleExpiredAt(now.plusHours(IDLE_HOURS))
                .absoluteExpiresAt(absoluteExpiresAt)
                .build());
    }

    private String createAccessToken(User user) {
        PrincipalDetails principal = new PrincipalDetails(user);
        return jwtTokenProvider.createToken(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    private static String hash(String token) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not found", e);
        }
    }
}
