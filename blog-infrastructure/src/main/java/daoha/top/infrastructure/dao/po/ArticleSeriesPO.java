package daoha.top.infrastructure.dao.po;

import lombok.Data;

@Data
public class ArticleSeriesPO {
    private Long id;
    private Long ownerId;
    private String name;
    private Long articleCount;
    private Long version;
}
