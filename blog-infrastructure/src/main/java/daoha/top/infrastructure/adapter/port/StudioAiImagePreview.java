package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.studioai.StudioAiModel.Image;
import daoha.top.types.exception.SiteException;
import javax.imageio.*;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.*;

/** Only prepares the outbound model request. The private upload and the published article retain the original. */
final class StudioAiImagePreview {
    private static final int LONG_EDGE=1536, TARGET=640*1024;
    private static final long MAX_SOURCE_PIXELS=100_000_000L;
    private StudioAiImagePreview() {}

    static Image prepare(Image original) {
        byte[] bytes=original.data();
        try(var input=new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers=ImageIO.getImageReaders(input);
            // A stock JDK has no WebP decoder. Pass through accepted WebP unchanged without allocating a raster.
            if(!readers.hasNext()) return original;
            var reader=readers.next();
            try {
                reader.setInput(input,true,true);
                int w=reader.getWidth(0),h=reader.getHeight(0);
                if(w<=0 || h<=0 || (long)w*h>MAX_SOURCE_PIXELS || Math.max(w,h)>65_535)
                    throw SiteException.invalid("图片像素过大，请缩小后再发送；媒体库原图未更改");
                if(Math.max(w,h)<=LONG_EDGE && bytes.length<=TARGET) return original;
                var params=reader.getDefaultReadParam();
                int sample=Math.max(1,Math.max(w,h)/LONG_EDGE);
                params.setSourceSubsampling(sample,sample,0,0);
                BufferedImage raster=reader.read(0,params);
                if(raster==null) return original;
                int orientation=orientation(bytes);
                boolean alpha=raster.getColorModel().hasAlpha();
                int longest=Math.min(Math.max(w,h),LONG_EDGE);
                Image derivative=null;
                try {
                    while(true) {
                        BufferedImage preview=render(raster,orientation,longest,alpha);
                        try {derivative=encode(preview,alpha);}
                        finally {preview.flush();}
                        if(derivative.data().length<=TARGET || longest<=512) break;
                        longest=Math.max(512,(int)(longest*.78));
                    }
                } finally {raster.flush();}
                // A compact source may be larger in pixels but smaller on the wire. Use its downsized rendition
                // when it actually reduces dimensions without increasing the upload over the target budget.
                return derivative.data().length>bytes.length && Math.max(w,h)<=LONG_EDGE ? original : derivative;
            } finally {reader.dispose();}
        } catch(IOException | IllegalArgumentException e) {
            // A format variant may be accepted by the upstream decoder even if this JDK cannot decode it.
            return original;
        }
    }
    private static BufferedImage render(BufferedImage in,int o,int longest,boolean alpha) {
        int w=in.getWidth(),h=in.getHeight(),ow=o>=5?h:w,oh=o>=5?w:h;
        double scale=Math.min(1d,(double)longest/Math.max(ow,oh));
        int width=Math.max(1,(int)Math.round(ow*scale)),height=Math.max(1,(int)Math.round(oh*scale));
        var out=new BufferedImage(width,height,alpha?BufferedImage.TYPE_INT_ARGB:BufferedImage.TYPE_INT_RGB);
        Graphics2D g=out.createGraphics();
        try {
            g.setComposite(AlphaComposite.Src);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.scale((double)width/ow,(double)height/oh);
            g.transform(switch(o){
                case 2 -> new AffineTransform(-1,0,0,1,w,0);
                case 3 -> new AffineTransform(-1,0,0,-1,w,h);
                case 4 -> new AffineTransform(1,0,0,-1,0,h);
                case 5 -> new AffineTransform(0,1,1,0,0,0);
                case 6 -> new AffineTransform(0,1,-1,0,h,0);
                case 7 -> new AffineTransform(0,-1,-1,0,h,w);
                case 8 -> new AffineTransform(0,-1,1,0,0,w);
                default -> new AffineTransform();
            });
            g.drawImage(in,0,0,null);
        } finally {g.dispose();}
        return out;
    }
    private static Image encode(BufferedImage preview,boolean alpha) throws IOException {
        String format=alpha?"png":"jpeg";
        var writer=ImageIO.getImageWritersByFormatName(format).next();
        var out=new ByteArrayOutputStream();
        try(var stream=new MemoryCacheImageOutputStream(out)){
            writer.setOutput(stream);
            var params=writer.getDefaultWriteParam();
            if(!alpha){params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);params.setCompressionQuality(.82f);}
            writer.write(null,new IIOImage(preview,null,null),params);
        } finally {writer.dispose();}
        return new Image(alpha?"image/png":"image/jpeg",out.toByteArray());
    }
    private static int u(byte[] b,int p){return b[p]&255;}
    private static int word(byte[] b,int p,boolean little){
        return little?u(b,p)|u(b,p+1)<<8:u(b,p)<<8|u(b,p+1);
    }
    private static long dword(byte[] b,int p,boolean little){
        return little?word(b,p,true)|((long)word(b,p+2,true)<<16):((long)word(b,p,false)<<16)|word(b,p+2,false);
    }
    private static int orientation(byte[] b){
        if(b.length<8)return 1;
        if(u(b,0)==0xff && u(b,1)==0xd8){
            for(int p=2;p+4<=b.length && u(b,p)==0xff;){
                while(p<b.length && u(b,p)==0xff)p++;
                if(p>=b.length)break;
                int marker=u(b,p++);if(marker==0xda||marker==0xd9||p+2>b.length)break;
                int len=word(b,p,false);
                if(len<2 || len>b.length-p)break;
                if(marker==0xe1 && len>=8 && dword(b,p+2,false)==0x45786966L && word(b,p+6,false)==0)
                    return tiff(b,p+8,p+len);
                p+=len;
            }
        } else if(dword(b,0,false)==0x89504e47L) {
            for(int p=8;p+12<=b.length;){
                long n=dword(b,p,false);if(n>b.length-p-12)break;
                if(dword(b,p+4,false)==0x65584966L)return tiff(b,p+8,(int)(p+8+n));
                p+=(int)n+12;
            }
        }
        return 1;
    }
    private static int tiff(byte[] b,int start,int end){
        if(end-start<8)return 1;
        int endian=word(b,start,false);boolean little=endian==0x4949;
        if(!little&&endian!=0x4d4d || word(b,start+2,little)!=42)return 1;
        long pos=start+dword(b,start+4,little);
        if(pos<start+8 || pos>end-2)return 1;
        int n=word(b,(int)pos,little);pos+=2;
        for(int i=0;i<n && pos+12<=end;i++,pos+=12){
            int p=(int)pos;
            if(word(b,p,little)==0x112 && word(b,p+2,little)==3 && dword(b,p+4,little)==1){
                int value=word(b,p+8,little);return value>=1 && value<=8?value:1;
            }
        }
        return 1;
    }
}
