package daoha.top.domain.decision.adapter.port;

import daoha.top.domain.decision.model.valobj.DecisionPhotos;
import java.io.InputStream;

/** 文件与决定同一次提交。读取只允许访问尚未撤回的决定。 */
public interface IDecisionPhotoStore {
    record Photo(String mime, long size, InputStream content) {}
    void save(long decisionId, DecisionPhotos images);
    Photo open(long decisionId, int position);
}
