package com.java.bukae.project.repository;

import org.springframework.data.domain.Slice;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.UUID;

public interface CombinedHistoryQueryRepository {

    default Slice<CombinedHistoryRowProjection> findCombinedHistory(
            UUID userId,
            String platform,
            String sort,
            boolean enforcementEnabled,
            LocalDateTime now,
            Pageable pageable
    ) {
        return findCombinedHistory(userId, platform, sort, null, null, enforcementEnabled, now, pageable);
    }

    default Slice<CombinedHistoryRowProjection> findCombinedHistory(
            UUID userId,
            String platform,
            String sort,
            UUID categoryId,
            boolean enforcementEnabled,
            LocalDateTime now,
            Pageable pageable
    ) {
        return findCombinedHistory(userId, platform, sort, categoryId, null, enforcementEnabled, now, pageable);
    }

    default Slice<CombinedHistoryRowProjection> findCombinedHistory(
            UUID userId,
            String platform,
            String sort,
            UUID categoryId,
            String itemType,
            boolean enforcementEnabled,
            LocalDateTime now,
            Pageable pageable
    ) {
        if (pageable.isPaged() && pageable.getOffset() == 0 && pageable.getPageSize() <= 20
                && platform == null && categoryId == null && itemType == null
                && ("NEWEST".equals(sort) || "OLDEST".equals(sort))) {
            return findCombinedHistoryFirstPage(userId, sort, enforcementEnabled, now, pageable);
        }
        return findCombinedHistoryFallback(userId, platform, sort, categoryId, itemType, enforcementEnabled, now, pageable);
    }

