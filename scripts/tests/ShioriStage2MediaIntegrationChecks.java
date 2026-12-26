package org.majiro.player;

import android.content.Context;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

public final class ShioriStage2MediaIntegrationChecks {
    static int checks;
    static int nextFd = 1000;
    static void check(boolean value, String why) {
        ++checks;
        if (!value) throw new AssertionError(why);
    }
    static byte[] member(int bytes, boolean cri) {
        byte[] data = new byte[bytes];
        for (int i = 0; i < data.length; ++i) data[i] = (byte)(i * 31 + 7);
        if (cri) {
            Arrays.fill(data, (byte)0);
            data[0] = (byte)0x80; data[1] = 0; data[4] = 2;
            data[5] = 18; data[6] = 4; data[7] = 1;
            int rate = 48000, samples = 96000;
            for (int i = 0; i < 4; ++i) {
                data[8 + i] = (byte)(rate >>> (24 - 8 * i));
                data[12 + i] = (byte)(samples >>> (24 - 8 * i));
            }
        }
        return data;
    }
    static int source(byte[] member, int offset) throws Exception {
        int fd = nextFd++;
        byte[] archive = new byte[offset + member.length + 32];
        System.arraycopy(member, 0, archive, offset, member.length);
        Os.sources.put(fd, archive);
        Os.sizes.put(fd, (long)archive.length);
        return fd;
    }
    static String region(String name, byte[] member, int offset) throws Exception {
        int fd = source(member, offset);
        return GameBridge.cacheMediaRegion(name, fd, offset, member.length);
    }
    static void stop(String channel) throws Exception {
        GameBridge.audio("stop", channel, "", "", false, 0, 0, 0, 0, false);
    }

    static void directOgg(File root) throws Exception {
        GameBridge.assetMode = false;
        GameBridge.audioDirectSources = true;
        check(GameBridge.directAudioSource("voice.ogg"), "ordinary OGG rejected direct source");
        check(!GameBridge.directAudioSource("voice.adx") && !GameBridge.directAudioSource("voice.ahx"),
            "CRI did not select materialize");
        GameBridge.assetMode = true;
        check(!GameBridge.directAudioSource("voice.ogg"), "asset:///game selected direct source");
        GameBridge.assetMode = false;
        GameBridge.fileMode = false;
        GameBridge.resolvedUri = Uri.parse("content://docs/loose.ogg");
        GameBridge.resolvedFd = source(member(96, false), 0);
        String loose = GameBridge.cacheMediaFile("loose.ogg");
        check(MediaSourceRegistry.directPath(loose), "loose SAF OGG did not register direct URI");
        MediaSourceRegistry.Lease looseLease = MediaSourceRegistry.acquire(loose);
        MediaPlayer loosePlayer = new MediaPlayer();
        looseLease.set(loosePlayer, GameBridge.context);
        check(loosePlayer.uriCalls == 1 && loosePlayer.regionCalls == 0,
            "loose SAF OGG did not use URI data source");
        int metadataUri = android.media.MediaMetadataRetriever.uriCalls;
        check(GameBridge.duration(loose) == 1000
            && android.media.MediaMetadataRetriever.uriCalls == metadataUri + 1,
            "loose SAF duration did not use URI");
        looseLease.close(); loosePlayer.release();

        String path = region("voice.ogg", member(1024, false), 512);
        check(MediaSourceRegistry.directPath(path) && MediaSourceRegistry.managedPath(path),
            "archive OGG did not register a direct region");
        long before = PspOriginalAudio.durationCalls;
        check(GameBridge.duration(path) == 1000 && PspOriginalAudio.durationCalls == before,
            "direct duration entered CRI reader");
        GameBridge.audio("play", "music", path, "", false, 800, 0, 0, 0, false);
        MediaPlayer player = GameBridge.players.get("music");
        check(player.regionCalls == 1 && player.asyncCalls == 1 && player.starts == 0,
            "direct OGG did not use region/prepareAsync");
        check(PspOriginalAudio.lastDataSourcePath == null, "direct OGG entered PspOriginalAudio");
        check(GameBridge.audio("playing", "music", "", "", false, 0, 0, 0, 0, false),
            "pending direct OGG is inactive");
        int extractors = android.media.MediaExtractor.instances;
        check(GameBridge.audioFrequency("music", 24000) && android.media.MediaExtractor.instances == extractors + 1,
            "direct frequency did not use extractor region");
        check(player.paramsCount == 0, "frequency was applied before prepared");
        player.firePrepared();
        check(player.starts == 1 && player.paramsCount == 1, "prepared start/frequency state missing");
        check(GameBridge.audioCachePins.get("music").contains(path), "active direct pin missing");
        stop("music");
        check(!GameBridge.audioCachePins.containsKey("music") && player.released,
            "stop leaked direct pin/player");

        MediaSourceRegistry.clear();
        MediaSourceRegistry.Lease stale = MediaSourceRegistry.acquire(path);
        String originalPath = PspOriginalAudio.lastDataSourcePath;
        boolean rejected = false;
        try { GameBridge.setAudioSource(new MediaPlayer(), stale); }
        catch (java.io.IOException expected) { rejected = true; }
        check(rejected && PspOriginalAudio.lastDataSourcePath == originalPath,
            "expired direct link reached PspOriginalAudio");
        stale.close();
    }

