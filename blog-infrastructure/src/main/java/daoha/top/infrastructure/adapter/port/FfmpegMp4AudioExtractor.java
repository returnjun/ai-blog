package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.media.adapter.port.IMp4AudioExtractor;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
public class FfmpegMp4AudioExtractor implements IMp4AudioExtractor {
    private static final long LIMIT = 25L * 1024 * 1024;
    private static final List<String> INPUT = List.of("-v", "error", "-protocol_whitelist", "file",
            "-f", "mov", "-enable_drefs", "0", "-use_absolute_path", "0", "-i");

    @Override
    public InputStream extract(InputStream video) {
        try {
            // The movie index can be at the end. Seek on a private temporary file, never a user-supplied path.
            Path input = Files.createTempFile("blog-movie-", ".mp4");
            try {
                try (var sink = Files.newOutputStream(input)) {
                    video.transferTo(sink);
                }
                if (Files.size(input) > LIMIT) throw SiteException.invalid("MP4 文件不能超过 25 MB");
                var probe = new ArrayList<>(List.of("ffprobe", "-select_streams", "a:0", "-show_entries",
                        "stream=codec_name", "-of", "default=nw=1:nk=1"));
                probe.addAll(INPUT);
                probe.add(input.toString());
                String codec = run(probe, 4);
                if (codec.isBlank()) throw SiteException.invalid("这个 MP4 没有音轨，请选择带声音的视频");
                return convert(input, "aac".equals(codec));
            } finally {
                Files.deleteIfExists(input);
            }
        } catch (IOException ex) {
            throw new UncheckedIOException("无法处理临时音频文件", ex);
        }
    }

    private InputStream convert(Path input, boolean copyAac) throws IOException {
        Path output = Files.createTempFile("blog-track-", ".m4a");
        try {
            var command = new ArrayList<>(List.of("ffmpeg", "-nostdin", "-y", "-xerror", "-abort_on", "empty_output"));
            command.addAll(INPUT);
            command.addAll(List.of(input.toString(), "-map", "0:a:0", "-vn", "-sn", "-dn",
                    "-map_chapters", "-1", "-map_metadata", "-1", "-map_metadata:s:a", "-1"));
            // Keep AAC packets intact. Convert other MP4 codecs to a browser-playable AAC track.
            command.addAll(copyAac ? List.of("-c:a", "copy") : List.of("-c:a", "aac", "-b:a", "192k", "-ac", "2"));
            command.addAll(List.of("-fs", Long.toString(LIMIT + 1), "-movflags", "+faststart", "-f", "ipod", output.toString()));
            run(command, 20);
            if (Files.size(output) > LIMIT) throw SiteException.invalid("提取的音频超过 25 MB，请先裁剪视频");
            return Files.newInputStream(output, StandardOpenOption.DELETE_ON_CLOSE);
        } catch (IOException | RuntimeException ex) {
            Files.deleteIfExists(output);
            throw ex;
        }
    }

    private String run(List<String> command, int seconds) throws IOException {
        Process process;
        try {
            process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException unavailable) {
            throw SiteException.conflict("服务器无法启动 FFmpeg 或 ffprobe，请先安装并加入 PATH");
        }
        // Only ffprobe writes to stdout, at most one codec name.
        try (var output = process.getInputStream()) {
            process.getOutputStream().close();
            if (!process.waitFor(seconds, TimeUnit.SECONDS)) throw SiteException.invalid("提取音轨超时，请先裁剪视频再试");
            if (process.exitValue() != 0) throw SiteException.invalid("无法提取音轨，请检查 MP4 是否完整且包含可用的声音");
            return new String(output.readNBytes(128), StandardCharsets.UTF_8).strip();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw SiteException.conflict("提取音轨已中断，请重试");
        } finally {
            if (process.isAlive()) process.destroyForcibly().onExit().join();
        }
    }
}
