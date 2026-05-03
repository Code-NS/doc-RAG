package com.rag.platform.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * V2 (vector-less) pipeline row. One row per page or structural unit (heading + body),
 * mirroring a PageIndex-style hierarchical extraction.
 */
@Entity
@Table(name = "structured_data", indexes = {
        @Index(name = "idx_structured_doc", columnList = "document_id"),
        @Index(name = "idx_structured_page", columnList = "document_id, page_number"),
        @Index(name = "idx_structured_section", columnList = "document_id, section_path")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StructuredDataEntity {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "document_id", nullable = false)
    private UUID documentId;

    @Column(name = "page_number")
    private Integer pageNumber;

    @Column(name = "section_path", length = 1024)
    private String sectionPath;

    @Column(name = "heading", length = 512)
    private String heading;

    @Lob
    @Column(name = "body_text", columnDefinition = "TEXT", nullable = false)
    private String bodyText;

    @Column(name = "level")
    private Integer level;

    @Column(name = "order_index")
    private Integer orderIndex;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "extra", columnDefinition = "jsonb")
    private Map<String, Object> extra;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