    static void criAndAsset() throws Exception {
        int metadataBefore = android.media.MediaMetadataRetriever.instances;
        String cri = region("voice.adx", member(128, true), 64);
        check(!MediaSourceRegistry.directPath(cri)
            && new File(cri).getName().matches("m-[0-9a-f]{32}\\.adx"),
            "CRI was not materialized to the decoder cache");
        check(GameBridge.duration(cri) == 2000, "CRI duration fast path changed");
        check(android.media.MediaMetadataRetriever.instances == metadataBefore,
            "CRI duration used platform metadata");
        GameBridge.audio("play", "voice", cri, "", false, 1000, 0, 0, 0, false);
        MediaPlayer player = GameBridge.players.get("voice");
        check(cri.equals(PspOriginalAudio.lastDataSourcePath) && player.regionCalls == 0,
            "CRI bypassed PspOriginalAudio or read archive FD");
        int extractors = android.media.MediaExtractor.instances;
        check(GameBridge.audioFrequency("voice", 24000) && android.media.MediaExtractor.instances == extractors,
            "CRI sampleRate fast path was bypassed");
        check(player.paramsCount == 0 && player.asyncCalls == 1, "CRI prepared state not deferred");
        player.firePrepared();
        check(player.paramsCount == 1 && player.starts == 1, "CRI prepared frequency/start lost");
        check(PspOriginalAudio.lastTrimKeep.contains(cri), "CRI cache pin not passed to trim");
        stop("voice");

        GameBridge.assetMode = true;
        String asset = region("asset.ogg", member(96, false), 32);
        check(!MediaSourceRegistry.directPath(asset)
            && new File(asset).getName().matches("m-[0-9a-f]{32}\\.ogg"),
            "asset:///game did not materialize");
        check(GameBridge.duration(asset) == 1000, "materialized asset duration failed");
        GameBridge.assetMode = false;
    }

    static void shortVoice() throws Exception {
        for (int samples : new int[]{47999, 48000, 24000}) {
            byte[] data = member(144, true);
            for (int i = 0; i < 4; ++i) data[12 + i] = (byte)(samples >>> (24 - 8 * i));
            String path = region("short" + samples + ".adx", data, 64);
            PspOriginalAudio.failPcm = samples == 24000;
            PspOriginalAudio.lastDataSourcePath = null;
            GameBridge.audio("play", "voice", path, "", false, 1000, 0, 0, 0, false);
            MediaPlayer player = GameBridge.players.get("voice");
            check(player.asyncCalls == 1 && GameBridge.pinnedAudioFiles().contains(path),
                "voice did not keep original input through preparation");
            if (samples == 47999) {
                check(player.pathCalls == 1 && GameBridge.pinnedAudioFiles().contains(path + ".pcm.wav"),
                    "short voice did not retain the decoded PCM file");
            } else {
                check(path.equals(PspOriginalAudio.lastDataSourcePath) && player.pathCalls == 0,
                    "one-second voice or failed PCM decode did not stream");
            }
            stop("voice");
            check(player.released && GameBridge.pinnedAudioFiles().isEmpty(), "short voice pin leaked");
        }
        PspOriginalAudio.failPcm = false;
    }

    static void criWithLegacyExtension() throws Exception {
        byte[] adx = member(160, true);
        adx[4] = 3;
        adx[7] = 2;
        byte[] ahx = member(160, true);
        ahx[4] = 0x10;
        ahx[5] = ahx[6] = 0;
        ahx[18] = 6;
        int metadataBefore = android.media.MediaMetadataRetriever.instances;
        String music = region("title.wav", adx, 139);
        check(!MediaSourceRegistry.directPath(music), "ADX in a WAV member used direct Android audio");
        check(Arrays.equals(adx, Files.readAllBytes(new File(music).toPath())),
            "materialized ADX lost bytes or read outside the member");
        check(GameBridge.duration(music) == 2000, "wrapped ADX duration failed");
        GameBridge.audio("play", "music", music, "", true, 1000, 0, 0, 0, false);
        check(music.equals(PspOriginalAudio.lastDataSourcePath) && GameBridge.players.get("music").asyncCalls == 1,
            "wrapped ADX missed the CRI playback path");
        stop("music");

        GameBridge.resolvedUri = Uri.parse("content://docs/voice.ogg");
        GameBridge.resolvedFd = source(ahx, 0);
        Os.sources.put(GameBridge.resolvedFd, ahx);
        Os.sizes.put(GameBridge.resolvedFd, (long)ahx.length);
        String voice = GameBridge.cacheMediaFile("legacy-voice.ogg");
        check(!MediaSourceRegistry.directPath(voice), "loose AHX in an OGG file used Android audio");
        check(Arrays.equals(ahx, Files.readAllBytes(new File(voice).toPath())), "materialized AHX bytes differ");
        check(GameBridge.duration(voice) == 2000, "wrapped AHX duration failed");
        check(android.media.MediaMetadataRetriever.instances == metadataBefore,
            "wrapped CRI audio reached Android metadata retrieval");
    }

