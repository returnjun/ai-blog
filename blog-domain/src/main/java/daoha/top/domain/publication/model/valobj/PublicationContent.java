package daoha.top.domain.publication.model.valobj;

/** 发布规则需要的内容信息。各领域自行定义发布必填项、封面或图标、正文及可见性。 */
public interface PublicationContent {
    void requirePublishable();
    Long mediaId();
    String markdown();
    boolean publicWhenPublished();
}
