package daoha.top.domain.identity.adapter.repository;

import daoha.top.domain.identity.model.entity.AdminCredential;
import daoha.top.domain.identity.model.entity.AdminIdentity;

import java.util.Optional;

/** 身份域只依赖账号能力，持久化和首次建号的互斥由仓储实现。 */
public interface IAdminUserRepository {
    Optional<AdminCredential> findLoginCredential(String username);
    Optional<AdminIdentity> findEnabled(long id);
    boolean changePassword(AdminCredential expected, String newHash);
    boolean initializeIfEmpty(String username, String hash);
}
