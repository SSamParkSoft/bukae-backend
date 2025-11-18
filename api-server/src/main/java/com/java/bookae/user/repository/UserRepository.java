package com.java.bookae.user.repository;

import com.java.bookae.user.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * {@link User} 엔티티에 대한 데이터베이스 접근을 처리하는 리포지토리 인터페이스입니다.
 * Spring Data JPA의 {@link JpaRepository}를 상속받아 기본적인 CRUD 기능을 제공합니다.
 */
@Repository // Spring Data JPA 리포지토리임을 나타냅니다.
public interface UserRepository extends JpaRepository<User, UUID> {

    /**
     * 주어진 이메일을 가진 사용자를 조회합니다.
     * @param email 조회할 사용자의 이메일
     * @return 해당 이메일을 가진 {@link User} 엔티티를 포함하는 {@link Optional}, 없으면 {@link Optional#empty()}
     */
    Optional<User> findByEmail(String email);

    /**
     * 주어진 이메일을 가진 사용자가 존재하는지 확인합니다.
     * @param email 확인할 이메일
     * @return 해당 이메일을 가진 사용자가 존재하면 true, 그렇지 않으면 false
     */
    boolean existsByEmail(String email);
}
