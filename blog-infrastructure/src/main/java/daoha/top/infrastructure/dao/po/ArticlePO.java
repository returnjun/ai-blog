package daoha.top.infrastructure.dao.po;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** article 表的一行，技术、生活、日记与独立页面共用这组字段。 */
@Data
public class ArticlePO {
    /** 数据库生成的文章 ID。 */
    private Long id;
    /** 创建文章的管理员 ID。 */
    private Long ownerId;
    /** 回收站内仍保留的网址标识。 */
    private String slug;
    /** TECH、LIFE、DIARY 或 PAGE。 */
    private String articleType;
    private Long seriesId;
    /** 名称只从专栏表读取，写入时仅提交编号。 */
    private String seriesName;
    /** 仅首次写入草稿时使用，后续文章编辑不会覆盖站主的评论设置。 */
    private boolean initialCommentsOpen = true;
    /** 文章标题，发布时必填。 */
    private String title;
    /** 手工编辑的摘要，可为空。 */
    private String summary;
    /** 当前 Markdown 正文，内嵌媒体使用 /media/{id}。 */
    private String bodyMarkdown;
    /** 封面媒体 ID，可为空。 */
    private Long coverMediaId;
    /** JSON 字符串数组，例如 ["Java","数据库"]。 */
    private String tags;
    /** PUBLIC 或 PRIVATE，和发布状态独立。 */
    private String visibility;
    /** DRAFT、PUBLISHED 或 OFFLINE。 */
    private String status;
    /** 内容本身对应的日期，例如日记日期。 */
    private LocalDate contentDate;
    /** 已发布或定稿文章的展示时间，UTC。 */
    private LocalDateTime publishedAt;
    /** 草稿预设的发表时间，UTC。发布时转入 publishedAt 并清空。 */
    private LocalDateTime draftPublishedAt;
    /** 定时发布目标时间，UTC。 */
    private LocalDateTime scheduledAt;
    /** 本次预约明确批准公开的媒体 ID，存为 JSON 数组。 */
    private String scheduledMedia;
    /** 失败的预约保留时间和授权，等待站主重新安排或取消。 */
    private boolean scheduleFailed;
    /** 数字越小越靠前，空值表示未入选首页。 */
    private Integer featuredRank;
    /** 更新时传入读取到的版本，由 SQL 递增。 */
    private Integer version;
    /** 移入回收站的 UTC 时间，空值表示未删除。 */
    private LocalDateTime deletedAt;
    /** 数据库生成的 UTC 创建时间。 */
    private LocalDateTime createdAt;
    /** 数据库维护的 UTC 更新时间。 */
    private LocalDateTime updatedAt;
    /** 公开查询同时读取展示设置。没有独立设置时 seoVersion 为 null。 */
    private String seoTitle;
    private String seoDescription;
    private String coverAlt;
    private boolean noIndex;
    private Long seoVersion;
    private LocalDateTime seoUpdatedAt;
}
