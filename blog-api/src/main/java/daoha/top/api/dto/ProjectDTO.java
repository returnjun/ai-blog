package daoha.top.api.dto;

import java.time.Instant;
import java.util.List;

/** 作品的编辑入参、公开展示数据与管理信息。 */
public final class ProjectDTO {
    private ProjectDTO() {}

    /** PUT 提交完整编辑字段及读取到的 version。省略 publicationTime 保留原值，空串仅取消草稿预设。 */
    public record Edit(String name, String slug, String summary, String bodyMarkdown, Long coverMediaId,
                       List<String> techStack, String repositoryUrl, String demoUrl, String developmentStage,
                       Integer featuredRank, Integer sortOrder, Integer version, String publicationTime) {}

    /** 公开页面需要的字段。 */
    public record Public(long id, String name, String slug, String summary, String bodyMarkdown,
                         Long coverMediaId, List<String> techStack, String repositoryUrl, String demoUrl,
                         String developmentStage, Integer featuredRank, Integer sortOrder, Instant publishedAt) {}

    /** 后台详情包含状态、乐观锁版本、回收时间及创建和更新时间。 */
    public record Admin(long id, String name, String slug, String summary, String bodyMarkdown,
                        Long coverMediaId, List<String> techStack, String repositoryUrl, String demoUrl,
                        String developmentStage, Integer featuredRank, Integer sortOrder, String status,
                        int version, Instant deletedAt, Instant createdAt, Instant updatedAt,
                        Instant publishedAt, Instant draftPublishedAt) {}
}
