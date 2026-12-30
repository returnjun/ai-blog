package daoha.top.domain.studioai;

import java.util.List;
import java.util.Optional;

/** 写作助手只读取站主授权的资料，最终的文章发布由应用服务处理。 */
public interface StudioAiModel {
    record Catalog(String defaultModel, List<String> models) {}
    record ChatLine(String role, String content) {}
    record Image(String mime, byte[] data) {}
    record ArticleRead(long id, int version, Long seoVersion) {
        public ArticleRead(long id,int version) { this(id,version,null); }
    }
    record Answer(String text, String title, String summary, String bodyMarkdown, List<String> tags, ArticleEdit edit) {
        public Answer(String text,String title,String summary,String bodyMarkdown,List<String> tags) {
            this(text,title,summary,bodyMarkdown,tags,null);
        }
    }

    record FileInput(String json, boolean hasMore) {}

    interface Tools {
        FileInput fileInput();
        String searchArticles(String query, int page);
        String listArticleSeries(String query, int page);
        String readArticleSeries(long seriesId, int page);
        String readArticle(long articleId, int offset);
        String readSeo(long articleId, boolean audit);
        Optional<ArticleRead> singleArticleRead();
        String searchProjects(String query, int page);
        String readProject(long projectId, int offset);
        String searchCatalogTools(String query, int page);
        String readCatalogTool(long toolId, int offset);
        String searchMemory(String query, int page);
        String readMemory(int offset);
        String readAttachment(long fileId, int offset);
        String searchMedia(String query,int page);
        String listVersions(long articleId,Integer before);
        boolean webAllowed();
        String searchWeb(boolean pictures);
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
