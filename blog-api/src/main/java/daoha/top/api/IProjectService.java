package daoha.top.api;

import daoha.top.api.dto.PageDTO;
import daoha.top.api.dto.ProjectDTO;
import daoha.top.api.dto.ShowcaseVersionDTO;
import daoha.top.api.response.Response;

/** 作品目录的公开读取和后台维护契约。 */
public interface IProjectService {
    Response<PageDTO<ProjectDTO.Public>> listPublic(String developmentStage, String tech, int page, int size);
    Response<ProjectDTO.Public> publicDetail(String slug);
    Response<PageDTO<ProjectDTO.Admin>> listOwned(boolean inTrash, int page, int size);
    Response<ProjectDTO.Admin> ownedDetail(long id);
    Response<ProjectDTO.Admin> create(ProjectDTO.Edit request);
    Response<ProjectDTO.Admin> update(long id, ProjectDTO.Edit request);
    Response<ProjectDTO.Admin> change(long id, String action, ShowcaseVersionDTO request);
}