    static void reusableSound() throws Exception {
        String wav = region("click.wav", member(256, false), 128);
        GameBridge.audio("play", "sound_ch_0", wav, "", false, 1000, 0, 0, 0, false);
        MediaPlayer first = GameBridge.players.get("sound_ch_0");
        first.firePrepared();
        check(first.asyncCalls == 1 && first.starts == 1, "initial reusable sound did not start");
        first.playing = false;
        first.fireCompletion();
        stop("sound_ch_0");
        check(!first.released && GameBridge.completedSystemSounds.get("sound_ch_0").player == first,
            "completed system sound was not retained");
        check(GameBridge.pinnedAudioFiles().contains(wav), "completed system sound pin missing");

        GameBridge.audio("play", "sound_ch_0", wav, "", false, 900, 0, 0, 0, false);
        MediaPlayer reused = GameBridge.players.get("sound_ch_0");
        check(reused == first && reused.asyncCalls == 1 && reused.starts == 2,
            "completed system sound was re-prepared instead of reused");
        check(GameBridge.audioRequests.get("sound_ch_0").mainPrepared,
            "reused player missing prepared AudioRequest state");
        stop("sound_ch_0");
        check(first.released && GameBridge.completedSystemSounds.isEmpty()
            && GameBridge.reusableSystemSounds.isEmpty() && GameBridge.pinnedAudioFiles().isEmpty(),
            "final system sound stop leaked player or pins");
    }

    static void loopPromotion() throws Exception {
        String intro = region("intro.ogg", member(128, false), 256);
        String loop = region("loop.ogg", member(128, false), 384);
        GameBridge.audio("play", "music", intro, loop, true, 1000, 0, 0, 0, false);
        MediaPlayer first = GameBridge.players.get("music"), next = GameBridge.nextPlayers.get("music");
        first.firePrepared(); next.firePrepared();
        check(first.nextMedia == next && first.starts == 1, "intro/loop async link missing");
        first.playing = false; next.playing = true; first.fireCompletion();
        check(GameBridge.players.get("music") == next && first.released,
            "intro/loop promotion lost player ownership");
        check(GameBridge.audioCachePins.get("music").size() == 1
            && GameBridge.audioCachePins.get("music").contains(loop),
            "promotion did not retire intro pin");
        check(GameBridge.audioRequests.get("music").source.path().equals(loop)
            && GameBridge.audioRequests.get("music").nextSource == null,
            "promotion did not transfer loop lease");
        stop("music");
        check(next.released && GameBridge.audioRequests.isEmpty() && GameBridge.pinnedAudioFiles().isEmpty(),
            "loop stop leaked lease/request/pins");
    }

    static void archiveBatch() throws Exception {
        GameBridge.resolvedFd = source(member(96, false), 0);
        GameBridge.resolvedUri = Uri.parse("content://test/a.arc");
        GameBridge.opened.clear();
        try (GameBridge.ArchiveBatch batch = new GameBridge.ArchiveBatch()) {
            check(batch.size("a") == 128 && batch.size("a") == 128, "archive length reused");
            batch.size("inactive");
            check(batch.register("a") == GameBridge.opened.get(0) && GameBridge.opened.size() == 2,
                  "migration, comparison and registration share the descriptor");
            batch.transfer();
        }
        check(GameBridge.opened.get(0).detached && !GameBridge.opened.get(0).closed, "active archive transferred");
        check(GameBridge.opened.get(1).closed && !GameBridge.opened.get(1).detached, "inactive archive closed");
        GameBridge.opened.clear();
        try (GameBridge.ArchiveBatch batch = new GameBridge.ArchiveBatch()) {
            for (int i = 0; i <= 64; i++) batch.size("x" + i);
            check(GameBridge.opened.get(64).closed && !GameBridge.opened.get(63).closed, "bounded pre-open");
            batch.register("x0");
            Os.sizes.put(GameBridge.resolvedFd, 129L);
            try {
                batch.register("x64");
                throw new AssertionError("changed archive length was accepted");
            } catch (java.io.IOException expected) {
                check(expected.getMessage().contains("length changed"), "reopened archive revalidated");
            }
        }
        check(GameBridge.opened.size() == 66 && GameBridge.opened.stream().allMatch(fd -> fd.closed && !fd.detached),
              "late failure releases all pending and registered archives");
        GameBridge.resolvedUri = null;
        GameBridge.opened.clear();
    }

    public static void main(String[] args) throws Exception {
        File root = new File(args[0]); root.mkdirs();
        GameBridge.context = new Context(root);
        archiveBatch();
        directOgg(root);
        criAndAsset();
        shortVoice();
        criWithLegacyExtension();
        reusableSound();
        loopPromotion();
        MediaSourceRegistry.clear();
        System.out.println("{\"status\":\"passed\",\"checks\":" + checks
            + ",\"cri_duration_ms\":2000,\"cri_sample_rate\":48000"
            + ",\"direct_prepare_async\":true,\"system_sound_reused_without_reprepare\":true}");
    }
}
