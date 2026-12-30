package daoha.top.api.dto;

import java.time.Instant;

/** 工具的编辑入参、公开展示数据与管理信息。 */
public final class ToolEntryDTO {
    private ToolEntryDTO() {}

    /** PUT 提交完整编辑字段及读取到的 version。省略 publicationTime 保留原值，空串仅取消草稿预设。 */
    public record Edit(String name, String slug, String description, Long iconMediaId, String entryUrl,
                       String visibility, Integer sortOrder, Integer version, String publicationTime) {}

    /** 公开页面需要的字段。 */
    public record Public(long id, String name, String slug, String description, Long iconMediaId,
                         String entryUrl, Integer sortOrder, Instant publishedAt) {}

    /** 后台详情包含状态、乐观锁版本、回收时间及创建和更新时间。 */
    public record Admin(long id, String name, String slug, String description, Long iconMediaId,
                        String entryUrl, String visibility, Integer sortOrder, String status, int version,
                        Instant deletedAt, Instant createdAt, Instant updatedAt,
                        Instant publishedAt, Instant draftPublishedAt) {}
}
