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
import java.util.IdentityHashMap;
import android.media.MediaDataSource;
import android.media.MediaPlayer;

/** Original compressed CRI bytes; bounded, rebuildable PCM playback cache. */
final class PspOriginalAudio {
    private static final long BUDGET=64L*1024*1024;
    private static boolean loaded;
    private static native int decodeNative(String input,String output);
    private static native long openStreamNative(String input);
    private static native long streamSizeNative(long handle);
    private static native int readStreamNative(long handle,long position,byte[] output,int offset,int length);
    private static native void closeStreamNative(long handle);
    private static final IdentityHashMap<MediaPlayer,StreamSource> streams=new IdentityHashMap<>();
    private static final Set<String> streamAliases=new HashSet<>();
    private static synchronized void loadDecoder() {
        if(!loaded){System.loadLibrary("psp_original_audio");loaded=true;}
    }

    /** A bounded decoder owned by exactly one MediaPlayer, including while paused. */
    private static final class StreamSource extends MediaDataSource {
        private long handle;
        private final long bytes;
        private final File alias;
        StreamSource(File original,Info details) throws IOException {
            File directory=new File(original.getParentFile().getParentFile(),"original-pcm");
            if(!directory.isDirectory()&&!directory.mkdirs()&&!directory.isDirectory())
                throw new IOException("cannot create original audio cache");
            synchronized(streamAliases){
                alias=Files.createTempFile(directory.toPath(),"stream-",details.extension).toFile();
                streamAliases.add(alias.getAbsolutePath());
            }
            try {
                Files.delete(alias.toPath());
                try {Files.createLink(alias.toPath(),original.toPath());}
                catch(IOException unavailable){Files.copy(original.toPath(),alias.toPath());}
                loadDecoder();
                handle=openStreamNative(alias.getAbsolutePath());
                if(handle==0)throw new IOException("original CRI stream decoder rejected input");
                bytes=streamSizeNative(handle);
                if(bytes!=44+details.samples*details.channels*2)
                    throw new IOException("original CRI stream geometry differs");
            } catch(IOException|RuntimeException|Error failure) {
                if(handle!=0){closeStreamNative(handle);handle=0;}
                try{deleteAlias();}catch(IOException cleanup){failure.addSuppressed(cleanup);}
                throw failure;
            }
        }
        @Override public synchronized int readAt(long position,byte[] output,int offset,int size) throws IOException {
            if(handle==0)throw new IOException("original CRI stream is closed");
            if(position<0||output==null||offset<0||size<0||offset>output.length-size)
                throw new IOException("invalid original CRI stream read");
            if(size==0)return 0;
            int count=readStreamNative(handle,position,output,offset,size);
            if(count< -1)throw new IOException("original CRI streaming decode failed");
            return count;
        }
        @Override public synchronized long getSize() throws IOException {
            if(handle==0)throw new IOException("original CRI stream is closed");
            return bytes;
        }
        @Override public synchronized void close() throws IOException {
            if(handle!=0){closeStreamNative(handle);handle=0;}
            deleteAlias();
        }
        private void deleteAlias() throws IOException {
            synchronized(streamAliases){
                try{Files.deleteIfExists(alias.toPath());}
                finally{streamAliases.remove(alias.getAbsolutePath());}
            }
        }
    }

