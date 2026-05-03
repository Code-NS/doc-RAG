package com.rag.platform.repository;

import com.rag.platform.entity.QueryLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface QueryLogRepository extends JpaRepository<QueryLogEntity, UUID> {
}
