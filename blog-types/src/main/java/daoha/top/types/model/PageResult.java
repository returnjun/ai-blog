package daoha.top.types.model;

import java.util.List;

/** 仓储返回的分页结果，总数与当前页使用相同查询条件。 */
public record PageResult<T>(List<T> items, long total) {
    public PageResult {
        items = List.copyOf(items);
    }
}
