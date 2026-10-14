package com.java.bukae.project.repository;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
final class CombinedHistoryPage {
    private CombinedHistoryPage() {}
    static Comparator<CombinedHistoryKeyProjection> order(String sort) {
        Comparator<LocalDateTime> dates = Comparator.naturalOrder();
        if ("NEWEST".equals(sort)) dates = dates.reversed();
        return Comparator.comparing(CombinedHistoryKeyProjection::getOccurredAt, Comparator.nullsLast(dates))
                .thenComparing(CombinedHistoryKeyProjection::getItemType)
                // PostgreSQL compares unsigned UUID bytes; UUID.compareTo uses signed longs.
                .thenComparing(key -> key.getItemId().toString());
    }
    static List<CombinedHistoryKeyProjection> merge(List<CombinedHistoryKeyProjection> keys, String sort, int size) {
        return keys.stream().sorted(order(sort)).limit(size + 1L).toList();
    }
}
