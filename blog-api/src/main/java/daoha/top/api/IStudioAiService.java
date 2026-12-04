package daoha.top.api;

import daoha.top.api.dto.StudioAiDTO.*;
import daoha.top.api.response.Response;
import java.util.List;

public interface IStudioAiService {
    Response<List<Conversation>> list();
    Response<Conversation> create();
    Response<Detail> detail(long id);
    Response<Detail> send(long id, Send input);
}
