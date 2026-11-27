package daoha.top.domain.media.service;

import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MediaTypeDetectionTest {

    @Test
    void jpegCanStartWithACommentOrWithItsQuantizationTable() throws IOException {
        var encoded = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB), "jpeg", encoded));
        byte[] jfif = encoded.toByteArray();
        assertEquals(0xe0, Byte.toUnsignedInt(jfif[3]));
        // 移除编码器默认插入的 JFIF 段，保留完整的量化表、帧和图像数据。
        int nextSegment = 4 + (Byte.toUnsignedInt(jfif[4]) << 8) + Byte.toUnsignedInt(jfif[5]);
        assertEquals(0xdb, Byte.toUnsignedInt(jfif[nextSegment + 1]));
        for (byte[] metadata : new byte[][] { {}, { (byte) 0xff, (byte) 0xfe, 0, 3, 'x' } }) {
            var photo = new ByteArrayOutputStream();
            photo.write(jfif, 0, 2);
            photo.write(metadata);
            photo.write(jfif, nextSegment, jfif.length - nextSegment);
            byte[] bytes = photo.toByteArray();
            var decoded = ImageIO.read(new ByteArrayInputStream(bytes));
            assertEquals(3, decoded.getWidth());
            assertEquals(2, decoded.getHeight());
            assertMediaType("image/jpeg", bytes);
        }
        assertMediaType("image/jpeg", jfif);
    }

    @Test
    void ordinaryDocumentsAndIncompleteSignaturesRemainAttachments() throws IOException {
        assertMediaType("application/octet-stream", "<p>文档</p>".getBytes(StandardCharsets.UTF_8));
        assertMediaType("application/octet-stream", new byte[] { (byte) 0xff, (byte) 0xd8, (byte) 0xff });
    }

    private static void assertMediaType(String expected, byte[] bytes) throws IOException {
        try (var input = new BufferedInputStream(new ByteArrayInputStream(bytes))) {
            assertEquals(expected, MediaLibraryService.detectType(input));
            assertArrayEquals(bytes, input.readAllBytes(), "识别后仍应从文件开头写入存储");
        }
    }
}
