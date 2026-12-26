package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.friendlink.adapter.repository.IFriendLinkRepository;
import daoha.top.domain.friendlink.model.entity.FriendLink;
import daoha.top.types.exception.SiteException;
import java.sql.Statement;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class FriendLinkRepository implements IFriendLinkRepository {
    private static final String SELECT = "SELECT id, name, url, description, sort_order, visible, version FROM friend_link";
    private static final String ORDER = " ORDER BY sort_order, id";
    private static final RowMapper<FriendLink> LINK = (rs, n) -> new FriendLink(
            rs.getLong("id"), rs.getString("name"), rs.getString("url"), rs.getString("description"),
            rs.getInt("sort_order"), rs.getBoolean("visible"), rs.getLong("version"));
    private final JdbcTemplate db;

    public FriendLinkRepository(JdbcTemplate db) { this.db = db; }

    @Override public List<FriendLink> publicList() {
        return db.query(SELECT + " WHERE visible = TRUE" + ORDER, LINK);
    }

    @Override public List<FriendLink> ownedList(long owner) {
        return db.query(SELECT + " WHERE owner_id = ?" + ORDER, LINK, owner);
    }

    @Override public Optional<FriendLink> owned(long owner, long id) {
        return db.query(SELECT + " WHERE owner_id = ? AND id = ?", LINK, owner, id).stream().findFirst();
    }

    @Override public long create(long owner, FriendLink.Edit edit) {
        var keys = new GeneratedKeyHolder();
        try {
            db.update(connection -> {
                var stmt = connection.prepareStatement("""
                        INSERT INTO friend_link(owner_id, name, url, description, sort_order, visible)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """, Statement.RETURN_GENERATED_KEYS);
                stmt.setLong(1, owner);
                stmt.setString(2, edit.name());
                stmt.setString(3, edit.url());
                stmt.setString(4, edit.description());
                stmt.setInt(5, edit.sortOrder());
                stmt.setBoolean(6, edit.visible());
                return stmt;
            }, keys);
        } catch (DuplicateKeyException ex) {
            throw duplicate();
        }
        return Objects.requireNonNull(keys.getKey()).longValue();
    }

    @Override public void replace(long owner, long id, FriendLink.Edit edit) {
        try {
            int count = db.update("""
                    UPDATE friend_link SET name = ?, url = ?, description = ?, sort_order = ?, visible = ?,
                        version = version + 1, updated_at = UTC_TIMESTAMP(6)
                    WHERE id = ? AND owner_id = ? AND version = ?
                    """, edit.name(), edit.url(), edit.description(), edit.sortOrder(), edit.visible(),
                    id, owner, edit.version());
            if (count != 1) throw conflict();
        } catch (DuplicateKeyException ex) {
            throw duplicate();
        }
    }

    @Override public void remove(long owner, long id, long version) {
        if (db.update("DELETE FROM friend_link WHERE id = ? AND owner_id = ? AND version = ?", id, owner, version) != 1)
            throw conflict();
    }

    private static SiteException duplicate() {
        return SiteException.conflict("该网站地址已添加，请检查现有友链和隐藏的友链");
    }

    private static SiteException conflict() {
        return SiteException.conflict("友链已被修改或删除，请刷新后再操作");
    }
}
