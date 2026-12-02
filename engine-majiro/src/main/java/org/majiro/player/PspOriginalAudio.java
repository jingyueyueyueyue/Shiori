package org.majiro.player;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;

/** Original compressed CRI bytes; bounded, rebuildable PCM playback cache. */
final class PspOriginalAudio {
    private static final long BUDGET=64L*1024*1024;
    private static boolean loaded;
    private static native int decodeNative(String input,String output);
    private static long be32(byte[] b,int at) {
        return ((b[at]&255L)<<24)|((b[at+1]&255L)<<16)|((b[at+2]&255L)<<8)|(b[at+3]&255L);
    }
    private static final class Info {
        String extension;
        int channels,rate;
        long samples;
    }
    private static Info info(File source) throws IOException {
        byte[] header=new byte[20];
        try(FileInputStream input=new FileInputStream(source)) {
            int at=0,count;
            while(at<header.length && (count=input.read(header,at,header.length-at))>0)at+=count;
            if(at<header.length)return null;
        }
        if(header[0]!=(byte)0x80 || header[1]!=0)return null;
        int type=header[4]&255;
        boolean adx=type>=2 && type<=4 && header[5]==18 && header[6]==4;
        boolean ahx=(type==0x10 || type==0x11) && header[5]==0 && header[6]==0 && header[18]==6;
        if(!adx && !ahx)return null;
        Info result=new Info();result.extension=ahx?".ahx":".adx";
        result.channels=header[7]&255;result.rate=(int)be32(header,8);result.samples=be32(header,12);
        if(result.channels<1 || result.channels>2 || result.rate<8000 || result.rate>192000 ||
           result.samples<=0 || result.samples*result.channels*2>0xffffffffL-36)
            throw new IOException("invalid original CRI audio header");
        return result;
    }
    static long duration(String path) throws IOException {
        Info details=info(new File(path));
        return details==null?-1:(details.samples*1000/details.rate);
    }
    private static boolean validPcm(File file,Info details) throws IOException {
        long bytes=details.samples*details.channels*2;
        if(!file.isFile() || file.length()!=44+bytes)return false;
        try(RandomAccessFile input=new RandomAccessFile(file,"r")) {
            byte[] h=new byte[44];input.readFully(h);
            java.nio.ByteBuffer b=java.nio.ByteBuffer.wrap(h).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            return b.getInt(0)==0x46464952 && b.getInt(8)==0x45564157 && b.getInt(12)==0x20746d66 &&
                b.getInt(16)==16 && b.getShort(20)==1 && b.getShort(22)==details.channels &&
                b.getInt(24)==details.rate && b.getShort(34)==16 && b.getInt(36)==0x61746164 &&
                Integer.toUnsignedLong(b.getInt(40))==bytes;
        }
    }
    static synchronized String playbackFile(String path,Set<String> protectedPaths) throws Exception {
        File original=new File(path);Info details=info(original);
        if(details==null)return path;
        if(!original.getName().matches("[0-9a-f]{64}\\.[a-z0-9]{1,8}"))
            throw new IOException("original CRI audio requires a verified content cache path");
        File directory=new File(original.getParentFile().getParentFile(),"original-pcm");
        if(!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory())
            throw new IOException("cannot create original audio cache");
        File destination=new File(directory,original.getName().substring(0,64)+".wav");
        if(!validPcm(destination,details)) {
            // vgmstream uses the actual codec suffix when recognizing the file.
            File input=Files.createTempFile(directory.toPath(),"source-",details.extension).toFile();
            File pending=Files.createTempFile(directory.toPath(),"pcm-",".writing").toFile();
            try {
                Files.delete(input.toPath());
                try {Files.createLink(input.toPath(),original.toPath());}
                catch(IOException unavailable) {Files.copy(original.toPath(),input.toPath());}
                if(!loaded){System.loadLibrary("psp_original_audio");loaded=true;}
                if(decodeNative(input.getAbsolutePath(),pending.getAbsolutePath())!=0 || !validPcm(pending,details))
                    throw new IOException("original CRI decoder failed: "+original.getName());
                try(RandomAccessFile output=new RandomAccessFile(pending,"rw")){output.getFD().sync();}
                Files.move(pending.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            } finally {Files.deleteIfExists(input.toPath());Files.deleteIfExists(pending.toPath());}
        }
        destination.setLastModified(System.currentTimeMillis());
        Set<String> keep=new HashSet<String>(protectedPaths);keep.add(destination.getAbsolutePath());
        trimDirectory(directory,keep);
        return destination.getAbsolutePath();
    }
    static void trim(File cacheRoot,Set<String> protectedPaths) {
        trimDirectory(new File(cacheRoot,"media"),protectedPaths);
        trimDirectory(new File(cacheRoot,"original-pcm"),protectedPaths);
    }
    private static void trimDirectory(File directory,Set<String> keep) {
        File[] files=directory.listFiles();if(files==null)return;
        Arrays.sort(files,Comparator.comparingLong(File::lastModified));
        long bytes=0;for(File f:files)if(f.isFile())bytes+=f.length();
        for(File f:files) {
            if(bytes<=BUDGET)break;
            // Never remove temporary publications or a current/next transport.
            if(!f.isFile() || !f.getName().matches("[0-9a-f]{64}\\.[a-z0-9]{1,8}") ||
               keep.contains(f.getAbsolutePath()))continue;
            long size=f.length();if(f.delete())bytes-=size;
        }
    }
}
