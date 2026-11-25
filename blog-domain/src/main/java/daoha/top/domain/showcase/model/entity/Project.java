package daoha.top.domain.showcase.model.entity;

import daoha.top.types.exception.SiteException;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/** 作品介绍。开发阶段与是否对访客展示分别维护。 */
public record Project(String name, String slug, String summary, String bodyMarkdown, Long coverMediaId,
                      List<String> techStack, String repositoryUrl, String demoUrl, String developmentStage,
                      Integer featuredRank, Integer sortOrder) implements ShowcaseDetails<Project> {
    private static final Set<String> STAGES = Set.of("DEVELOPING", "COMPLETED", "MAINTAINING", "ARCHIVED");

    public Project normalized() {
        List<String> stack = techStack == null ? List.of() : techStack.stream()
                .filter(Objects::nonNull).map(String::strip).filter(s -> !s.isEmpty()).distinct().toList();
        return new Project(ShowcaseFields.text(name == null ? "" : name.strip(), 200, "作品名称"),
                ShowcaseFields.slug(slug), ShowcaseFields.text(summary, 500, "作品简介"),
                bodyMarkdown == null ? "" : bodyMarkdown, coverMediaId, stack,
                ShowcaseFields.link(repositoryUrl, false, "源码地址"), ShowcaseFields.link(demoUrl, false, "演示地址"),
                ShowcaseFields.option(developmentStage, "DEVELOPING", STAGES, "开发阶段"),
                ShowcaseFields.nonnegative(featuredRank, "精选排名"), ShowcaseFields.nonnegative(sortOrder == null ? 0 : sortOrder, "展示顺序"));
    }

    public Long mediaId() { return coverMediaId; }
    public String markdown() { return bodyMarkdown; }
    public boolean publicWhenPublished() { return true; }

    public void requirePublishable() {
        if (name == null || name.isBlank()) throw SiteException.invalid("发布作品时请填写名称");
    }
}
