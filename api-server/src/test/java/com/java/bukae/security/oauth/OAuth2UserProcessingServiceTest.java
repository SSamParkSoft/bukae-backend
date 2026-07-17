package com.java.bukae.security.oauth;

import com.java.bukae.security.oauth.dto.OAuthAttributes;
import com.java.bukae.user.entity.account.AccountIdentityTombstone;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.AccountIdentityTombstoneRepository;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.account.AccountIdentityHasher;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OAuth2UserProcessingServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private AccountIdentityTombstoneRepository tombstoneRepository;
    @Mock
    private AccountIdentityHasher identityHasher;
    @Mock
    private AccountLifecycleFence lifecycleFence;

    @Test
    void activeExactIdentity_isUpdatedWithoutEmailOrTombstoneLookup() {
        OAuth2UserProcessingService service = service();
        OAuthAttributes attributes = attributes("google", "subject-1", "user@example.com");
        User existing = User.builder()
                .id(java.util.UUID.randomUUID())
                .email(attributes.email())
                .name("Old name")
                .provider("google")
                .providerId("subject-1")
                .status(UserStatus.ACTIVE)
                .build();
        given(userRepository.findIdByProviderAndProviderId("google", "subject-1"))
                .willReturn(Optional.of(existing.getId()));
        given(userRepository.findByIdForUpdate(existing.getId()))
                .willReturn(Optional.of(existing));

        assertThat(service.processUser(attributes)).isSameAs(existing);

        verify(userRepository, never()).findIdByEmail(any());
        verify(tombstoneRepository, never()).findByProviderAndProviderSubjectHash(any(), any());
        verify(userRepository, never()).save(any());
        var order = inOrder(lifecycleFence, userRepository);
        order.verify(lifecycleFence).lock(existing.getId());
        order.verify(userRepository).findByIdForUpdate(existing.getId());
    }

    @Test
    void activeSameEmailWithDifferentIdentity_isRejectedBeforeTombstoneLookup() {
        OAuth2UserProcessingService service = service();
        OAuthAttributes attributes = attributes("google", "subject-2", "user@example.com");
        User existing = User.builder()
                .id(java.util.UUID.randomUUID())
                .email(attributes.email())
                .name("Existing")
                .provider("google")
                .providerId("subject-1")
                .status(UserStatus.ACTIVE)
                .build();
        given(userRepository.findIdByProviderAndProviderId("google", "subject-2"))
                .willReturn(Optional.empty());
        given(userRepository.findIdByEmail(attributes.email())).willReturn(Optional.of(existing.getId()));
        given(userRepository.findByIdForUpdate(existing.getId())).willReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.processUser(attributes))
                .isInstanceOf(OAuth2AuthenticationException.class)
                .hasMessageContaining("이미 google 계정으로 가입되어 있는 이메일입니다.");

        verify(tombstoneRepository, never()).findByProviderAndProviderSubjectHash(any(), any());
        verify(userRepository, never()).save(any());
    }

    @Test
    void tombstonedIdentity_createsFreshIneligibleUser() {
        OAuth2UserProcessingService service = service();
        OAuthAttributes attributes = attributes("google", "subject-1", "new@example.com");
        given(userRepository.findIdByProviderAndProviderId("google", "subject-1"))
                .willReturn(Optional.empty());
        given(userRepository.findIdByEmail(attributes.email())).willReturn(Optional.empty());
        given(identityHasher.hash("google", "subject-1")).willReturn("hashed-subject");
        given(tombstoneRepository.findByProviderAndProviderSubjectHash("google", "hashed-subject"))
                .willReturn(Optional.of(AccountIdentityTombstone.builder().build()));
        given(userRepository.save(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));

        User created = service.processUser(attributes);

        assertThat(created.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(created.isBetaInitialGrantEligible()).isFalse();
        assertThat(created.getProvider()).isEqualTo("google");
        assertThat(created.getProviderId()).isEqualTo("subject-1");
        verify(userRepository).save(created);
    }

    @Test
    void withdrawnIdentityRow_isNeverRevived() {
        OAuth2UserProcessingService service = service();
        OAuthAttributes attributes = attributes("google", "subject-1", "new@example.com");
        User withdrawn = User.builder()
                .id(java.util.UUID.randomUUID())
                .email("withdrawn@example.com")
                .name("Withdrawn")
                .provider("google")
                .providerId("subject-1")
                .status(UserStatus.WITHDRAWN)
                .build();
        given(userRepository.findIdByProviderAndProviderId("google", "subject-1"))
                .willReturn(Optional.of(withdrawn.getId()));
        given(userRepository.findByIdForUpdate(withdrawn.getId()))
                .willReturn(Optional.of(withdrawn));
        given(userRepository.findIdByEmail(attributes.email())).willReturn(Optional.empty());
        given(identityHasher.hash("google", "subject-1")).willReturn("hashed-subject");
        given(tombstoneRepository.findByProviderAndProviderSubjectHash("google", "hashed-subject"))
                .willReturn(Optional.of(AccountIdentityTombstone.builder().build()));
        given(userRepository.save(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));

        User created = service.processUser(attributes);

        assertThat(created).isNotSameAs(withdrawn);
        assertThat(created.isBetaInitialGrantEligible()).isFalse();
        verify(userRepository).save(created);
    }

    @Test
    void nonTombstonedIdentity_createsEligibleUser() {
        OAuth2UserProcessingService service = service();
        OAuthAttributes attributes = attributes("google", "subject-2", "new@example.com");
        given(userRepository.findIdByProviderAndProviderId("google", "subject-2"))
                .willReturn(Optional.empty());
        given(userRepository.findIdByEmail(attributes.email())).willReturn(Optional.empty());
        given(identityHasher.hash("google", "subject-2")).willReturn("hashed-subject");
        given(tombstoneRepository.findByProviderAndProviderSubjectHash("google", "hashed-subject"))
                .willReturn(Optional.empty());
        given(userRepository.save(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));

        User created = service.processUser(attributes);

        assertThat(created.isBetaInitialGrantEligible()).isTrue();
        verify(userRepository).save(created);
    }

    @Test
    void tombstoneLookupFailure_failsClosedWithoutCreatingUser() {
        OAuth2UserProcessingService service = service();
        OAuthAttributes attributes = attributes("google", "subject-1", "new@example.com");
        given(userRepository.findIdByProviderAndProviderId("google", "subject-1"))
                .willReturn(Optional.empty());
        given(userRepository.findIdByEmail(attributes.email())).willReturn(Optional.empty());
        given(identityHasher.hash("google", "subject-1")).willReturn("hashed-subject");
        given(tombstoneRepository.findByProviderAndProviderSubjectHash("google", "hashed-subject"))
                .willThrow(new IllegalStateException("database unavailable"));

        assertThatThrownBy(() -> service.processUser(attributes))
                .isInstanceOf(IllegalStateException.class);

        verify(userRepository, never()).save(any());
    }

    private OAuth2UserProcessingService service() {
        return new OAuth2UserProcessingService(userRepository, tombstoneRepository, identityHasher, lifecycleFence);
    }

    private OAuthAttributes attributes(String provider, String providerId, String email) {
        return OAuthAttributes.builder()
                .provider(provider)
                .providerId(providerId)
                .name("New user")
                .email(email)
                .picture("https://example.test/avatar.png")
                .attributes(java.util.Map.of("sub", providerId))
                .nameAttributeKey("sub")
                .build();
    }
}
