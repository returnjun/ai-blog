package daoha.top.infrastructure.dao.po;

import lombok.Data;

import java.time.LocalDateTime;

/** 一级文章分类，映射 category。 */
@Data
public class CategoryPO {

    /** 数据库生成的分类 ID。 */
    private Long id;

    /** 唯一分类名称。 */
    private String name;

    /** 用于访问分类的唯一标识。 */
    private String slug;

    /** 展示顺序，数字越小越靠前。 */
    private Integer sortOrder;

    /** UTC 创建时间。 */
    private LocalDateTime createdAt;

    /** UTC 更新时间。 */
    private LocalDateTime updatedAt;
}
