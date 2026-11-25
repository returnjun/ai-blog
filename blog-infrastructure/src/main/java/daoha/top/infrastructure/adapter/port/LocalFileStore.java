package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.media.adapter.port.IFileStore;
import daoha.top.types.exception.SiteException;
import java.io.*;
import java.nio.file.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 上传根目录由部署方确定。对外 URL 和原始文件名都不参与拼接。 */
@Component
public class LocalFileStore implements IFileStore {
    private final Path root;
    public LocalFileStore(@Value("${personal-site.upload-dir:./data/uploads}") String directory) {
        root = Path.of(directory).toAbsolutePath().normalize();
    }
    private Path resolve(String key) {
        Path path = root.resolve(key).normalize();
        if (path.equals(root) || !path.startsWith(root)) throw new IllegalStateException("无效的媒体存储位置");
        Path current = root;
        for (Path part : root.relativize(path)) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current)) throw new IllegalStateException("媒体存储位置包含符号链接");
        }
        return path;
    }
    public long writeNew(String key, InputStream input) {
        try {
            Files.createDirectories(root);
            try (OutputStream out = Files.newOutputStream(resolve(key), StandardOpenOption.CREATE_NEW)) {
                return input.transferTo(out);
            }
        } catch (IOException e) { throw new UncheckedIOException("本地文件写入失败", e); }
    }
    public InputStream open(String key) {
        try { return Files.newInputStream(resolve(key), LinkOption.NOFOLLOW_LINKS); }
        catch (NoSuchFileException e) { throw SiteException.notFound("文件不存在"); }
        catch (IOException e) { throw new UncheckedIOException("文件读取失败", e); }
    }
    public void delete(String key) {
        try { Files.deleteIfExists(resolve(key)); }
        catch (IOException e) { throw new UncheckedIOException("文件清理失败，可再次尝试", e); }
    }
}
