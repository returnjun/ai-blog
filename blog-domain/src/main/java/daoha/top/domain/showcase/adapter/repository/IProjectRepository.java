package daoha.top.domain.showcase.adapter.repository;

import daoha.top.domain.showcase.model.entity.Project;
import daoha.top.domain.showcase.model.entity.ShowcaseEntry;

import java.util.List;

/** 作品展示与管理所需的仓储能力。 */
public interface IProjectRepository extends IShowcaseRepository<Project> {
    List<ShowcaseEntry<Project>> listPublic(String stage, String tech, long offset, int size);
    long countPublic(String stage, String tech);
}
