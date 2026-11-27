package daoha.top.domain.discussion.model.entity;

import daoha.top.types.exception.SiteException;

/** 读者撤回后不再进入公开列表、本人记录或待审队列。 */
public enum CommentStatus {
    PENDING, APPROVED, REJECTED, HIDDEN, WITHDRAWN;

    public static CommentStatus parse(String input) {
        if (input != null) {
            for (CommentStatus value : values()) {
                if (value.name().equals(input)) return value;
            }
        }
        throw SiteException.invalid("评论状态无效");
    }

    /** 审核针对待审评论；已公开评论可以隐藏。拒绝与隐藏保留记录。 */
    public boolean permitsModerationTo(CommentStatus target) {
        return (this == PENDING && (target == APPROVED || target == REJECTED))
                || (this == APPROVED && target == HIDDEN);
    }
}
