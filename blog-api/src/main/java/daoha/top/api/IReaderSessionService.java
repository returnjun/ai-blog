package daoha.top.api;

import daoha.top.api.dto.ReaderAuthDTO;
import daoha.top.api.response.Response;

/** 本站读者注册、找回密码和会话接口，与站主管理入口独立。 */
public interface IReaderSessionService {
    Response<Void> register(ReaderAuthDTO.Email data);
    Response<Void> verify(ReaderAuthDTO.Verify data);
    Response<ReaderAuthDTO.Profile> login(ReaderAuthDTO.Login data);
    Response<ReaderAuthDTO.Profile> current();
    Response<Void> logout();
    Response<Void> forgot(ReaderAuthDTO.Email data);
    Response<Void> reset(ReaderAuthDTO.Reset data);
}
