package daoha.top.api;

import daoha.top.api.dto.DecisionDTO;
import daoha.top.api.dto.PageDTO;
import daoha.top.api.response.Response;

public interface IDecisionService {
    Response<DecisionDTO.Board> list(String from, String date, boolean mine, int page, int pageSize, String as);
    Response<DecisionDTO> publish(DecisionDTO.Publish input, String as);
    Response<Void> withdraw(long id, String as);
    Response<PageDTO<DecisionDTO.Comment>> comments(long id, int page, int pageSize, String as);
    Response<DecisionDTO.Comment> comment(long id, DecisionDTO.Message input, String as);
    Response<Void> withdrawComment(long id, long commentId, String as);
}