    default Slice<CombinedHistoryRowProjection> findCombinedHistoryFallback(
            UUID userId, String platform, String sort, UUID categoryId, String itemType,
            boolean enforcementEnabled, LocalDateTime now, Pageable pageable) {
        List<CombinedHistoryRowProjection> rows = findCombinedHistoryPage(
                userId, platform, sort, categoryId, itemType, enforcementEnabled, now,
                pageable.isPaged() ? pageable.getPageSize() : null,
                pageable.isPaged() ? pageable.getOffset() : 0);
        return new SliceImpl<>(rows, pageable, pageable.isPaged() && !rows.isEmpty() && rows.getFirst().getHasNext());
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    default Slice<CombinedHistoryRowProjection> findCombinedHistoryFirstPage(
            UUID userId, String sort, boolean enforcementEnabled, LocalDateTime now, Pageable pageable) {
        if (!pageable.isPaged() || pageable.getOffset() != 0 || pageable.getPageSize() > 20
                || !("NEWEST".equals(sort) || "OLDEST".equals(sort))) {
            throw new IllegalArgumentException("Unsupported history first page");
        }
        // Transaction-local setup is safe with Supavisor transaction pooling.
        setCombinedHistorySnapshot();
        int size = pageable.getPageSize();
        List<CombinedHistoryKeyProjection> candidates = new ArrayList<>();
        candidates.addAll(findProjectHistoryKeys(userId, null, null, null, enforcementEnabled, now, sort, size + 1));
        candidates.addAll(findReferenceHistoryKeys(userId, null, null, null, sort, size + 1));
        candidates.addAll(findCommonHistoryKeys(userId, null, null, null, sort, size + 1));
        List<CombinedHistoryKeyProjection> merged = CombinedHistoryPage.merge(candidates, sort, size);
        boolean hasNext = merged.size() > size;
        List<CombinedHistoryKeyProjection> page = merged.subList(0, Math.min(size, merged.size()));
        Map<String, List<UUID>> ids = page.stream().collect(Collectors.groupingBy(
                CombinedHistoryKeyProjection::getItemType,
                Collectors.mapping(CombinedHistoryKeyProjection::getItemId, Collectors.toList())));
        List<CombinedHistoryRowProjection> rows = new ArrayList<>();
        if (ids.containsKey("PROJECT")) rows.addAll(hydrateProjectHistory(userId, ids.get("PROJECT"), hasNext));
        if (ids.containsKey("REFERENCE")) rows.addAll(hydrateReferenceHistory(userId, ids.get("REFERENCE"), hasNext));
        if (ids.containsKey("COMMON")) rows.addAll(hydrateCommonHistory(userId, ids.get("COMMON"), hasNext));
        Map<String, CombinedHistoryRowProjection> byKey = rows.stream().collect(Collectors.toMap(
                row -> row.getItemType() + ":" + row.getItemId(), row -> row));
        if (byKey.size() != page.size()) throw new IllegalStateException("History snapshot hydration mismatch");
        List<CombinedHistoryRowProjection> ordered = page.stream().map(key -> {
            CombinedHistoryRowProjection row = byKey.get(key.getItemType() + ":" + key.getItemId());
            if (row == null) throw new IllegalStateException("Missing history snapshot row");
            return row;
        }).toList();
        return new SliceImpl<>(ordered, pageable, hasNext);
    }

    @Modifying
    @Query(value = "SET TRANSACTION ISOLATION LEVEL REPEATABLE READ, READ ONLY", nativeQuery = true)
    void setCombinedHistorySnapshot();

    @Query(value = "WITH eligible_keys(\"itemType\", \"itemId\", \"occurredAt\") AS ("
            + CombinedHistorySql.PROJECT_KEYS + ") SELECT * FROM eligible_keys " + CombinedHistorySql.KEY_ORDER, nativeQuery = true)
    List<CombinedHistoryKeyProjection> findProjectHistoryKeys(
            @Param("userId") UUID userId, @Param("platform") String platform, @Param("categoryId") UUID categoryId,
            @Param("itemType") String itemType, @Param("enforcementEnabled") boolean enforcementEnabled,
            @Param("now") LocalDateTime now, @Param("sort") String sort, @Param("keyLimit") int keyLimit);

    @Query(value = "WITH eligible_keys(\"itemType\", \"itemId\", \"occurredAt\") AS ("
            + CombinedHistorySql.REFERENCE_KEYS + ") SELECT * FROM eligible_keys " + CombinedHistorySql.KEY_ORDER, nativeQuery = true)
    List<CombinedHistoryKeyProjection> findReferenceHistoryKeys(
            @Param("userId") UUID userId, @Param("platform") String platform, @Param("categoryId") UUID categoryId,
            @Param("itemType") String itemType, @Param("sort") String sort, @Param("keyLimit") int keyLimit);

    @Query(value = "WITH eligible_keys(\"itemType\", \"itemId\", \"occurredAt\") AS ("
            + CombinedHistorySql.COMMON_KEYS + ") SELECT * FROM eligible_keys " + CombinedHistorySql.KEY_ORDER, nativeQuery = true)
    List<CombinedHistoryKeyProjection> findCommonHistoryKeys(
            @Param("userId") UUID userId, @Param("platform") String platform, @Param("categoryId") UUID categoryId,
            @Param("itemType") String itemType, @Param("sort") String sort, @Param("keyLimit") int keyLimit);

    @Query(value = CombinedHistorySql.HYDRATE_PROJECT, nativeQuery = true)
    List<CombinedHistoryRowProjection> hydrateProjectHistory(
            @Param("userId") UUID userId, @Param("ids") List<UUID> ids, @Param("hasNext") boolean hasNext);
    @Query(value = CombinedHistorySql.HYDRATE_REFERENCE, nativeQuery = true)
    List<CombinedHistoryRowProjection> hydrateReferenceHistory(
            @Param("userId") UUID userId, @Param("ids") List<UUID> ids, @Param("hasNext") boolean hasNext);
    @Query(value = CombinedHistorySql.HYDRATE_COMMON, nativeQuery = true)
    List<CombinedHistoryRowProjection> hydrateCommonHistory(
            @Param("userId") UUID userId, @Param("ids") List<UUID> ids, @Param("hasNext") boolean hasNext);

    String ELIGIBLE_HISTORY_KEYS = CombinedHistorySql.ELIGIBLE;

    @Query(value = CombinedHistorySql.FALLBACK, nativeQuery = true)
    List<CombinedHistoryRowProjection> findCombinedHistoryPage(
            @Param("userId") UUID userId,
            @Param("platform") String platform,
            @Param("sort") String sort,
            @Param("categoryId") UUID categoryId,
            @Param("itemType") String itemType,
            @Param("enforcementEnabled") boolean enforcementEnabled,
            @Param("now") LocalDateTime now,
            @Param("pageSize") Integer pageSize,
            @Param("pageOffset") long pageOffset
    );

}
