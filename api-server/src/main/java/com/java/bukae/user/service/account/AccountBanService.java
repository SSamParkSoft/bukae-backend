package com.java.bukae.user.service.account;

import com.java.bukae.security.authstate.AuthStateCoordinator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

/** Internal mutation boundary; deliberately exposes no HTTP administration endpoint. */
@Service
@RequiredArgsConstructor
public class AccountBanService {
    private final AccountLifecycleFence fence;
    private final AuthStateCoordinator authState;

    @Transactional
    public void ban(UUID userId) {
        var user = fence.lockActive(userId);
        authState.preBlock(userId);
        user.banUser();
    }
}
