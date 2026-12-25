package daoha.top.domain.discussion.model.entity;

/** 只有 PUBLISHED 可以展示。ARCHIVED 仅用于保留旧系统中从未公开或已隐藏的记录。 */
public enum CommentStatus {
    PUBLISHED, WITHDRAWN, DELETED, ARCHIVED
}
