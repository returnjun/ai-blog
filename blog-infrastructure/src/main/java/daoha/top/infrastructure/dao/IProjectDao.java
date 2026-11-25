package daoha.top.infrastructure.dao;

import daoha.top.infrastructure.dao.po.ProjectPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 作品表的数据访问接口。修改方法返回影响行数，0 表示记录、归属、版本或状态不匹配。
 * 写入新的媒体引用时，调用方须在同一事务内先锁定归属正确的媒体行并确认状态为 READY。
 */
@Mapper
public interface IProjectDao {

    /** 创建草稿并回填主键，初始展示状态由数据库设置。 */
    int insertDraft(ProjectPO row);

    /** 按归属读取详情，包含已进入回收站的记录。 */
    ProjectPO findByIdForOwner(@Param("ownerId") long ownerId, @Param("id") long id);

    /** 后台分页。状态、开发阶段和名称关键字均可为空，inTrash 指定是否查看回收站。 */
    List<ProjectPO> listByOwner(@Param("ownerId") long ownerId, @Param("status") String status,
                              @Param("developmentStage") String developmentStage, @Param("keyword") String keyword,
                              @Param("inTrash") boolean inTrash, @Param("offset") long offset, @Param("limit") int limit);

    /** 统计满足相同后台筛选条件的记录数。 */
    long countByOwner(@Param("ownerId") long ownerId, @Param("status") String status,
                      @Param("developmentStage") String developmentStage, @Param("keyword") String keyword,
                      @Param("inTrash") boolean inTrash);

    /** 按旧版本提交全部可编辑字段，允许清空可选值。已发布记录的改动立即生效。 */
    int updateContent(ProjectPO row);

    /** 发布草稿或重新发布已下线的记录。 */
    int publish(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);

    /** 将已发布记录下线。 */
    int takeOffline(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);

    /** 移入回收站并保留原展示状态和 slug。 */
    int moveToTrash(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);

    /** 从回收站恢复，继续使用移入回收站前的展示状态。 */
    int restore(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);

    /** 用网址标识读取访客可见的详情。 */
    ProjectPO findPublicBySlug(@Param("slug") String slug);

    /** 按开发阶段与技术栈名称筛选公开作品。条件为 null 时不限，技术名称精确匹配。 */
    List<ProjectPO> listPublic(@Param("developmentStage") String developmentStage, @Param("tech") String tech,
                               @Param("offset") long offset, @Param("limit") int limit);

    /** 统计符合公开列表相同筛选条件的作品。 */
    long countPublic(@Param("developmentStage") String developmentStage, @Param("tech") String tech);

    /** 首页展示有精选排名的已发布作品，按排名和主键稳定排序。 */
    List<ProjectPO> listFeatured(@Param("limit") int limit);
}
