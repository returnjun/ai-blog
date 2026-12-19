package daoha.top.domain.decision.model.valobj;

/** 两种登录身份使用独立主键空间。昵称仅用于展示，不能用来判断归属。 */
public record DecisionAuthor(Long readerId, Long adminId, String nickname) {
    public DecisionAuthor {
        if ((readerId == null) == (adminId == null)) throw new IllegalArgumentException("决定需要唯一作者");
        if (adminId != null && (nickname == null || nickname.isBlank())) nickname = "站主";
    }

    public boolean isOwner() { return adminId != null; }

    public boolean sameAs(DecisionAuthor other) {
        if (other == null) return false;
        return isOwner() ? adminId.equals(other.adminId) : readerId.equals(other.readerId);
    }

    public boolean mayRemove(DecisionAuthor author) { return isOwner() || sameAs(author); }
}
