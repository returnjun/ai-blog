package daoha.top.api;

import daoha.top.api.response.Response;
import java.util.List;

public interface IFriendLinkService {
    record PublicLink(String name, String url, String description) {}
    record Item(long id, String name, String url, String description, int sortOrder, boolean visible, long version) {}
    record Save(String name, String url, String description, Integer sortOrder, Boolean visible, Long version) {}

    Response<List<PublicLink>> publicList();
    Response<List<Item>> ownedList();
    Response<Item> create(Save input);
    Response<Item> replace(long id, Save input);
    Response<Void> remove(long id, Long version);
}
