package daoha.top.domain.studioai;

import java.util.List;

/** 写作助手只读取站主授权的资料，最终的文章发布由应用服务处理。 */
public interface StudioAiModel {
    record Catalog(String defaultModel, List<String> models) {}
    record ChatLine(String role, String content) {}
    record Image(String mime, byte[] data) {}
    record Answer(String text, String title, String summary, String bodyMarkdown, List<String> tags) {}

    interface Tools {
        String searchArticles(String query, int page);
        String readArticle(long articleId, int offset);
        String searchProjects(String query, int page);
        String readProject(long projectId, int offset);
        String searchMemory(String query, int page);
        String readMemory(int offset);
        String readAttachment(long fileId, int offset);
    }

    final class Unavailable extends RuntimeException {
        public Unavailable(String message) { super(message); }
    }

    static boolean validId(String id) {
        return id != null && !id.isBlank() && id.equals(id.strip()) && id.codePointCount(0, id.length()) <= 200
                && id.codePoints().noneMatch(Character::isISOControl);
    }

    String defaultModel();
    Catalog catalog();
    Answer respond(String selectedModel, List<ChatLine> history, String instruction, List<Image> images,
                   boolean publish, String type, Tools tools);
    default Answer respond(List<ChatLine> history, String instruction, List<Image> images,
                           boolean publish, String type, Tools tools) {
        return respond(defaultModel(), history, instruction, images, publish, type, tools);
    }
}
