package com.java.bukae.user.repository;

import com.java.bukae.user.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {

    /**
     * 이메일로 사용자를 조회합니다.
     */
    Optional<User> findByEmail(String email);

    /**
     * 이메일 존재 여부를 확인합니다.
     */
    boolean existsByEmail(String email);
}