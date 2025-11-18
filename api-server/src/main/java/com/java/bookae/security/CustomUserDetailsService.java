package com.java.bookae.security;

import com.java.bookae.user.entity.User;
import com.java.bookae.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Spring Security에서 사용자 정보를 로드하는 역할을 담당하는 서비스입니다.
 * UserDetailsService 인터페이스를 구현하여 사용자 인증 과정에서 사용됩니다.
 */
@Service // Spring 서비스 빈으로 등록합니다.
@RequiredArgsConstructor // final 필드에 대한 생성자를 자동으로 생성합니다.
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository; // 사용자 정보 조회를 위한 Repository 주입

    /**
     * 사용자 이메일을 기반으로 사용자 정보를 로드합니다.
     * Spring Security의 AuthenticationManager가 사용자 인증 시 호출하는 핵심 메서드입니다.
     * @param email 사용자 이메일 (여기서는 username으로 사용됨)
     * @return UserDetails 인터페이스를 구현한 사용자 객체
     * @throws UsernameNotFoundException 해당 이메일의 사용자를 찾을 수 없을 경우 발생
     */
    @Override
    @Transactional(readOnly = true) // 읽기 전용 트랜잭션으로 설정하여 성능 최적화
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        // UserRepository를 사용하여 이메일로 사용자를 조회합니다.
        // 사용자를 찾지 못하면 UsernameNotFoundException을 발생시킵니다.
        User user = userRepository.findByEmail(email)
                .orElseThrow(() ->
                        new UsernameNotFoundException("User not found with email : " + email)
                );

        return user; // 조회된 사용자 객체를 반환합니다. (User 엔티티가 UserDetails를 구현)
    }

    /**
     * 사용자 ID를 기반으로 사용자 정보를 로드합니다.
     * JWT 토큰에서 추출한 사용자 ID를 사용하여 인증 정보를 구성할 때 JwtTokenProvider에서 호출됩니다.
     * @param id 사용자 고유 ID
     * @return UserDetails 인터페이스를 구현한 사용자 객체
     * @throws UsernameNotFoundException 해당 ID의 사용자를 찾을 수 없을 경우 발생
     */
    @Transactional(readOnly = true) // 읽기 전용 트랜잭션으로 설정하여 성능 최적화
    public UserDetails loadUserById(UUID id) {
        // UserRepository를 사용하여 ID로 사용자를 조회합니다.
        // 사용자를 찾지 못하면 UsernameNotFoundException을 발생시킵니다.
        return userRepository.findById(id).orElseThrow(
                () -> new UsernameNotFoundException("User not found with id : " + id)
        );
    }
}
