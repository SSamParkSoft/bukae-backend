package com.java.bukae.user.repository.account;

import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.account.Role;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * [사용자 리포지토리]
 * <p>
 * 회원(User) 엔티티의 CRUD 및 조회를 담당합니다.
 * </p>
 */
@Repository
public interface UserRepository extends JpaRepository<User, UUID> {

    interface UserAccessState {
        UserStatus getStatus();

        Instant getAccessRevokedAt();
    }

    /**
     * 이메일 중복 검사 (회원가입/프로필 수정 시 사용)
     *
     * @param email 검사할 이메일 주소
     * @return 존재 여부 (true: 이미 가입됨)
     */
    boolean existsByEmail(String email);

    /**
     * 이메일로 사용자 조회
     *
     * @param email 조회할 이메일
     * @return 사용자 엔티티 (Optional)
     */
    Optional<User> findByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :userId")
    Optional<User> findByIdForUpdate(@Param("userId") UUID userId);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select u from User u where u.id = :userId")
    Optional<User> findByIdForShare(@Param("userId") UUID userId);

    @Query("select u.id from User u where u.provider = :provider and u.providerId = :providerId")
    Optional<UUID> findIdByProviderAndProviderId(@Param("provider") String provider,
                                                   @Param("providerId") String providerId);

    @Query("select u.id from User u where u.email = :email")
    Optional<UUID> findIdByEmail(@Param("email") String email);

    @EntityGraph(attributePaths = "roles")
    Optional<User> findWithRolesByProviderAndProviderId(String provider, String providerId);

    @Query("select u.betaTrialEligible from User u where u.id = :userId")
    Optional<Boolean> findBetaTrialEligible(@Param("userId") UUID userId);

    @Query("select u.status as status, u.accessRevokedAt as accessRevokedAt from User u where u.id = :userId")
    Optional<UserAccessState> findAccessState(@Param("userId") UUID userId);

    /**
     * 이메일로 사용자 및 권한(Role) 정보 함께 조회 (Fetch Join)
     * <p>
     * 로그인/인증 시 권한 정보를 함께 로딩하여 N+1 문제를 방지합니다.
     * </p>
     */
    @EntityGraph(attributePaths = "roles")
    Optional<User> findWithRolesByEmail(String email);

    /**
     * ID로 사용자 및 권한 정보 함께 조회
     * <p>
     * JWT 토큰 검증 후 SecurityContext 설정 시 사용될 수 있습니다.
     * </p>
     */
    @EntityGraph(attributePaths = "roles")
    Optional<User> findWithRolesById(UUID id);

    @Query("select count(u) > 0 from User u where u.id = :id and u.status = :status and :role member of u.roles")
    boolean existsWithStatusAndRole(@Param("id") UUID id, @Param("status") UserStatus status, @Param("role") Role role);
}
