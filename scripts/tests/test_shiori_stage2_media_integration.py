"""Desktop stubs for Shiori's target-specific direct/CRI/reusable audio integration."""
from pathlib import Path
from datetime import datetime
from zoneinfo import ZoneInfo
import importlib.util
import json
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
WORKSPACE = ROOT.parent
SOURCE = WORKSPACE / ".workbuddy/majiro-psp-platform"
sys.path.insert(0, str(SOURCE / "scripts/convert"))
spec = importlib.util.spec_from_file_location(
    "stage27_stub_provider", SOURCE / "scripts/tests/test_stage27_media_optimization.py")
provider = importlib.util.module_from_spec(spec)
spec.loader.exec_module(provider)
STUBS = dict(provider.STUBS)
block = provider.block

STUBS["android/content/Context.java"] = """package android.content;
import java.io.File;
public class Context {
 private final File cacheDir;public Context(File cacheDir){this.cacheDir=cacheDir;}
 public File getCacheDir(){return cacheDir;}
}
"""
STUBS["android/net/Uri.java"] = """package android.net;
import java.io.File;
public final class Uri {
 private final String value;private Uri(String value){this.value=value;}
 public static Uri parse(String value){return new Uri(value);}
 public static Uri fromFile(File file){return new Uri("file://"+file.getAbsolutePath());}
 public String getPath(){return java.net.URI.create(value).getPath();}
 public String getScheme(){return java.net.URI.create(value).getScheme();}
 @Override public String toString(){return value;}
}
"""
STUBS["android/os/ParcelFileDescriptor.java"] = STUBS["android/os/ParcelFileDescriptor.java"].replace(
    " public int getFd(){", """ public static ParcelFileDescriptor fromFd(int fd)throws IOException{
  Long size=Os.sizes.get(fd);if(size==null)throw new IOException("unknown descriptor");
  return new ParcelFileDescriptor(fd,size);
 }
 public static int fdOf(java.io.FileDescriptor descriptor){return descriptors.get(descriptor).fd;}
 public boolean detached;
 public int detachFd(){if(detached||closed)throw new IllegalStateException();detached=true;return fd;}
 public int getFd(){""")
STUBS["android/system/Os.java"] = """package android.system;
import java.io.IOException;import java.io.RandomAccessFile;import java.util.HashMap;
public final class Os {
 public static final HashMap<Integer,Long> sizes=new HashMap<>();
 public static final HashMap<Integer,byte[]> sources=new HashMap<>();
 public static void symlink(String target,String path)throws IOException{
  int fd=Integer.parseInt(target.substring(target.lastIndexOf('/')+1));
  java.io.File file=new java.io.File(path);file.getParentFile().mkdirs();
  try(RandomAccessFile output=new RandomAccessFile(file,"rw")){output.setLength(sizes.get(fd));}
 }
 public static long lseek(java.io.FileDescriptor descriptor,int offset,int whence){return sizes.get(fd(descriptor));}
 public static int pread(java.io.FileDescriptor descriptor,byte[] output,int at,int count,long position)throws ErrnoException {
  byte[] source=sources.get(fd(descriptor));if(position>=source.length)return -1;
  int actual=(int)Math.min(count,source.length-position);System.arraycopy(source,(int)position,output,at,actual);return actual;
 }
 private static int fd(java.io.FileDescriptor descriptor){return android.os.ParcelFileDescriptor.fdOf(descriptor);}
}
"""
STUBS["android/system/OsConstants.java"] = """package android.system;
public final class OsConstants {public static final int SEEK_END=2,EINTR=4;}
"""
STUBS["android/system/ErrnoException.java"] = """package android.system;
public class ErrnoException extends Exception {public final int errno;public ErrnoException(int errno){this.errno=errno;}}
"""
STUBS["android/media/MediaMetadataRetriever.java"] = """package android.media;
import android.content.Context;import android.net.Uri;import java.io.FileDescriptor;
public class MediaMetadataRetriever {
 public static final int METADATA_KEY_DURATION=9;public static int instances,regionCalls,pathCalls,uriCalls;
 public MediaMetadataRetriever(){++instances;}
 public void setDataSource(String path){++pathCalls;}public void setDataSource(Context context,Uri uri){++uriCalls;}
 public void setDataSource(FileDescriptor descriptor,long offset,long length){++regionCalls;}
 public String extractMetadata(int key){return "1000";}public void release(){}
}
"""
STUBS["android/media/MediaExtractor.java"] = """package android.media;
import android.content.Context;import android.net.Uri;import java.io.FileDescriptor;import java.util.Map;
public class MediaExtractor {
 public static int instances,regionCalls,pathCalls,uriCalls;public MediaExtractor(){++instances;}
 public void setDataSource(String path){++pathCalls;}
 public void setDataSource(Context context,Uri uri,Map<String,String> headers){++uriCalls;}
 public void setDataSource(FileDescriptor descriptor,long offset,long length){++regionCalls;}
 public int getTrackCount(){return 1;}public MediaFormat getTrackFormat(int index){return new MediaFormat();}
 public void release(){}
}
"""
STUBS["android/media/MediaFormat.java"] = """package android.media;
public final class MediaFormat {
 public static final String KEY_MIME="mime",KEY_SAMPLE_RATE="sample-rate";
 public String getString(String key){return "audio/ogg";}public boolean containsKey(String key){return true;}
 public int getInteger(String key){return 48000;}
}
"""
STUBS["android/media/MediaPlayer.java"] = STUBS["android/media/MediaPlayer.java"].replace(
    " public int asyncCalls,starts,pauses,seekTo=-1,regionCalls,uriCalls,pathCalls;",
    " public int asyncCalls,starts,pauses,seekTo=-1,regionCalls,uriCalls,pathCalls,paramsCount;")
