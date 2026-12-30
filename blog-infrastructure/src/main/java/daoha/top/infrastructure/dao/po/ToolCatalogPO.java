package daoha.top.infrastructure.dao.po;

import lombok.Data;
import java.time.LocalDateTime;

/** 工具目录表的持久化对象。 */
@Data
public class ToolCatalogPO {
    /** 工具目录主键，由数据库生成。 */
    private Long id;

    /** 所属管理员 ID。 */
    private Long ownerId;

    /** 目录名称，发布时必填。 */
    private String name;

    /** 稳定的目录网址标识。 */
    private String slug;

    /** Markdown 工具说明。 */
    private String description;

    /** 图标媒体 ID，可为空。 */
    private Long iconMediaId;

    /** 站内路径或外部地址，发布时必填。 */
    private String entryUrl;

    /** 目录可见性：PUBLIC 或 PRIVATE。 */
    private String visibility;

    /** 展示状态：DRAFT、PUBLISHED 或 OFFLINE。 */
    private String status;

    /** 目录展示顺序，数字越小越靠前。 */
    private Integer sortOrder;

    /** 乐观锁版本，每次成功修改递增。 */
    private Integer version;

    /** 移入回收站的 UTC 时间，可为空。 */
    private LocalDateTime deletedAt;

    /** 已发布或下线的标注时间，UTC。 */
    private LocalDateTime publishedAt;

    /** 草稿预设时间，首次发布时转入 publishedAt。 */
    private LocalDateTime draftPublishedAt;

    /** 创建时间，UTC。 */
    private LocalDateTime createdAt;

    /** 最后修改时间，UTC。 */
    private LocalDateTime updatedAt;
}
