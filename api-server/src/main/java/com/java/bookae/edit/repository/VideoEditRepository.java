package com.java.bookae.edit.repository;

import com.java.bookae.edit.entity.VideoEdit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface VideoEditRepository extends JpaRepository<VideoEdit, UUID> {
    Page<VideoEdit> findByVideoId(UUID videoId, Pageable pageable);
}
