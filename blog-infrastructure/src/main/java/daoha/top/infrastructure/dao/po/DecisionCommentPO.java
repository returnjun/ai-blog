package daoha.top.infrastructure.dao.po;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class DecisionCommentPO {
    private Long id;
    private Long decisionId;
    private Long readerId;
    private Long adminId;
    private String nickname;
    private String body;
    private LocalDateTime createdAt;
}
