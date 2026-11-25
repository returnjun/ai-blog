package daoha.top.domain.showcase.model.entity;

/** 两类可展示内容在编辑和发布时需要的业务能力。 */
public interface ShowcaseDetails<T> {
    T normalized();
    Long mediaId();
    String markdown();
    boolean publicWhenPublished();
    void requirePublishable();
}
