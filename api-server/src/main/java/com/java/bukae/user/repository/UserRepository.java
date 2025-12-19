package com.java.bukae.user.repository;

import com.java.bukae.user.entity.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    /**
     * 이메일 중복 검사 시 사용 (Count Query 최적화)
     */
    boolean existsByEmail(String email);

    /*
     * 1. 단순 조회용 (User 정보만 필요할 때)
     */
    Optional<User> findByEmail(String email);

    /*
     * 2. 로그인/인증용 (Performance Tuning)
     */
    @EntityGraph(attributePaths = "roles") // User 엔티티에 정의된 List<Role> roles 필드명
    Optional<User> findWithRolesByEmail(String email);

    @EntityGraph(attributePaths = "roles") // ✅ ID 기반 조회를 위해 추가
    Optional<User> findWithRolesById(UUID id);
}