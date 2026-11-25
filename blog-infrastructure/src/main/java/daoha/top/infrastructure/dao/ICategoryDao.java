package daoha.top.infrastructure.dao;

import daoha.top.infrastructure.dao.po.CategoryPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 一级文章分类的读写操作。 */
@Mapper
public interface ICategoryDao {

    /** 添加分类并回填 ID。 */
    int insert(CategoryPO category);

    /** 按主键查询分类。 */
    CategoryPO findById(@Param("id") long id);

    /** 按网址标识查询分类。 */
    CategoryPO findBySlug(@Param("slug") String slug);

    /** 按展示顺序列出所有分类，供管理或编辑时选择。 */
    List<CategoryPO> listAll();

    /** 列出含公开分区文章的分类，按展示顺序排列。 */
    List<CategoryPO> listPublic();

    /** 统计指定分类下已发布、公开且未进入回收站的分区文章。 */
    long countPublicArticles(@Param("id") long id);

    /** 保存分类名称、网址标识和排序。 */
    int update(CategoryPO category);

    /** 删除分类，文章存在引用时由数据库拒绝。 */
    int deleteById(@Param("id") long id);
}
