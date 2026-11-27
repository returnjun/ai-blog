package daoha.top.domain.identity.model.entity;

/** 登录读者的私有资料；公开评论只使用昵称。 */
public record ReaderIdentity(long id, String email, String nickname) {}
