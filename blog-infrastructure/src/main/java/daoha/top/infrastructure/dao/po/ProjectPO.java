package daoha.top.infrastructure.dao.po;

import lombok.Data;
import java.time.LocalDateTime;

/** 作品表的持久化对象。 */
@Data
public class ProjectPO {
    /** 作品主键，由数据库生成。 */
    private Long id;

    /** 所属管理员 ID。 */
    private Long ownerId;

    /** 作品名称，发布时必填。 */
    private String name;

    /** 稳定的作品网址标识。 */
    private String slug;

    /** 作品简介，可为空。 */
    private String summary;

    /** Markdown 详情，可包含媒体及相关文章链接。 */
    private String bodyMarkdown;

    /** 封面媒体 ID，可为空。 */
    private Long coverMediaId;

    /** 技术栈的 JSON 字符串数组。 */
    private String techStack;

    /** 源码地址，可为空。 */
    private String repositoryUrl;

    /** 演示地址，可为空。 */
    private String demoUrl;

    /** 项目进度，与展示状态独立。 */
    private String developmentStage;

    /** 展示状态：DRAFT、PUBLISHED 或 OFFLINE。 */
    private String status;

    /** 首页精选顺序，空值表示未入选。 */
    private Integer featuredRank;

    /** 列表展示顺序，数字越小越靠前。 */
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
