package com.skull.logbook.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.skull.logbook.constant.AuthProvider;
import com.skull.logbook.constant.Role;
import com.skull.logbook.entity.User;

import java.time.LocalDateTime;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    /** 전체 사용자 목록용 (Blog N+1 방지 - User 엔티티 미로드). limit로 조회 수 제한. */
    @Query("SELECT u.id AS id, u.loginId AS loginId, u.nickName AS nickName, u.userEmail AS userEmail, u.profilePhoto AS profilePhoto, u.introduction AS introduction, u.role AS role, u.suspendedUntil AS suspendedUntil FROM User u WHERE u.deletedAt IS NULL")
    List<UserListProjection> findAllForUserList(Pageable pageable);

    interface UserListProjection {
        Long getId();
        String getLoginId();
        String getNickName();
        String getUserEmail();
        String getProfilePhoto();
        String getIntroduction();
        Role getRole();
        LocalDateTime getSuspendedUntil();
    }

    /** id, nickName만 조회 (Blog N+1 방지) */
    @Query("SELECT u.id AS id, u.nickName AS nickName FROM User u WHERE u.id IN :ids")
    List<UserIdNickNameProjection> findIdAndNickNameByIdIn(@Param("ids") List<Long> ids);

    /** id, nickName, loginId 조회 (PostResponseDto authorLoginId용) */
    @Query("SELECT u.id AS id, u.nickName AS nickName, u.loginId AS loginId FROM User u WHERE u.id IN :ids")
    List<UserIdNickNameLoginIdProjection> findIdNickNameLoginIdByIdIn(@Param("ids") List<Long> ids);

    interface UserIdNickNameProjection {
        Long getId();
        String getNickName();
    }

    interface UserIdNickNameLoginIdProjection {
        Long getId();
        String getNickName();
        String getLoginId();
    }

    /** loginId로 UserResponseDto용 projection 조회 (Blog N+1 방지) */
    @Query("SELECT u.id AS id, u.loginId AS loginId, u.nickName AS nickName, u.userEmail AS userEmail, u.profilePhoto AS profilePhoto, u.introduction AS introduction, u.role AS role, u.suspendedUntil AS suspendedUntil FROM User u WHERE u.loginId = :loginId AND u.deletedAt IS NULL")
    Optional<UserListProjection> findForUserResponseByLoginId(@Param("loginId") String loginId);

    /** 공개 프로필 여러 건 조회 (Blog N+1 방지) */
    @Query("SELECT u.id AS id, u.loginId AS loginId, u.nickName AS nickName, u.profilePhoto AS profilePhoto, u.introduction AS introduction FROM User u WHERE (u.id IN :ids OR u.loginId IN :loginIds) AND u.deletedAt IS NULL")
    List<UserListProjection> findForUserResponseByIdInOrLoginIdIn(@Param("ids") List<Long> ids, @Param("loginIds") List<String> loginIds);

    /** 삭제되거나 정지된 회원이 아닌지 확인 (로그인된 요청마다 호출되므로 엔티티를 읽지 않음) */
    @Query("SELECT COUNT(u) > 0 FROM User u WHERE u.id = :id AND u.deletedAt IS NULL "
            + "AND (u.suspendedUntil IS NULL OR u.suspendedUntil <= :now)")
    boolean existsActiveById(@Param("id") Long id, @Param("now") LocalDateTime now);

    Optional<User> findByLoginId(String loginId);

    List<User> findByUserEmail(String userEmail);

    boolean existsByUserEmail(String userEmail);

    boolean existsByLoginId(String loginId);

    boolean existsByNickName(String nickName);

    Optional<User> findByUserEmailAndNickName(String userEmail, String nickName);

    Optional<User> findByLoginIdAndUserEmailAndNickName(String loginId, String userEmail, String nickName);

    Optional<User> findByLoginIdAndUserEmail(String loginId, String userEmail);

    Optional<User> findByProviderAndProviderId(AuthProvider provider, String providerId);
}
