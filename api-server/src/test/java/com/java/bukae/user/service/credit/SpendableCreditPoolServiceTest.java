package com.java.bukae.user.service.credit;

import com.java.bukae.user.entity.credit.CreditBucket;
import com.java.bukae.user.entity.credit.CreditBucketType;
import com.java.bukae.user.repository.credit.SpendableCreditPoolRepository;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class SpendableCreditPoolServiceTest {
    @Test void readAndLockUseTheirDedicatedPredicatePaths() {
        SpendableCreditPoolRepository repository = mock(SpendableCreditPoolRepository.class);
        SpendableCreditPoolService service = new SpendableCreditPoolService(repository);
        UUID userId = UUID.randomUUID(); LocalDateTime now = LocalDateTime.of(2026, 8, 24, 12, 0);
        CreditBucket bucket = CreditBucket.builder().bucketId(UUID.randomUUID()).userId(userId)
                .bucketType(CreditBucketType.TOP_UP).grantKey("topup:v1:test").grantedAmount(5800L)
                .availableAmount(5800L).reservedAmount(0L).grantedAt(now).build();
        given(repository.findSpendable(userId, now)).willReturn(List.of(bucket));
        given(repository.findSpendableForUpdate(userId, now)).willReturn(List.of(bucket));
        assertThat(service.balance(userId, now)).isEqualTo(5800L);
        assertThat(service.lock(userId, now)).containsExactly(bucket);
    }
}
