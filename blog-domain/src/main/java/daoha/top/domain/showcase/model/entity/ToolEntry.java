package daoha.top.domain.showcase.model.entity;

import daoha.top.types.exception.SiteException;

import java.util.Set;

/** 工具的展示条目，包括访问入口和目录可见性。 */
public record ToolEntry(String name, String slug, String description, Long iconMediaId, String entryUrl,
                        String visibility, Integer sortOrder) implements ShowcaseDetails<ToolEntry> {
    public ToolEntry normalized() {
        return new ToolEntry(ShowcaseFields.text(name == null ? "" : name.strip(), 100, "工具名称"),
                ShowcaseFields.slug(slug), description == null ? "" : description, iconMediaId,
                ShowcaseFields.link(entryUrl, true, "工具入口"),
                ShowcaseFields.option(visibility, "PRIVATE", Set.of("PUBLIC", "PRIVATE"), "工具可见性"),
                ShowcaseFields.nonnegative(sortOrder == null ? 0 : sortOrder, "展示顺序"));
    }

    public Long mediaId() { return iconMediaId; }
    public String markdown() { return description; }
    public boolean publicWhenPublished() { return "PUBLIC".equals(visibility); }

    public void requirePublishable() {
        if (name == null || name.isBlank() || entryUrl == null || entryUrl.isBlank()) {
            throw SiteException.invalid("发布工具时请填写名称和访问入口");
        }
    }
}
