package daoha.top.api.dto;

import java.time.Instant;
import java.util.List;

public record ArticleSeriesDTO(long id, String name) {
    public record Detail(long id, String name, long version, List<Entry> articles) {}
    public record Entry(long id, String title, String articleType, String status, String visibility,
                        Instant deletedAt, Instant scheduledAt) {}
    public record Rename(String name, String version) {}
    public record Order(List<String> articleIds, String version) {}
    public record Create(String name) {}
    public record Published(long id, String name, long articleCount) {}
}
