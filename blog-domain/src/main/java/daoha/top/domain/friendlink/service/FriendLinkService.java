package daoha.top.domain.friendlink.service;

import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.domain.friendlink.adapter.repository.IFriendLinkRepository;
import daoha.top.domain.friendlink.model.entity.FriendLink;
import daoha.top.types.exception.SiteException;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FriendLinkService {
    private final IFriendLinkRepository links;
    private final StudioActivityService activity;

    public FriendLinkService(IFriendLinkRepository links, StudioActivityService activity) {
        this.links = links;
        this.activity = activity;
    }

    public List<FriendLink> publicList() { return links.publicList(); }
    public List<FriendLink> ownedList(long owner) { return links.ownedList(owner); }

    private FriendLink owned(long owner, long id) {
        return links.owned(owner, id).orElseThrow(() -> SiteException.notFound("友链不存在"));
    }

    @Transactional
    public FriendLink create(long owner, FriendLink.Edit edit) {
        if (edit.version() != null && edit.version() != 0) throw SiteException.invalid("新增友链版本必须为 0");
        long id = links.create(owner, edit);
        activity.record(owner, "FRIEND_LINK_CREATE", id);
        return owned(owner, id);
    }

    @Transactional
    public FriendLink replace(long owner, long id, FriendLink.Edit edit) {
        checkVersion(owner, id, edit.version());
        links.replace(owner, id, edit);
        activity.record(owner, "FRIEND_LINK_EDIT", id);
        return owned(owner, id);
    }

    @Transactional
    public void remove(long owner, long id, Long version) {
        checkVersion(owner, id, version);
        links.remove(owner, id, version);
        activity.record(owner, "FRIEND_LINK_DELETE", id);
    }

    private void checkVersion(long owner, long id, Long version) {
        if (version == null || version < 1) throw SiteException.invalid("请提供有效的友链版本");
        if (owned(owner, id).version() != version) throw SiteException.conflict("友链已更新，请刷新后再操作");
    }
}
