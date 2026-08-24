package com.java.bukae.user.service.credit;

import com.java.bukae.user.entity.credit.CreditBucket;
import com.java.bukae.user.repository.credit.SpendableCreditPoolRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service @RequiredArgsConstructor
public class SpendableCreditPoolService {
    private final SpendableCreditPoolRepository repository;
    public List<CreditBucket> read(UUID userId, LocalDateTime now) { return repository.findSpendable(userId, now); }
    public List<CreditBucket> lock(UUID userId, LocalDateTime now) { return repository.findSpendableForUpdate(userId, now); }
    public long balance(UUID userId, LocalDateTime now) { return read(userId, now).stream().mapToLong(CreditBucket::getAvailableAmount).sum(); }
}
