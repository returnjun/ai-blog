package daoha.top.domain.showcase.model.entity;

import daoha.top.domain.showcase.model.valobj.ShowcaseAction;
import java.time.Instant;

/** 一条目录记录及其版本和生命周期信息，公开响应只选取可展示字段。 */
public record ShowcaseEntry<T>(long id, T details, String status, int version,
                               Instant deletedAt, Instant createdAt, Instant updatedAt) {
    /** 操作前先按当前生命周期判断，仓储写入时再原子核对版本和状态。 */
    public boolean allows(ShowcaseAction action) {
        if (deletedAt != null) return action == ShowcaseAction.RESTORE;
        return switch (action) {
            case PUBLISH -> "DRAFT".equals(status) || "OFFLINE".equals(status);
            case OFFLINE -> "PUBLISHED".equals(status);
            case TRASH -> true;
            case RESTORE -> false;
        };
    }
}
