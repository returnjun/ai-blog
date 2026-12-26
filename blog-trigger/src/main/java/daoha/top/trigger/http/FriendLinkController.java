package daoha.top.trigger.http;

import daoha.top.api.IFriendLinkService;
import daoha.top.api.response.Response;
import daoha.top.domain.friendlink.model.entity.FriendLink;
import daoha.top.domain.friendlink.service.FriendLinkService;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class FriendLinkController implements IFriendLinkService {
    private final FriendLinkService links;
    private final AdminSession session;

    public FriendLinkController(FriendLinkService links, AdminSession session) {
        this.links = links;
        this.session = session;
    }

    @Override @GetMapping("/friend-links")
    public Response<List<PublicLink>> publicList() {
        return ok(links.publicList().stream().map(link ->
                new PublicLink(link.name(), link.url(), link.description())).toList());
    }

    @Override @GetMapping("/admin/friend-links")
    public Response<List<Item>> ownedList() {
        return ok(links.ownedList(session.currentId()).stream().map(this::item).toList());
    }

    @Override @PostMapping("/admin/friend-links")
    public Response<Item> create(@RequestBody Save input) {
        return ok(item(links.create(session.currentId(), edit(input))));
    }

    @Override @PutMapping("/admin/friend-links/{id}")
    public Response<Item> replace(@PathVariable("id") long id, @RequestBody Save input) {
        return ok(item(links.replace(session.currentId(), id, edit(input))));
    }

    @Override @DeleteMapping("/admin/friend-links/{id}")
    public Response<Void> remove(@PathVariable("id") long id, @RequestParam("version") Long version) {
        links.remove(session.currentId(), id, version);
        return ok(null);
    }

    private FriendLink.Edit edit(Save input) {
        return new FriendLink.Edit(input.name(), input.url(), input.description(), input.sortOrder(),
                input.visible(), input.version());
    }

    private Item item(FriendLink link) {
        return new Item(link.id(), link.name(), link.url(), link.description(), link.sortOrder(),
                link.visible(), link.version());
    }

    private <T> Response<T> ok(T data) { return new Response<>("0000", "成功", data); }
}
