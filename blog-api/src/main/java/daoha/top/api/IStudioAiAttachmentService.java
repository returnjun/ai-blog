package daoha.top.api;

import daoha.top.api.response.Response;
import java.io.InputStream;

public interface IStudioAiAttachmentService {
    record Attachment(long id, String name, String mime, long size) {}
    record Download(Attachment attachment, InputStream input) {}
    Response<Attachment> upload(String name, InputStream input);
    Response<Void> remove(long id);
    Download open(long id);
}