STUBS["android/media/MediaPlayer.java"] = STUBS["android/media/MediaPlayer.java"].replace(
    " public void setPlaybackParams(PlaybackParams params){}",
    " public void setPlaybackParams(PlaybackParams params){++paramsCount;}")

MOCK = """package org.majiro.player;
import android.content.Context;import android.media.MediaPlayer;import android.media.MediaMetadataRetriever;
import android.net.Uri;import android.os.ParcelFileDescriptor;import android.system.Os;import android.system.OsConstants;
import java.io.*;import java.util.*;import java.util.concurrent.*;
public final class GameBridge {
 static Context context;static String mediaError;static boolean assetMode,audioDirectSources=true,fileMode;
 static android.net.Uri resolvedUri;static int resolvedFd;
 static android.net.Uri resolve(String name){return resolvedUri;}
 static InputStream openInput(android.net.Uri uri){return new ByteArrayInputStream(Os.sources.get(resolvedFd));}
 static final ArrayList<ParcelFileDescriptor> opened=new ArrayList<>();
 static ParcelFileDescriptor openDescriptor(android.net.Uri uri)throws Exception{
  ParcelFileDescriptor fd=ParcelFileDescriptor.fromFd(resolvedFd);opened.add(fd);return fd;
 }
 static long resourceLength(Uri uri,ParcelFileDescriptor fd){return fd.getStatSize();}
 static final HashMap<String,java.io.File> mediaFiles=new HashMap<>();
 static void setMediaError(String value){mediaError=value;}
 static void wakeGame(){}
 static final HashMap<String,MediaPlayer> players=new HashMap<>(),nextPlayers=new HashMap<>();
 static final HashMap<String,Boolean> audioCompletion=new HashMap<>();
 static final HashMap<String,String> audioSourcePaths=new HashMap<>();
 static final HashMap<String,Integer> levels=new HashMap<>();
 static final HashMap<String,Object> audioFades=new HashMap<>();
 static final HashMap<String,AudioRequest> audioRequests=new HashMap<>();
 static final HashMap<String,java.util.Set<String>> audioCachePins=new HashMap<>();
 static final HashMap<String,String> reusableSystemSounds=new HashMap<>();
 static final HashMap<String,CompletedSystemSound> completedSystemSounds=new HashMap<>();
 static final ScheduledExecutorService audioFadeExecutor=Executors.newSingleThreadScheduledExecutor(runnable->{
  Thread thread=new Thread(runnable,"majiro-audio-fades");thread.setDaemon(true);return thread;
 });
 static final AudioLifecycle<MediaPlayer> audioLifecycle=new AudioLifecycle<>(players,new AudioLifecycle.Transport<MediaPlayer>(){
  public boolean playing(MediaPlayer player){return player.isPlaying();}
  public boolean pause(MediaPlayer player){if(!player.isPlaying())return false;player.pause();return true;}
  public void start(MediaPlayer player){player.start();}
 });
 // PRODUCTION
}
"""