    static void setDataSource(MediaPlayer player,String path) throws Exception {
        File original=new File(path);Info details=info(original);
        if(details==null){player.setDataSource(path);return;}
        if(!MediaCache.cacheName(original.getName()))
            throw new IOException("original CRI audio requires a materialized media path");
        StreamSource source=new StreamSource(original,details);
        try {
            player.setDataSource(source);
            synchronized(streams){streams.put(player,source);}
        } catch(Exception|Error failure) {
            try{source.close();}catch(IOException cleanup){failure.addSuppressed(cleanup);}
            throw failure;
        }
    }
    static void release(MediaPlayer player) {
        StreamSource source;
        synchronized(streams){source=streams.remove(player);}
        try {player.release();}
        finally {
            if(source!=null)try {source.close();}
            catch(IOException failure){android.util.Log.w("PspOriginalAudio","stream cache cleanup failed",failure);}
        }
    }
    private static long be32(byte[] b,int at) {
        return ((b[at]&255L)<<24)|((b[at+1]&255L)<<16)|((b[at+2]&255L)<<8)|(b[at+3]&255L);
    }
    private static final class Info {
        String extension;
        int channels,rate;
        long samples;
    }
    private static Info info(java.io.InputStream input) throws IOException {
        byte[] header=new byte[20];
        int at=0,count;
        while(at<header.length && (count=input.read(header,at,header.length-at))>0)at+=count;
        if(at<header.length)return null;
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
    private static Info info(File source) throws IOException {
        try(FileInputStream input=new FileInputStream(source)) {
            return info(input);
        }
    }
    static boolean isOriginalAudio(java.io.InputStream input) throws IOException {
        return info(input)!=null;
    }
    static long duration(String path) throws IOException {
        Info details=info(new File(path));
        return details==null?-1:(details.samples*1000/details.rate);
    }
    static int sampleRate(String path) throws IOException {
        Info details=info(new File(path));
        return details==null?0:details.rate;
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
        if(!MediaCache.cacheName(original.getName()))
            throw new IOException("original CRI audio requires a materialized media path");
        File directory=new File(original.getParentFile().getParentFile(),"original-pcm");
        if(!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory())
            throw new IOException("cannot create original audio cache");
        String sourceName=original.getName();
        File destination=new File(directory,sourceName.substring(0,sourceName.lastIndexOf('.'))+".wav");
        if(!validPcm(destination,details)) {
            // vgmstream uses the actual codec suffix when recognizing the file.
            File input=Files.createTempFile(directory.toPath(),"source-",details.extension).toFile();
            File pending=Files.createTempFile(directory.toPath(),"pcm-",".writing").toFile();
            try {
                Files.delete(input.toPath());
                try {Files.createLink(input.toPath(),original.toPath());}
                catch(IOException unavailable) {Files.copy(original.toPath(),input.toPath());}
                loadDecoder();
                if(decodeNative(input.getAbsolutePath(),pending.getAbsolutePath())!=0 || !validPcm(pending,details))
                    throw new IOException("original CRI decoder failed: "+original.getName());
                Files.move(pending.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            } finally {Files.deleteIfExists(input.toPath());Files.deleteIfExists(pending.toPath());}
        }
        destination.setLastModified(System.currentTimeMillis());
        Set<String> keep=new HashSet<String>(protectedPaths);keep.add(destination.getAbsolutePath());
        trimDirectory(directory,keep);
        return destination.getAbsolutePath();
    }
    static void trim(File cacheRoot,Set<String> protectedPaths) {
        trimDirectory(new File(cacheRoot,"original-pcm"),protectedPaths);
    }
    private static void trimDirectory(File directory,Set<String> keep) {
        File[] files=directory.listFiles();if(files==null)return;
        // A killed game may leave a compressed alias behind. Live decoder
        // aliases remain protected, including while a MediaPlayer is paused.
        synchronized(streamAliases){
            for(File file:files)if(file.getName().matches("stream-.*\\.(adx|ahx)")&&
                !streamAliases.contains(file.getAbsolutePath()))file.delete();
        }
        Arrays.sort(files,Comparator.comparingLong(File::lastModified));
        long bytes=0;for(File f:files)if(f.isFile())bytes+=f.length();
        for(File f:files) {
            if(bytes<=BUDGET)break;
            // Never remove temporary publications or a current/next transport.
            if(!f.isFile() || !MediaCache.cacheName(f.getName()) ||
               keep.contains(f.getAbsolutePath()))continue;
            long size=f.length();if(f.delete())bytes-=size;
        }
    }
}
