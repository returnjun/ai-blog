package daoha.top.infrastructure.dao;

import daoha.top.infrastructure.dao.po.ToolCatalogPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 工具目录表的数据访问接口。修改方法返回影响行数，0 表示记录、归属、版本或状态不匹配。
 * 写入新的媒体引用时，调用方须在同一事务内先锁定归属正确的媒体行并确认状态为 READY。
 */
@Mapper
public interface IToolCatalogDao {

    /** 创建草稿并回填主键，初始展示状态由数据库设置。 */
    int insertDraft(ToolCatalogPO row);

    /** 按归属读取详情，包含已进入回收站的记录。 */
    ToolCatalogPO findByIdForOwner(@Param("ownerId") long ownerId, @Param("id") long id);

    /** 后台分页。状态、可见性和名称关键字均可为空，inTrash 指定是否查看回收站。 */
    List<ToolCatalogPO> listByOwner(@Param("ownerId") long ownerId, @Param("status") String status,
                              @Param("visibility") String visibility, @Param("keyword") String keyword,
                              @Param("inTrash") boolean inTrash, @Param("offset") long offset, @Param("limit") int limit);

    /** 统计满足相同后台筛选条件的记录数。 */
    long countByOwner(@Param("ownerId") long ownerId, @Param("status") String status,
                      @Param("visibility") String visibility, @Param("keyword") String keyword,
                      @Param("inTrash") boolean inTrash);

    /** 按旧版本提交全部可编辑字段，允许清空可选值。已发布记录的改动立即生效。 */
    int updateContent(ToolCatalogPO row);

    /** 发布草稿或重新发布已下线的记录。 */
    int publish(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);

    /** 将已发布记录下线。 */
    int takeOffline(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);

    /** 移入回收站并保留原展示状态和 slug。 */
    int moveToTrash(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);

    /** 从回收站恢复，继续使用移入回收站前的展示状态。 */
    int restore(@Param("ownerId") long ownerId, @Param("id") long id, @Param("version") int version);

    /** 用网址标识读取访客可见的详情。 */
    ToolCatalogPO findPublicBySlug(@Param("slug") String slug);

    /** 分页列出访客可见记录，按展示顺序和主键稳定排序。 */
    List<ToolCatalogPO> listPublic(@Param("offset") long offset, @Param("limit") int limit);

    /** 统计可公开展示的记录总数。 */
    long countPublic();
}
