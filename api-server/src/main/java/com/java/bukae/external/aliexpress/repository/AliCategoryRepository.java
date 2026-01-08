package com.java.bukae.external.aliexpress.repository;

import com.java.bukae.external.aliexpress.entity.AliCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AliCategoryRepository extends JpaRepository<AliCategory, Long> {
    List<AliCategory> findAllByParentCategoryId(Long parentCategoryId);
}
