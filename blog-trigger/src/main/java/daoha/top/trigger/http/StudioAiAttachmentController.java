package daoha.top.trigger.http;

import daoha.top.api.IStudioAiAttachmentService;
import daoha.top.api.response.Response;
import daoha.top.domain.studioai.StudioAiAttachments;
import daoha.top.domain.studioai.StudioAiConversationService;
import daoha.top.types.exception.SiteException;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/v1/admin/ai/attachments")
public class StudioAiAttachmentController implements IStudioAiAttachmentService {
    private final StudioAiConversationService conversations;
    private final AdminSession session;
    public StudioAiAttachmentController(StudioAiConversationService conversations, AdminSession session) {
        this.conversations = conversations;
        this.session = session;
    }
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Response<Attachment> uploadForm(@RequestParam("file") MultipartFile file) throws IOException {
        long owner = session.currentId();
        if (file.isEmpty() || file.getSize() > StudioAiAttachments.MAX_BYTES)
            throw SiteException.invalid("请选择非空且不超过 12 MiB 的附件");
        try (var input = file.getInputStream()) { return upload(owner, file.getOriginalFilename(), input); }
    }
    @Override public Response<Attachment> upload(String name, InputStream input) {
        return upload(session.currentId(),name,input);
    }
    private Response<Attachment> upload(long owner, String name, InputStream input) {
        return new Response<>("0000","成功",dto(conversations.upload(owner,name,input)));
    }
    private Attachment dto(StudioAiAttachments.Info file) { return new Attachment(file.id(),file.name(),file.mime(),file.size()); }
    @Override @DeleteMapping("/{id}") public Response<Void> remove(@PathVariable("id") long id) {
        conversations.removePending(session.currentId(),id);
        return new Response<>("0000","成功",null);
    }
    @Override public Download open(long id) {
        var result = conversations.open(session.currentId(),id);
        return new Download(dto(result.info()),result.stream());
    }
    @GetMapping("/{id}/download")
    public ResponseEntity<InputStreamResource> download(@PathVariable("id") long id) {
        var opened = open(id);
        var info = opened.attachment();
        var disposition = ContentDisposition.attachment().filename(info.name(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION,disposition.toString()).header("X-Content-Type-Options","nosniff")
                .header("Content-Security-Policy","default-src 'none'; sandbox").contentLength(info.size())
                .body(new InputStreamResource(opened.input()));
    }
}
