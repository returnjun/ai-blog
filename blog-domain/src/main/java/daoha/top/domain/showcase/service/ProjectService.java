package daoha.top.domain.showcase.service;

import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.domain.publication.service.factory.PublicationRuleFactory;
import daoha.top.domain.showcase.adapter.repository.IProjectRepository;
import daoha.top.domain.showcase.model.entity.Project;
import daoha.top.domain.showcase.model.entity.ShowcaseEntry;
import daoha.top.types.model.PageResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 作品的公开检索与维护。 */
@Service
public class ProjectService extends ShowcaseEditor<Project> {
    private final IProjectRepository repository;

    public ProjectService(IProjectRepository repository, PublicationRuleFactory publication,
                          StudioActivityService activity) {
        super(repository, publication, activity, "PROJECT_");
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public PageResult<ShowcaseEntry<Project>> listPublic(String stage, String tech, int page, int size) {
        String stageFilter = stage == null || stage.isBlank() ? null : stage.strip();
        String techFilter = tech == null || tech.isBlank() ? null : tech.strip();
        return new PageResult<>(repository.listPublic(stageFilter, techFilter, offset(page, size), size),
                repository.countPublic(stageFilter, techFilter));
    }
}
