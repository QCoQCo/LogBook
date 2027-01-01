package com.skull.logbook.repository;

import com.skull.logbook.entity.AuthSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface AuthSessionRepository extends JpaRepository<AuthSession, Long> {
    Optional<AuthSession> findByRefreshTokenHash(String refreshTokenHash);

    void deleteByUserId(Long userId);

    /** 아직 폐기되지 않은 세션만 교체 처리한다. 동시에 호출돼도 한 번만 1을 반환한다. */
    @Modifying
    @Query("UPDATE AuthSession s SET s.revokedAt = :now, s.replacedBySessionId = :nextId "
            + "WHERE s.id = :id AND s.revokedAt IS NULL")
    int replace(@Param("id") Long id, @Param("nextId") Long nextId, @Param("now") LocalDateTime now);
}
