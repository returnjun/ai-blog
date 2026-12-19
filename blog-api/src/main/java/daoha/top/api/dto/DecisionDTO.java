package daoha.top.api.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** 公共资料只展示昵称和站主标记，归属与管理权限由服务端计算。 */
public record DecisionDTO(long id, LocalDate date, String title, String detail, Author author,
                          Instant createdAt, long commentCount, List<String> images) {
    public record Author(String nickname, boolean owner, boolean mine, boolean removable) {}
    /** 仅当前登录人取得自己的发言标识，列表中的公开作者不包含此字段。 */
    public record Viewer(String nickname, String role, boolean switchable, String actorKey) {
        public Viewer(String nickname, String role, boolean switchable) {
            this(nickname, role, switchable, null);
        }
    }
    public record Day(LocalDate date, long count) {}
    public record Board(Viewer viewer, List<Day> days, List<DecisionDTO> items, long total) {}
    public record Publish(String date, String title, String detail) {}
    public record Comment(long id, long decisionId, Author author, String body, Instant createdAt) {}
    public record Message(String body) {}
}
