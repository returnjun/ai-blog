package daoha.top.infrastructure.dao.po;

import lombok.Data;

@Data
public class DecisionPhotoPO {
    private long decisionId;
    private int positionNo;
    private String storageProvider;
    private String bucket;
    private String objectKey;
    private String mimeType;
    private long byteSize;
}
