package daoha.top.domain.showcase.model.entity;

import java.time.Instant;

/** 一条目录记录及其版本和生命周期信息，公开响应只选取可展示字段。 */
public record ShowcaseEntry<T>(long id, T details, String status, int version,
                               Instant deletedAt, Instant createdAt, Instant updatedAt,
                               Instant publishedAt, Instant draftPublishedAt) {}
