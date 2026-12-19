package daoha.top.infrastructure.dao;

import daoha.top.infrastructure.dao.po.DecisionPO;
import daoha.top.infrastructure.dao.po.DecisionCommentPO;
import daoha.top.infrastructure.dao.po.DecisionPhotoPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDate;
import java.util.List;

@Mapper
public interface IDecisionDao {
    record Filter(Long readerId, Long adminId, LocalDate date) {}
    record DayRow(LocalDate date, long count) {}
    List<DecisionPO> list(@Param("filter") Filter filter, @Param("offset") long offset, @Param("limit") int limit);
    long count(@Param("filter") Filter filter);
    List<DayRow> timeline(@Param("filter") Filter filter, @Param("from") LocalDate from, @Param("through") LocalDate through);
    Long lockActive(@Param("readerId") Long readerId, @Param("adminId") Long adminId);
    long recentWrites(@Param("readerId") long readerId);
    int insert(DecisionPO entry);
    DecisionPO find(@Param("id") long id);
    DecisionPO visibleAuthor(@Param("id") long id, @Param("lock") boolean lock);
    int remove(@Param("id") long id);
    int insertPhoto(DecisionPhotoPO photo);
    DecisionPhotoPO visiblePhoto(@Param("id") long id, @Param("position") int position);
    List<DecisionCommentPO> comments(@Param("id") long id, @Param("offset") long offset, @Param("limit") int limit);
    long commentCount(@Param("id") long id);
    int insertComment(DecisionCommentPO comment);
    DecisionCommentPO findComment(@Param("id") long id);
    DecisionCommentPO lockCommentAuthor(@Param("id") long id, @Param("commentId") long commentId);
    int removeComment(@Param("id") long id, @Param("commentId") long commentId);
}
