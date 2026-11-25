package daoha.top.infrastructure.dao;

import daoha.top.infrastructure.dao.po.SiteSettingPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 网站 JSON 配置的读写操作。 */
@Mapper
public interface ISiteSettingDao {

    /** 读取一项配置，缺失时返回 null。 */
    SiteSettingPO findByKey(@Param("key") String key);

    /** 按配置键稳定排序读取全部配置。 */
    List<SiteSettingPO> listAll();

    /** 新增配置，键已存在时由数据库拒绝。 */
    int insert(SiteSettingPO setting);

    /** 更新既有配置，值须为合法的 JSON 文本。 */
    int update(SiteSettingPO setting);

    /** 按键以单条语句新增或更新配置。 */
    int upsert(SiteSettingPO setting);

    /** 按配置键删除。 */
    int deleteByKey(@Param("key") String key);
}