def original_audio(folder):
    source = (ROOT / "engine-majiro/src/main/java/org/majiro/player/PspOriginalAudio.java").read_text(encoding="utf8")
    pieces = [block(source, signature) for signature in (
        "private static long be32(", "private static final class Info", "private static Info info(java.io.InputStream",
        "private static Info info(File", "static boolean isOriginalAudio(")]
    duration = block(source, "static long duration(").replace("static long duration(", "static long originalDuration(")
    rate = block(source, "static int sampleRate(").replace("static int sampleRate(", "static int originalSampleRate(")
    pieces += [duration, rate]
    text = """package org.majiro.player;
import java.io.*;import java.util.*;
final class PspOriginalAudio {
 static int durationCalls,sampleRateCalls,releaseCalls,trimCalls;
 static String lastDataSourcePath;static android.media.MediaPlayer lastDataSourcePlayer;
 static Set<String> lastTrimKeep=Collections.emptySet();
 // ALGORITHMS
 static long duration(String path)throws IOException{++durationCalls;return originalDuration(path);}
 static boolean failPcm;
 static String playbackFile(String path,Set<String> keep)throws IOException{
  if(!keep.contains(path))throw new AssertionError("original voice lease missing");
  if(failPcm)throw new IOException("simulated PCM decoder error");
  return path+".pcm.wav";
 }
 static int sampleRate(String path)throws IOException{++sampleRateCalls;return originalSampleRate(path);}
 static void setDataSource(android.media.MediaPlayer player,String path){
  lastDataSourcePlayer=player;lastDataSourcePath=path;
 }
 static void release(android.media.MediaPlayer player){++releaseCalls;player.release();}
 static void trim(File root,Set<String> keep){++trimCalls;lastTrimKeep=new HashSet<>(keep);}
}
"""
    path = folder / "org/majiro/player/PspOriginalAudio.java"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text.replace("// ALGORITHMS", "\n".join(pieces)), encoding="utf8")


