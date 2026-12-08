package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.studioai.StudioAiModel.Image;
import daoha.top.types.exception.SiteException;
import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.Random;
import java.util.zip.CRC32;
import static org.junit.jupiter.api.Assertions.*;

class StudioAiImagePreviewIT {
    static byte[] encoded(BufferedImage image,String format) throws Exception {
        var out=new ByteArrayOutputStream();assertTrue(ImageIO.write(image,format,out));return out.toByteArray();
    }
    static byte[] withOrientation(byte[] jpeg,int value) throws Exception{
        byte[] exif={-1,-31,0,34,'E','x','i','f',0,0,'I','I',42,0,8,0,0,0,1,0,18,1,3,0,1,0,0,0,(byte)value,0,0,0,0,0,0,0};
        var out=new ByteArrayOutputStream();out.write(jpeg,0,2);out.write(exif);out.write(jpeg,2,jpeg.length-2);return out.toByteArray();
    }
    static BufferedImage decode(Image image) throws IOException {return ImageIO.read(new ByteArrayInputStream(image.data()));}
    @Test void photoIsReducedForTheModelOnly() throws Exception {
        var raster=new BufferedImage(2812,2664,BufferedImage.TYPE_INT_RGB);
        var random=new Random(25319067);
        int[] row=new int[raster.getWidth()];
        for(int y=0;y<raster.getHeight();y++){
            for(int x=0;x<row.length;x++)row[x]=random.nextInt(0x1000000);
            raster.setRGB(0,y,row.length,1,row,0,row.length);
        }
        byte[] original=encoded(raster,"jpeg");raster.flush();
        var sha=MessageDigest.getInstance("SHA-256");byte[] before=sha.digest(original);
        var thumbnail=StudioAiImagePreview.prepare(new Image("image/jpeg",original));
        assertArrayEquals(before,sha.digest(original));
        assertEquals("image/jpeg",thumbnail.mime());
        assertTrue(thumbnail.data().length<=640*1024);assertTrue(thumbnail.data().length < original.length/2);
        BufferedImage out=decode(thumbnail);
        assertTrue(out.getWidth()<=1536);assertEquals(2812d/2664,out.getWidth()/(double)out.getHeight(),.01);
    }
    @Test void rotationsAndMirrorsPreserveWhereTheSubjectWas() throws Exception {
        var in=new BufferedImage(1800,600,BufferedImage.TYPE_INT_RGB);var g=in.createGraphics();
        g.setColor(java.awt.Color.BLUE);g.fillRect(0,0,1800,600);
        g.setColor(java.awt.Color.RED);g.fillRect(0,0,600,600);g.dispose();
        byte[] src=encoded(in,"jpeg");
        for(int o=1;o<=8;o++){
            var out=decode(StudioAiImagePreview.prepare(new Image("image/jpeg",withOrientation(src,o))));
            boolean swap=o>=5;
            assertEquals(swap?512:1536,out.getWidth());assertEquals(swap?1536:512,out.getHeight());
            boolean leadingRed=o==1||o==4||o==5||o==6;
            int x=swap?out.getWidth()/2:out.getWidth()*(leadingRed?1:9)/10;
            int y=swap?out.getHeight()*(leadingRed?1:9)/10:out.getHeight()/2;
            var color=new java.awt.Color(out.getRGB(x,y));
            assertTrue(color.getRed()>220 && color.getBlue()<35,"orientation "+o);
        }
    }
    @Test void transparentDrawingsAndSmallOriginalsKeepTheirAppearance() throws Exception {
        var in=new BufferedImage(1900,400,BufferedImage.TYPE_INT_ARGB);var g=in.createGraphics();
        g.setColor(java.awt.Color.GREEN);g.fillRect(700,0,500,400);g.dispose();
        var reduced=StudioAiImagePreview.prepare(new Image("image/png",encoded(in,"png")));
        var out=decode(reduced);assertEquals("image/png",reduced.mime());assertEquals(0,out.getRGB(0,0)>>>24);
        assertEquals(255,out.getRGB(out.getWidth()/2,out.getHeight()/2)>>>24);
        var small=new Image("image/png",encoded(new BufferedImage(9,8,BufferedImage.TYPE_INT_ARGB),"png"));
        assertSame(small,StudioAiImagePreview.prepare(small));
    }
    @Test void pixelBudgetIsEnforcedBeforeRasterAllocation() throws Exception {
        byte[] png=encoded(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png");
        var bytes=ByteBuffer.wrap(png);bytes.putInt(16,20000);bytes.putInt(20,20000);
        var crc=new CRC32();crc.update(png,12,17);bytes.putInt(29,(int)crc.getValue());
        assertEquals(SiteException.Kind.INVALID,assertThrows(SiteException.class,()->StudioAiImagePreview.prepare(new Image("image/png",png))).kind());
    }
    @Test void aDirectFinalDraftUsesTheSameValidatedFieldsAsAnArticleToolCall() {
        String json="{\"title\":\"测试信\",\"summary\":\"春日记录\",\"bodyMarkdown\":\"阅读正文。\",\"tags\":[\"阅读\"]}";
        var plain=StudioAiModelClient.directArticle(json);
        assertEquals("测试信",plain.title());
        assertEquals(plain,StudioAiModelClient.directArticle("```json\n"+json+"\n```"));
        assertNull(StudioAiModelClient.directArticle("这只是一个问题，尚未成稿"));
        assertNull(StudioAiModelClient.directArticle("请确认：\n"+json));
        assertThrows(daoha.top.domain.studioai.StudioAiModel.Unavailable.class,
                ()->StudioAiModelClient.directArticle("{\"title\":\"只有标题\"}"));
    }
}
