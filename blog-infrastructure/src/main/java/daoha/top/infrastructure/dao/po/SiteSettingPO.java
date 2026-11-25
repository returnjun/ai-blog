package daoha.top.infrastructure.dao.po;

import lombok.Data;

import java.time.LocalDateTime;

/** 单条站点配置，映射 site_setting。 */
@Data
public class SiteSettingPO {

    /** 配置键，如 page_size。 */
    private String settingKey;

    /** 完整 JSON 文本，保留字符串、布尔值、数字或结构化值的类型。 */
    private String settingValue;

    /** 数据库维护的 UTC 更新时间。 */
    private LocalDateTime updatedAt;
}
