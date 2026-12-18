package daoha.top.infrastructure.dao;

import daoha.top.infrastructure.dao.po.ReaderAccountPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 读者身份和临时凭据的数据库操作；SQL 集中于 reader_account_mapper.xml。 */
@Mapper
public interface IReaderAccountDao {
    void ensurePending(@Param("email") String email);
    ReaderAccountPO lock(@Param("email") String email);
    String challengeHash(@Param("id") long id, @Param("purpose") String purpose);
    void replaceChallenge(@Param("id") long id, @Param("purpose") String purpose, @Param("hash") String hash);
    int consume(@Param("id") long id, @Param("purpose") String purpose, @Param("hash") String hash);
    void activate(@Param("id") long id, @Param("nickname") String nickname, @Param("hash") String hash);
    void changePassword(@Param("id") long id, @Param("hash") String hash);
    void deleteSessions(@Param("id") long id);
    void pruneExpired(@Param("id") long id);
    void insertSession(@Param("id") long id, @Param("hash") String hash);
    ReaderAccountPO findSession(@Param("hash") String hash);
    void revokeSession(@Param("hash") String hash);
    ReaderAccountPO findVerified(@Param("email") String email);
    ReaderAccountPO lockVerified(@Param("id") long id);
    void setStatus(@Param("id") long id, @Param("status") String status);
    void deleteChallenges(@Param("id") long id);
}
