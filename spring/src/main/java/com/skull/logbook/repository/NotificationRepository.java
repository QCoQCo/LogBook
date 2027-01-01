package com.skull.logbook.repository;

import com.skull.logbook.constant.NotificationType;
import com.skull.logbook.entity.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Page<Notification> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    long countByUserIdAndReadAtIsNull(Long userId);

    boolean existsByUserIdAndTypeAndRelatedIdAndCreatedAtAfter(
            Long userId, NotificationType type, Long relatedId, LocalDateTime after);
}
