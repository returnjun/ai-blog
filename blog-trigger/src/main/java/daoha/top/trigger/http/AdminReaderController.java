package daoha.top.trigger.http;

import daoha.top.api.IAdminReaderService;
import daoha.top.api.response.Response;
import daoha.top.domain.identity.model.entity.ManagedReader;
import daoha.top.domain.identity.service.ReaderIdentityService;
import org.springframework.web.bind.annotation.*;

/** 读者属于整个站点。仅已通过后台鉴权的站主可以查询与停用读者账号。 */
@RestController
@RequestMapping("/api/v1/admin/readers")
public class AdminReaderController implements IAdminReaderService {
    private final ReaderIdentityService readers;
    public AdminReaderController(ReaderIdentityService readers) { this.readers = readers; }

    @Override @GetMapping
    public Response<ManagedProfile> find(@RequestParam(defaultValue = "") String email) {
        return profile(readers.findVerified(email));
    }

    @Override @PutMapping("/{id}/status")
    public Response<ManagedProfile> updateStatus(@PathVariable long id, @RequestBody StatusChange request) {
        return profile(readers.updateVerifiedStatus(id, request.status()));
    }

    private Response<ManagedProfile> profile(ManagedReader reader) {
        return new Response<>("0000", "成功", new ManagedProfile(reader.id(), reader.nickname(), reader.email(), reader.status()));
    }
}
