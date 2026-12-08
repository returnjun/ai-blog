package daoha.top.domain.studioai;

import java.io.InputStream;
import java.util.List;

/** 对话私有文件。上传暂存于站主名下，首次发送时在同一事务中绑定会话。 */
public interface StudioAiAttachments {
    int MAX_BYTES = 12 * 1024 * 1024;
    record Info(long id, String name, String mime, long size) {}
    record Download(Info info, InputStream stream) {}
    Info upload(long owner, String name, InputStream input);
    Info owned(long owner, long id);
    Info bind(long owner, long conversationId, long id);
    List<Info> forConversation(long owner, long conversationId);
    Download open(long owner, long id);
    byte[] slice(long owner, long id, long offset, int maximum);
    void removePending(long owner, long id);
    int purgeExpired();
}
