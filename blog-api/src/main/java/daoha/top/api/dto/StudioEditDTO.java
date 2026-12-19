package daoha.top.api.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public final class StudioEditDTO {
    private StudioEditDTO() {}
    public record Input(String operation, Map<String,Object> fields) {}
    public record Confirm(Integer version,List<Long> publicMedia) {}
    public record Ticket(long id,String requestId,String operation,String state,Long articleId,Integer version) {}
    public record Picture(long id,String name,String visibility) {}
    public record Revision(int version,String title,Instant savedAt) {}
    public record Copy(String slug,String title,String summary,String bodyMarkdown,String articleType,Long categoryId,
                       List<String> tags,String visibility,LocalDate contentDate,Instant publishedAt,Long coverMediaId,Integer featuredRank) {}
    public record Preview(Ticket ticket, Copy before, Copy after, String status, List<Picture> expose) {}
    public record Search(String query,boolean pictures) {}
    public record Hit(String title,String url,String description) {}
}
