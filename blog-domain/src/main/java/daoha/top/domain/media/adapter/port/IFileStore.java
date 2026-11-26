package daoha.top.domain.media.adapter.port;

import daoha.top.domain.media.model.valobj.StorageLocation;
import java.io.InputStream;

/** 文件存储策略。实现由基础设施层提供，领域层通过存储位置访问文件。 */
public interface IFileStore {
    /** 与媒体元数据中的 storage_provider 对应。 */
    String provider();

    /** 管理员选择新文件存储方式时看到的名称。 */
    String displayName();

    /** 为新文件分配位置。此时只生成元数据，写入由 writeNew 完成。 */
    StorageLocation newLocation();

    /** 创建新文件并返回字节数，目标已存在时应拒绝覆盖。 */
    long writeNew(StorageLocation location, InputStream input);

    InputStream open(StorageLocation location);

    /** 清理指定文件，重复清理已经移除的文件也应成功。 */
    void delete(StorageLocation location);
}
