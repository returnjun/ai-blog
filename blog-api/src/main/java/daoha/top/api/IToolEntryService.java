package daoha.top.api;

import daoha.top.api.dto.PageDTO;
import daoha.top.api.dto.ToolEntryDTO;
import daoha.top.api.dto.ShowcaseVersionDTO;
import daoha.top.api.response.Response;

/** 工具目录的公开读取和后台维护契约。 */
public interface IToolEntryService {
    Response<PageDTO<ToolEntryDTO.Public>> listPublic(int page, int size);
    Response<ToolEntryDTO.Public> publicDetail(String slug);
    Response<PageDTO<ToolEntryDTO.Admin>> listOwned(boolean inTrash, int page, int size);
    Response<ToolEntryDTO.Admin> ownedDetail(long id);
    Response<ToolEntryDTO.Admin> create(ToolEntryDTO.Edit request);
    Response<ToolEntryDTO.Admin> update(long id, ToolEntryDTO.Edit request);
    Response<ToolEntryDTO.Admin> change(long id, String action, ShowcaseVersionDTO request);
}
