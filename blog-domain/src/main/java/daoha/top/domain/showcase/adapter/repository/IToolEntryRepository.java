package daoha.top.domain.showcase.adapter.repository;

import daoha.top.domain.showcase.model.entity.ToolEntry;
import daoha.top.domain.showcase.model.entity.ShowcaseEntry;

import java.util.List;

/** 工具目录展示与管理所需的仓储能力。 */
public interface IToolEntryRepository extends IShowcaseRepository<ToolEntry> {
    List<ShowcaseEntry<ToolEntry>> listPublic(long offset, int size);
    long countPublic();
}
