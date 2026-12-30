package daoha.top.infrastructure.dao;

import daoha.top.infrastructure.dao.po.ArticlePO;
import daoha.top.infrastructure.dao.po.ArticleSeriesPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 文章读写。修改返回影响行数，0 表示归属、版本或状态不符合操作条件。
 * 保存封面和正文媒体前，调用方应在同一事务中按 ID 顺序锁定引用的媒体并确认归属及 READY 状态。
 */
@Mapper
public interface IArticleDao {
    /**
     * 公开检索与归档使用相同条件。时间为 UTC，左闭右开；条件取 null 表示不限。
     * articleType 为空时展示三种文章分区，显式传入 PAGE 可检索独立页面。
     */
    record PublicFilter(String articleType, String tag, String keyword,
                        LocalDateTime publishedFrom, LocalDateTime publishedBefore, Long seriesId) {}

    record OwnedFilter(boolean inTrash, List<String> statuses, String articleType, String visibility, String title) {}

    int insertSeries(ArticleSeriesPO series);
    List<ArticleSeriesPO> ownedSeries(@Param("ownerId") long ownerId);
    boolean ownsSeries(@Param("ownerId") long ownerId, @Param("id") long id);
    List<ArticleSeriesPO> publishedSeries();
    ArticleSeriesPO findSeries(@Param("ownerId") long ownerId, @Param("id") long id, @Param("lock") boolean lock);
    List<ArticlePO> seriesArticles(@Param("ownerId") long ownerId, @Param("id") long id);
    int updateSeries(@Param("ownerId") long ownerId, @Param("id") long id, @Param("name") String name);
    int setSeriesPositions(@Param("ids") List<Long> ids);
    int detachSeries(@Param("ownerId") long ownerId, @Param("id") long id);
    int deleteSeries(@Param("ownerId") long ownerId, @Param("id") long id);

    /** 创建草稿并回填自增 ID，发布状态、版本和创建时间由数据库初始化。 */
    int insertDraft(ArticlePO article);

    /** 管理详情包含回收站，以便恢复。ownerId 来自当前登录管理员。 */
    ArticlePO findOwnedById(@Param("ownerId") long ownerId, @Param("id") long id);

    ArticlePO findOwnedBySlug(@Param("ownerId") long ownerId, @Param("slug") String slug);

    /** 先按账号和管理条件查询，再分页。offset 从 0 开始。 */
    List<ArticlePO> listOwned(@Param("ownerId") long ownerId, @Param("filter") OwnedFilter filter,
                              @Param("offset") long offset, @Param("limit") int limit);

    /** 统计当前管理员在相同筛选条件下的文章数。 */
    long countOwned(@Param("ownerId") long ownerId, @Param("filter") OwnedFilter filter);

    /** 访客只能读取公开、已发布且未移入回收站的内容，含 /about 等独立页面。 */
    ArticlePO findPublicById(@Param("id") long id);

    /** 按固定网址标识读取公开详情，适用于文章和独立页面。 */
    ArticlePO findPublicBySlug(@Param("slug") String slug);

    /** 按发布时间倒序分页。标签精确匹配，关键词按字面搜索标题、摘要和正文。 */
    List<ArticlePO> listPublic(@Param("filter") PublicFilter filter, @Param("offset") long offset,
                               @Param("limit") int limit);

    /** 公开列表的轻量投影，只取标题、摘要、标签和展示字段。 */
    List<ArticlePO> listPublicSummaries(@Param("filter") PublicFilter filter, @Param("offset") long offset,
                                        @Param("limit") int limit);

    /** 统计符合公开列表相同检索条件的文章数。 */
    long countPublic(@Param("filter") PublicFilter filter);

    /** 首页精选按 featured_rank 升序展示。 */
    List<ArticlePO> listPublicFeatured(@Param("limit") int limit);

    /** 自动保存只接受草稿；传入完整可编辑字段、ownerId、id 和读取到的 version。 */
    int autosaveDraft(ArticlePO article);

    /** 管理员保存编辑内容，保留发布状态，允许同时调整发布时间。 */
    int saveEdits(ArticlePO article);

    /** 发布草稿或重新上线；私密文章发布后仍只对站主可见。 */
    int publish(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);

    /** 明确公开发布，允许在同一版本变更中指定首次显示日期。 */
    int publishPublic(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version,
                      @Param("publishedAt") LocalDateTime publishedAt);

    /** 同一版本内保存内容并预约或改期。已发布文章先下线，授权仅在到期时使用。 */
    int schedule(ArticlePO article);

    int cancelSchedule(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);

    /** 到期轮询只读取站主、文章 ID 与版本，提交结果时再次检查到期条件。 */
    List<ArticlePO> due(@Param("limit") int limit);

    int publishDue(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);

    int failSchedule(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);

    /** 将已发布内容下线。 */
    int takeOffline(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);

    /** 软删除保留 slug 与原有发布状态。 */
    int moveToTrash(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);

    /** 从回收站恢复到原有发布状态。 */
    int restore(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);
}
