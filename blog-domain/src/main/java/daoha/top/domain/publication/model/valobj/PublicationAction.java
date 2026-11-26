package daoha.top.domain.publication.model.valobj;

/** 文章、作品和工具共用的生命周期。回收站保留原发布状态，恢复只解除回收标记。 */
public enum PublicationAction {
    PUBLISH, OFFLINE, TRASH, RESTORE;

    public boolean allows(String status, boolean inTrash) {
        if (inTrash) return this == RESTORE;
        return switch (this) {
            case PUBLISH -> "DRAFT".equals(status) || "OFFLINE".equals(status);
            case OFFLINE -> "PUBLISHED".equals(status);
            case TRASH -> true;
            case RESTORE -> false;
        };
    }
}