def main():
    stamp = datetime.now(ZoneInfo("Asia/Shanghai"))
    folder = WORKSPACE / "archive" / stamp.strftime("%Y-%m") / (
        stamp.strftime("%Y%m%d_%H%M%S_") + "shiori_stage2_media_integration")
    generated = folder / "generated"
    classes = folder / "classes"
    classes.mkdir(parents=True)
    for name, text in STUBS.items():
        if name.startswith("android/opengl/"):
            continue
        path = generated / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf8")
    original_audio(generated)
    bridge_path = ROOT / "engine-majiro/src/main/java/org/majiro/player/GameBridge.java"
    bridge = bridge_path.read_text(encoding="utf8")
    batch = "private static final class ArchiveBatch"
    standalone = (SOURCE / "player/android/src/org/majiro/player/GameBridge.java").read_text(encoding="utf8")
    if block(bridge, batch) != block(standalone, batch):
        raise RuntimeError("Archive descriptor ownership differs from standalone Majiro")
    signatures = (
        batch,
        "private static boolean directAudioSource(", "public static String cacheMediaFile(",
        "private static InputStream mediaRegion(",
        "public static String cacheMediaRegion(",
        "public static boolean isMediaCacheValid(", "public static long duration(",
        "private static final class AudioRequest", "public static synchronized boolean audioFrequency(",
        "private static void applyPlaybackParams(", "private static final class CompletedSystemSound",
        "private static java.util.Set<String> pinnedAudioFiles(", "private static boolean retireAudio(",
        "private static void releaseNextAudio(", "private static boolean retireAudioRequest(",
        "private static void failAudio(", "private static void finishAudioPreparation(",
        "private static void audioPrepared(", "private static void setAudioSource(",
        "private static boolean reusableSystemSound(", "public static synchronized boolean audio(",
        "private static void applyVolume(", "private static void startAudioFade(",
        "private static void observeAudio(", "private static void promoteAudio(",
        "private static MediaPlayer currentAudio(",
    )
    production = "\n".join(block(bridge, signature) for signature in signatures)
    production = production.replace(batch, "static final class ArchiveBatch")
    production = production.replace("private static boolean directAudioSource(", "static boolean directAudioSource(")
    production = production.replace("private static void setAudioSource(", "static void setAudioSource(")
    production = production.replace("private static java.util.Set<String> pinnedAudioFiles(",
                                    "static java.util.Set<String> pinnedAudioFiles(")
    production = production.replace("private static final class AudioRequest", "static final class AudioRequest")
    production = production.replace("private static final class CompletedSystemSound",
                                    "static final class CompletedSystemSound")
    (generated / "org/majiro/player/DiagnosticLog.java").write_text(
        "package org.majiro.player; final class DiagnosticLog {"
        " static void write(String kind,String message){} }", encoding="utf8")
    mock = generated / "org/majiro/player/GameBridge.java"
    mock.parent.mkdir(parents=True, exist_ok=True)
    mock.write_text(MOCK.replace("// PRODUCTION", production), encoding="utf8")

    source = ROOT / "engine-majiro/src/main/java/org/majiro/player"
    production_sources = [source / name for name in (
        "AudioLifecycle.java", "MediaCache.java", "MediaSliceInputStream.java", "MediaSourceRegistry.java")]
    tools = json.loads((SOURCE / "reports/android_toolchain.json").read_text(encoding="utf8"))
    java = Path(tools["java"]) / "bin"
    sources = [*generated.rglob("*.java"), *production_sources,
               ROOT / "scripts/tests/ShioriStage2MediaIntegrationChecks.java"]
    commands = (
        ("compile", [str(java / "javac.exe"), "-encoding", "UTF-8", "-source", "8", "-target", "8",
                     "-d", str(classes), *map(str, sources)]),
        ("run", [str(java / "java.exe"), "-cp", str(classes),
                 "org.majiro.player.ShioriStage2MediaIntegrationChecks", str(folder / "files")]),
    )
    result = None
    for name, command in commands:
        result = subprocess.run(command, cwd=folder, capture_output=True, timeout=60)
        (folder / (name + ".txt")).write_bytes(result.stdout + result.stderr)
        if result.returncode:
            raise RuntimeError(name + " failed: " + str(folder / (name + ".txt")))
    measured = json.loads(result.stdout.decode("utf8"))

    build_text = (ROOT / "scripts/build/build_shiori_performance.py").read_text(encoding="utf8")
    pairs_text = build_text.split('for name in ("RenderMemoryPolicy.java"', 1)[1].split(')]', 1)[0]
    for token in ("MediaSourceRegistry", "prepareAsync()", "AudioRequest", "audioFadeExecutor",
                  "PspOriginalAudio.setDataSource", "PspOriginalAudio.duration", "PspOriginalAudio.sampleRate",
                  "PspOriginalAudio.release", "PspOriginalAudio.trim", "audioCachePins",
                  "assetMode", "lockedTextMode", "override_isolated"):
        assert f'"{token}"' in build_text, token
    for name in ("GlyphCache.java", "MediaCache.java", "MediaSourceRegistry.java", "MovieShaderCache.java",
                 "MovieFramePixels.java", "MediaSliceInputStream.java"):
        assert f'"{name}"' in pairs_text
    for name in ("GlyphCache.java", "MediaCache.java", "MediaSourceRegistry.java", "MovieShaderCache.java",
                 "MovieTextures.java", "MovieFrame.java", "MovieFramePool.java", "MovieFramePixels.java",
                 "MovieReceipts.java", "MediaSessionOwner.java", "MediaSliceInputStream.java", "VideoSharedTexture.java"):
        assert (source / name).read_bytes() == (
            SOURCE / "player/android/src/org/majiro/player" / name).read_bytes(), name
    assert "MovieTextures.stopAndWait()" in bridge
    assert "private static volatile String launchTextMode" in bridge
    standalone_bridge = (SOURCE / "player/android/src/org/majiro/player/GameBridge.java").read_text(encoding="utf8")
    assert "private static volatile String launchTextMode" in standalone_bridge
    for token in ("lockedTextMode", "override_isolated", "audioCachePins", "reusableSystemSounds",
                  "completedSystemSounds", "PspOriginalAudio.setDataSource", "PspOriginalAudio.duration",
                  "PspOriginalAudio.sampleRate", "PspOriginalAudio.release", "PspOriginalAudio.trim",
                  "retireAudio(String id, MediaPlayer player)", "prepareAsync()", "audioFadeExecutor"):
        assert token in bridge, token
    assert "return launchTextMode!=null?launchTextMode:TranslationSettings.load(context).mode" in bridge

    report = {
        "status": "passed", "timestamp": stamp.isoformat(timespec="seconds"),
        "checks": measured["checks"], "device_accessed": False,
        "archive_batch": "shared standalone implementation, 64 pending descriptors, reopen validation, failure cleanup and transfer",
        "scope": "merged production GameBridge/MediaSourceRegistry/MediaCache/AudioLifecycle with desktop Android stubs; real CRI header duration/sampleRate algorithms; CRI native decode and device playback not executed",
        "direct_ogg": "descriptor offset/length plus prepareAsync",
        "short_voice": "999 ms PCM pin and release, 1000 ms streaming and decoder failure fallback",
        "cri_and_asset": "materialized files including CRI headers wrapped as WAV or OGG; CRI duration=2000ms/sampleRate=48000 fast paths",
        "system_sound": "completed WAV reused without another prepareAsync; final stop releases pins/player",
        "movie_stop": "Shiori stopAndWait preserved",
        "media_cache": "shared bounded cache with playback leases and length-only reuse",
        "launch_text_mode": "volatile in both hosts; non-null translationMode reads only the field",
        "evidence": str(folder.relative_to(WORKSPACE)),
        "real_android_decoder_or_device_timing_verified": False,
    }
    text = json.dumps(report, ensure_ascii=False, indent=2) + "\n"
    (folder / "result.json").write_text(text, encoding="utf8")
    (WORKSPACE / "reports/shiori_stage2_media_integration_tests.json").write_text(text, encoding="utf8")
    for compiled in classes.rglob("*.class"):
        compiled.unlink()
    print(json.dumps(report, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
