package daoha.top.api;

import daoha.top.api.response.Response;

/** 站主按邮箱查找已验证读者，管理其站内访问资格。 */
public interface IAdminReaderService {
    record StatusChange(String status) {}
    record ManagedProfile(long id, String nickname, String email, String status) {}
    Response<ManagedProfile> find(String email);
    Response<ManagedProfile> updateStatus(long id, StatusChange request);
}
