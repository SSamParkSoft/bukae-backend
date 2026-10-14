package com.java.bukae.project.repository;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class CombinedHistoryPageTest {
    private record Key(String type, UUID id, LocalDateTime at) implements CombinedHistoryKeyProjection {
        public String getItemType() { return type; }
        public UUID getItemId() { return id; }
        public LocalDateTime getOccurredAt() { return at; }
    }
    @Test void mergeKeepsPostgresOrderAndOneLookahead() {
        LocalDateTime date = LocalDateTime.of(2026, 10, 14, 0, 0);
        UUID low = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID high = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
        List<CombinedHistoryKeyProjection> keys = List.of(new Key("REFERENCE", low, null),
                new Key("REFERENCE", high, date), new Key("REFERENCE", low, date),
                new Key("COMMON", high, date), new Key("PROJECT", low, date.minusSeconds(1)));
        assertThat(CombinedHistoryPage.merge(keys, "NEWEST", 2)).extracting(CombinedHistoryKeyProjection::getItemId)
                .containsExactly(high, low, high);
        assertThat(CombinedHistoryPage.merge(keys, "OLDEST", 20)).extracting(CombinedHistoryKeyProjection::getItemType)
                .containsExactly("PROJECT", "COMMON", "REFERENCE", "REFERENCE", "REFERENCE");
        assertThat(CombinedHistoryPage.merge(List.of(), "NEWEST", 20)).isEmpty();
    }
    @Test void firstPageHydratesOnlyVisibleTypesAndKeepsLookaheadOut() {
        CombinedHistoryQueryRepository repo = mock(CombinedHistoryQueryRepository.class, CALLS_REAL_METHODS);
        UUID user = UUID.randomUUID();LocalDateTime now = LocalDateTime.of(2026, 10, 14, 0, 0);
        List<CombinedHistoryKeyProjection> keys = new ArrayList<>();
        for (int i = 0; i < 21; i++) keys.add(new Key("REFERENCE", UUID.randomUUID(), now.minusSeconds(i)));
        when(repo.findReferenceHistoryKeys(user, null, null, null, "NEWEST", 21)).thenReturn(keys);
        List<UUID> ids = keys.subList(0,20).stream().map(CombinedHistoryKeyProjection::getItemId).toList();
        List<CombinedHistoryRowProjection> rows = ids.reversed().stream().map(id -> {
            CombinedHistoryRowProjection row = mock(CombinedHistoryRowProjection.class);
            when(row.getItemType()).thenReturn("REFERENCE");when(row.getItemId()).thenReturn(id);return row;
        }).toList();
        when(repo.hydrateReferenceHistory(user, ids, true)).thenReturn(rows);
        var result = repo.findCombinedHistory(user, null, "NEWEST", false, now, PageRequest.of(0,20));
        assertThat(result.hasNext()).isTrue();
        assertThat(result.getContent()).extracting(CombinedHistoryRowProjection::getItemId).containsExactlyElementsOf(ids);
        verify(repo).setCombinedHistorySnapshot();
        verify(repo, never()).hydrateProjectHistory(any(), any(), anyBoolean());
        verify(repo, never()).hydrateCommonHistory(any(), any(), anyBoolean());
        verify(repo, never()).findCombinedHistoryPage(any(), any(), any(), any(), any(), anyBoolean(), any(), any(), anyLong());
    }

    @Test void filtersDeeperLargeAndUnpagedRequestsKeepOriginalSingleQuery() {
        UUID user = UUID.randomUUID();
        UUID category = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026,10,14,0,0);
        record Request(String platform, UUID category, String type, String sort,
                       org.springframework.data.domain.Pageable pageable) {}
        for (Request request : List.of(new Request("YOUTUBE",null,null,"NEWEST",PageRequest.of(0,20)),
                new Request(null,category,null,"NEWEST",PageRequest.of(0,20)),
                new Request(null,null,"REFERENCE","NEWEST",PageRequest.of(0,20)),
                new Request(null,null,null,"NEWEST",PageRequest.of(1,20)),
                new Request(null,null,null,"NEWEST",PageRequest.of(0,21)),
                new Request(null,null,null,"other",PageRequest.of(0,20)),
                new Request(null,null,null,"NEWEST",org.springframework.data.domain.Pageable.unpaged()))) {
            CombinedHistoryQueryRepository repo = mock(CombinedHistoryQueryRepository.class, CALLS_REAL_METHODS);
            var result = repo.findCombinedHistory(user,request.platform(),request.sort(),request.category(),
                    request.type(),false,now,request.pageable());
            assertThat(result.getContent()).isEmpty();
            verify(repo).findCombinedHistoryPage(user,request.platform(),request.sort(),request.category(),request.type(),
                    false,now,request.pageable().isPaged()?request.pageable().getPageSize():null,
                    request.pageable().isPaged()?request.pageable().getOffset():0);
            verify(repo,never()).setCombinedHistorySnapshot();
        }
    }
}
