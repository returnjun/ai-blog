package daoha.top.domain.showcase.model.valobj;

import daoha.top.types.exception.SiteException;

/** 作品与工具目录共用的四种展示状态操作。 */
public enum ShowcaseAction {
    PUBLISH, OFFLINE, TRASH, RESTORE;

    public static ShowcaseAction fromRoute(String action) {
        return switch (action) {
            case "publish" -> PUBLISH;
            case "offline" -> OFFLINE;
            case "trash" -> TRASH;
            case "restore" -> RESTORE;
            default -> throw SiteException.notFound("未找到此目录操作");
        };
    }
}
