package daoha.top.api;

import daoha.top.api.dto.StudioActivityDTO;
import daoha.top.api.response.Response;

public interface IStudioActivityService {
    Response<StudioActivityDTO> activity(Integer year);
    Response<StudioActivityDTO.PublicMonth> publicActivity();
}
