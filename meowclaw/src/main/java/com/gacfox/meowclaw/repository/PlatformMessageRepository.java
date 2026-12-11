package com.gacfox.meowclaw.repository;

import com.gacfox.meowclaw.entity.PlatformMessage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface PlatformMessageRepository extends JpaRepository<PlatformMessage, Long> {
    @Query("""
            SELECT m
            FROM PlatformMessage m
            WHERE (:read IS NULL OR m.read = :read)
              AND (:agentId IS NULL OR m.agentId = :agentId)
              AND (:keyword IS NULL OR m.title LIKE :keyword OR m.content LIKE :keyword)
              AND (:startTime IS NULL OR m.createdAt >= :startTime)
              AND (:endTime IS NULL OR m.createdAt <= :endTime)
            """)
    Page<PlatformMessage> findMessages(
            @Param("read") Boolean read,
            @Param("agentId") Long agentId,
            @Param("keyword") String keyword,
            @Param("startTime") Long startTime,
            @Param("endTime") Long endTime,
            Pageable pageable);

    long countByReadFalse();
}
