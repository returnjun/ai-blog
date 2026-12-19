package daoha.top.infrastructure.dao.po;

import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class DecisionPO {
    private Long id;
    private Long readerId;
    private Long adminId;
    private String nickname;
    private LocalDate decidedOn;
    private String title;
    private String detail;
    private LocalDateTime createdAt;
    private long commentCount;
    private int imageCount;
}
