package daoha.top.domain.friendlink.adapter.repository;

import daoha.top.domain.friendlink.model.entity.FriendLink;
import java.util.List;
import java.util.Optional;

public interface IFriendLinkRepository {
    List<FriendLink> publicList();
    List<FriendLink> ownedList(long owner);
    Optional<FriendLink> owned(long owner, long id);
    long create(long owner, FriendLink.Edit edit);
    void replace(long owner, long id, FriendLink.Edit edit);
    void remove(long owner, long id, long version);
}
