package daoha.top.api.dto;

import java.util.List;

/** 稳定排序的当前页与同一筛选条件下的总记录数。 */
public record PageDTO<T>(List<T> items, long total) {
    public PageDTO {
        items = List.copyOf(items);
    }
}
