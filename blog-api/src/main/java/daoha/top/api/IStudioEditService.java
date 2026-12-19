package daoha.top.api;

import daoha.top.api.dto.StudioEditDTO.*;
import daoha.top.api.response.Response;
import java.util.List;

public interface IStudioEditService {
    Response<Preview> propose(Input input);
    Response<Preview> review(long id);
    Response<Ticket> apply(long id,Confirm input);
    Response<Ticket> dismiss(long id);
    Response<List<Revision>> versions(long id,Integer before);
    Response<List<Picture>> pictures(String query,int page);
    Response<List<Hit>> search(Search input);
}
