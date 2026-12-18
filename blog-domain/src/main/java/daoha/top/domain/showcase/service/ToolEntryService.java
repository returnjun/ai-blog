package daoha.top.domain.showcase.service;

import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.domain.publication.service.factory.PublicationRuleFactory;
import daoha.top.domain.showcase.adapter.repository.IToolEntryRepository;
import daoha.top.domain.showcase.model.entity.ToolEntry;
import daoha.top.domain.showcase.model.entity.ShowcaseEntry;
import daoha.top.types.model.PageResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 工具目录的公开检索与维护。 */
@Service
public class ToolEntryService extends ShowcaseEditor<ToolEntry> {
    private final IToolEntryRepository repository;

    public ToolEntryService(IToolEntryRepository repository, PublicationRuleFactory publication,
                            StudioActivityService activity) {
        super(repository, publication, activity, "TOOL_");
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public PageResult<ShowcaseEntry<ToolEntry>> listPublic(int page, int size) {
        return new PageResult<>(repository.listPublic(offset(page, size), size), repository.countPublic());
    }
}
