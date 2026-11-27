package daoha.top.domain.discussion.service;

/** 同一读者在滚动时间窗口内提交的评论已达上限。 */
public class CommentRateExceeded extends RuntimeException {
    public CommentRateExceeded() { super("留言太频繁，请稍后再试"); }
}
