package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.media.adapter.port.IFileStore;
import daoha.top.domain.media.model.valobj.StorageLocation;
import daoha.top.types.exception.SiteException;
import java.io.*;
import java.nio.file.*;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 上传根目录由部署方确定。对外 URL 和原始文件名都不参与拼接。 */
@Component
public class LocalFileStore implements IFileStore {
    private final Path root;
    public LocalFileStore(@Value("${personal-site.upload-dir:./data/uploads}") String directory) {
        root = Path.of(directory).toAbsolutePath().normalize();
    }
    @Override
    public String provider() { return "LOCAL"; }

    @Override
    public String displayName() { return "本地存储"; }

    @Override
    public StorageLocation newLocation() {
        return new StorageLocation(provider(), null, UUID.randomUUID().toString());
    }

    private Path resolve(StorageLocation location) {
        if (!provider().equals(location.provider()) || location.bucket() != null) {
            throw new IllegalStateException("本地存储位置无效");
        }
        Path path = root.resolve(location.key()).normalize();
        if (path.equals(root) || !path.startsWith(root)) throw new IllegalStateException("无效的媒体存储位置");
        Path current = root;
        for (Path part : root.relativize(path)) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current)) throw new IllegalStateException("媒体存储位置包含符号链接");
        }
        return path;
    }
    @Override
    public long writeNew(StorageLocation location, InputStream input) {
        try {
            Files.createDirectories(root);
            try (OutputStream out = Files.newOutputStream(resolve(location), StandardOpenOption.CREATE_NEW)) {
                return input.transferTo(out);
            }
        } catch (IOException e) { throw new UncheckedIOException("本地文件写入失败", e); }
    }
    @Override
    public InputStream open(StorageLocation location) {
        try { return Files.newInputStream(resolve(location), LinkOption.NOFOLLOW_LINKS); }
        catch (NoSuchFileException e) { throw SiteException.notFound("文件不存在"); }
        catch (IOException e) { throw new UncheckedIOException("文件读取失败", e); }
    }
    @Override
    public void delete(StorageLocation location) {
        try { Files.deleteIfExists(resolve(location)); }
        catch (IOException e) { throw new UncheckedIOException("文件清理失败，可再次尝试", e); }
    }
}
