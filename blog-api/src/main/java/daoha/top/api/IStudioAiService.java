package daoha.top.api;

import daoha.top.api.dto.StudioAiDTO.*;
import daoha.top.api.response.Response;
import java.util.List;

public interface IStudioAiService {
    Response<Models> models();
    Response<List<Conversation>> list();
    Response<Conversation> create();
    Response<Detail> detail(long id);
    Response<Void> delete(long id);
    Response<Detail> send(long id, Send input);
    Response<Task> submitFirst(Send input);
    Response<Task> firstTask(String requestId);
    Response<Task> submit(long id, Send input);
    Response<Task> task(long id, String requestId);
    Response<Task> retry(long id, String requestId, Retry input);
}
