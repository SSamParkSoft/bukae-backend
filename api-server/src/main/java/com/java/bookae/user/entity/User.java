package com.java.bookae.user.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 사용자 정보를 나타내는 JPA 엔티티 클래스입니다.
 * Spring Security의 UserDetails 인터페이스을 구현하여 인증 및 인가 과정에서 사용됩니다.
 */
@Entity // JPA 엔티티임을 나타냅니다.
@Table(name = "users") // 데이터베이스 테이블 이름을 "users"로 지정합니다.
@Getter // Lombok을 사용하여 모든 필드에 대한 getter 메서드를 자동 생성합니다.
@Setter // Lombok을 사용하여 모든 필드에 대한 setter 메서드를 자동 생성합니다.
@Builder // Lombok을 사용하여 빌더 패턴을 자동으로 생성합니다.
@NoArgsConstructor(access = AccessLevel.PROTECTED) // JPA 요구사항: 기본 생성자 (protected 접근 제한)
@AllArgsConstructor(access = AccessLevel.PRIVATE) // 빌더 패턴을 위한 모든 필드를 포함하는 생성자 (private 접근 제한)
@EntityListeners(AuditingEntityListener.class) // JPA Auditing을 활성화하여 생성/수정 시간을 자동으로 관리합니다.
public class User implements UserDetails { // Spring Security의 UserDetails 인터페이스 구현

    @Id // 기본 키(Primary Key)임을 나타냅니다.
    @GeneratedValue(strategy = GenerationType.UUID) // UUID를 기본 키로 사용하고, 자동으로 생성합니다.
    @Column(columnDefinition = "uuid") // 데이터베이스 컬럼 타입을 uuid로 명시합니다 (PostgreSQL 호환).
    private UUID id; // 사용자 고유 ID

    @Column(nullable = false, unique = true) // null을 허용하지 않으며, 유일한 값이어야 합니다.
    private String email; // 사용자 이메일 (로그인 ID로 사용)

    @Column(nullable = false) // null을 허용하지 않습니다.
    private String password; // 사용자 비밀번호 (암호화되어 저장)

    @Column(nullable = false) // null을 허용하지 않습니다.
    private String name; // 사용자 이름

    @ElementCollection(fetch = FetchType.EAGER) // 컬렉션 타입 필드를 엔티티와 함께 로드합니다.
    @Builder.Default // 빌더 사용 시 기본값을 지정합니다.
    private List<String> roles = new ArrayList<>(); // 사용자의 권한 목록 (예: "ROLE_USER", "ROLE_ADMIN")

    @CreatedDate // 엔티티가 생성될 때 자동으로 시간이 기록됩니다.
    @Column(updatable = false) // 생성 시간은 업데이트되지 않습니다.
    private LocalDateTime createdAt; // 생성 시간

    @LastModifiedDate // 엔티티가 마지막으로 수정될 때 자동으로 시간이 기록됩니다.
    private LocalDateTime updatedAt; // 수정 시간

    /**
     * 사용자의 권한 목록을 반환합니다.
     * Spring Security에서 인가(Authorization)를 처리하는 데 사용됩니다.
     * @return 사용자의 권한 목록 (GrantedAuthority 객체 컬렉션)
     */
    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        // 저장된 문자열 형태의 역할을 SimpleGrantedAuthority 객체로 변환하여 반환합니다.
        return this.roles.stream()
                .map(SimpleGrantedAuthority::new)
                .collect(Collectors.toList());
    }

    /**
     * 사용자의 비밀번호를 반환합니다.
     * Spring Security에서 인증(Authentication) 과정 중 비밀번호를 검증하는 데 사용됩니다.
     * @return 사용자의 암호화된 비밀번호
     */
    @Override
    public String getPassword() {
        return password;
    }

    /**
     * 사용자의 사용자명(ID)을 반환합니다.
     * Spring Security에서 사용자를 식별하는 데 사용됩니다. 여기서는 이메일을 사용자명으로 사용합니다.
     * @return 사용자의 이메일
     */
    @Override
    public String getUsername() {
        return email;
    }

    /**
     * 계정 만료 여부를 반환합니다.
     * true는 만료되지 않았음을 의미합니다. (만료되지 않은 계정)
     * @return 항상 true (만료 기능이 구현되지 않았으므로)
     */
    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    /**
     * 계정 잠금 여부를 반환합니다.
     * true는 잠금되지 않았음을 의미합니다. (잠금되지 않은 계정)
     * @return 항상 true (잠금 기능이 구현되지 않았으므로)
     */
    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    /**
     * 자격 증명(비밀번호) 만료 여부를 반환합니다.
     * true는 만료되지 않았음을 의미합니다. (만료되지 않은 자격 증명)
     * @return 항상 true (자격 증명 만료 기능이 구현되지 않았으므로)
     */
    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    /**
     * 계정 활성화 여부를 반환합니다.
     * true는 활성화되었음을 의미합니다. (활성화된 계정)
     * @return 항상 true (활성화/비활성화 기능이 구현되지 않았으므로)
     */
    @Override
    public boolean isEnabled() {
        return true;
    }
}
