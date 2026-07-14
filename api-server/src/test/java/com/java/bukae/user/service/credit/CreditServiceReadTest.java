package com.java.bukae.user.service.credit;

import com.java.bukae.user.entity.credit.CreditHistory;
import com.java.bukae.user.repository.credit.CreditHistoryRepository;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class CreditServiceReadTest {
    @Test
    void history_shouldForceCreatedAtAndIdDescending() {
        CreditHistoryRepository history = mock(CreditHistoryRepository.class);
        CreditService service = new CreditService(
                mock(UserCreditRepository.class),
                history,
                mock(CreditCostPolicy.class),
                mock(BetaCreditGrantService.class),
                mock(CreditLedgerService.class),
                mock(CreditAccountQueryService.class));
        UUID userId = UUID.randomUUID();
        LocalDateTime from = LocalDateTime.of(2026, 1, 1, 0, 0);
        Pageable callerPage = PageRequest.of(2, 15, Sort.by("amount").ascending());
        Page<CreditHistory> empty = new PageImpl<>(List.of());
        org.mockito.BDDMockito.given(history.findByUserIdAndCreatedAtAfter(
                eq(userId), eq(from), org.mockito.ArgumentMatchers.any(Pageable.class))).willReturn(empty);

        service.getHistory(userId, callerPage, from);

        org.mockito.ArgumentCaptor<Pageable> captor = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(history).findByUserIdAndCreatedAtAfter(eq(userId), eq(from), captor.capture());
        assertThat(captor.getValue().getPageNumber()).isEqualTo(2);
        assertThat(captor.getValue().getPageSize()).isEqualTo(15);
        assertThat(captor.getValue().getSort().getOrderFor("createdAt").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(captor.getValue().getSort().getOrderFor("id").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(captor.getValue().getSort().getOrderFor("amount")).isNull();
    }
}
