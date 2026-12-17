package com.cncamera.hot;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.class_310;
import net.minecraft.class_3419;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.stb.STBVorbis;
import org.lwjgl.stb.STBVorbisInfo;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Zero-latency hot-reloadable camera sound player using LWJGL STBVorbis + Minecraft's active OpenAL context.
 * Running /cam reload refreshes .ogg files directly from disk with <1ms hardware OpenAL playback latency.
 */
public final class HotCameraSoundPlayer {
    private static final Logger LOGGER = LoggerFactory.getLogger("mc-cn-camera");
    private static final Path WORKSPACE_SOUNDS_DIR =
            Paths.get("E:\\cursorProject\\mc-cn-camera\\src\\shell\\resources\\assets\\cncamera\\sounds");
    private static final int SOURCE_POOL_SIZE = 12;

    private static final class PcmClip {
        final short[] samples;
        final int sampleRate;
        final int channels;
        int alBufferId = 0;

        PcmClip(short[] samples, int sampleRate, int channels) {
            this.samples = samples;
            this.sampleRate = sampleRate;
            this.channels = channels;
        }
    }

    private static final Map<String, List<PcmClip>> CLIPS = new ConcurrentHashMap<>();
    private static final List<Integer> PENDING_DELETE_BUFFERS = new ArrayList<>();
    private static final int[] SOURCE_POOL = new int[SOURCE_POOL_SIZE];
    private static boolean sourcesInitialized = false;
    private static int nextSourceIdx = 0;
    private static long lastAlContext = 0L;
    private static volatile boolean SHUTDOWN = false;

    private HotCameraSoundPlayer() {}

    public static synchronized void reloadFromDisk() {
        SHUTDOWN = false;
        queueExistingBuffersForDelete();
        CLIPS.clear();

        List<Path> dirs = new ArrayList<>();
        try {
            Path cfgDir = FabricLoader.getInstance().getConfigDir().resolve("cncamera").resolve("sounds");
            if (Files.isDirectory(cfgDir)) {
                dirs.add(cfgDir);
            }
        } catch (Throwable ignored) {}
        if (Files.isDirectory(WORKSPACE_SOUNDS_DIR)) {
            dirs.add(WORKSPACE_SOUNDS_DIR);
        }

        int totalLoaded = 0;
        for (Path dir : dirs) {
            try (var stream = Files.list(dir)) {
                List<Path> files = stream
                        .filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase().endsWith(".ogg"))
                        .sorted()
                        .toList();
                for (Path p : files) {
                    String fname = p.getFileName().toString();
                    String baseName = fname.substring(0, fname.length() - 4);
                    String key = stripVariantSuffix(baseName);
                    PcmClip clip = decodeOgg(p);
                    if (clip != null) {
                        CLIPS.computeIfAbsent(key, k -> new ArrayList<>()).add(clip);
                        totalLoaded++;
                    }
                }
            } catch (Throwable t) {
                LOGGER.warn("[mc-cn-camera] Failed scanning sound directory {}: {}", dir, t.toString());
            }
            if (!CLIPS.isEmpty()) {
                break;
            }
        }
        LOGGER.info("[mc-cn-camera] HotCameraSoundPlayer loaded {} .ogg clips across {} sound keys (OpenAL zero-latency)",
                totalLoaded, CLIPS.size());
    }

    private static void queueExistingBuffersForDelete() {
        for (List<PcmClip> list : CLIPS.values()) {
            for (PcmClip c : list) {
                if (c.alBufferId != 0) {
                    PENDING_DELETE_BUFFERS.add(c.alBufferId);
                    c.alBufferId = 0;
                }
            }
        }
    }

    private static String stripVariantSuffix(String name) {
        int idx = name.lastIndexOf('_');
        if (idx > 0 && idx < name.length() - 1) {
            boolean allDigits = true;
            for (int i = idx + 1; i < name.length(); i++) {
                if (!Character.isDigit(name.charAt(i))) {
                    allDigits = false;
                    break;
                }
            }
            if (allDigits) {
                return name.substring(0, idx);
            }
        }
        return name;
    }

    private static PcmClip decodeOgg(Path path) {
        ByteBuffer fileBuf = null;
        long decoder = 0L;
        try {
            byte[] rawBytes = Files.readAllBytes(path);
            if (rawBytes.length == 0) return null;
            fileBuf = MemoryUtil.memAlloc(rawBytes.length);
            fileBuf.put(rawBytes).flip();

            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer errorBuf = stack.mallocInt(1);
                decoder = STBVorbis.stb_vorbis_open_memory(fileBuf, errorBuf, null);
                if (decoder == 0L) {
                    LOGGER.warn("[mc-cn-camera] STBVorbis failed to open {} (err={})", path.getFileName(), errorBuf.get(0));
                    return null;
                }
                STBVorbisInfo info = STBVorbisInfo.malloc(stack);
                STBVorbis.stb_vorbis_get_info(decoder, info);
                int channels = Math.max(1, Math.min(2, info.channels()));
                int sampleRate = Math.max(8000, info.sample_rate());
                int totalFrames = STBVorbis.stb_vorbis_stream_length_in_samples(decoder);
                if (totalFrames <= 0) return null;

                short[] samples = new short[totalFrames * channels];
                int decodedFrames = STBVorbis.stb_vorbis_get_samples_short_interleaved(decoder, channels, samples);
                if (decodedFrames <= 0) return null;
                if (decodedFrames * channels < samples.length) {
                    samples = Arrays.copyOf(samples, decodedFrames * channels);
                }
                return new PcmClip(samples, sampleRate, channels);
            }
        } catch (Throwable t) {
            LOGGER.warn("[mc-cn-camera] Error loading .ogg {}: {}", path.getFileName(), t.toString());
            return null;
        } finally {
            if (decoder != 0L) {
                STBVorbis.stb_vorbis_close(decoder);
            }
            if (fileBuf != null) {
                MemoryUtil.memFree(fileBuf);
            }
        }
    }

    public static synchronized boolean play(String name, float volume, float pitch) {
        if (SHUTDOWN || name == null || name.isEmpty()) return false;
        List<PcmClip> variants = CLIPS.get(name);
        if (variants == null || variants.isEmpty()) {
            return false;
        }
        float mcGain = computeMinecraftGain();
        float finalGain = Math.max(0.0f, Math.min(2.0f, volume * mcGain));
        if (finalGain <= 0.002f) {
            return true;
        }

        try {
            long curCtx = ALC10.alcGetCurrentContext();
            if (curCtx == 0L) {
                return false;
            }
            if (curCtx != lastAlContext) {
                // Minecraft recreated its OpenAL context (e.g. F3+T or audio device switch)
                lastAlContext = curCtx;
                sourcesInitialized = false;
                Arrays.fill(SOURCE_POOL, 0);
                PENDING_DELETE_BUFFERS.clear();
                for (List<PcmClip> list : CLIPS.values()) {
                    for (PcmClip c : list) {
                        c.alBufferId = 0;
                    }
                }
            }

            if (!PENDING_DELETE_BUFFERS.isEmpty()) {
                for (int src : SOURCE_POOL) {
                    if (src != 0) {
                        AL10.alSourceStop(src);
                        AL10.alSourcei(src, AL10.AL_BUFFER, 0);
                    }
                }
                for (int bufId : PENDING_DELETE_BUFFERS) {
                    if (bufId != 0) {
                        AL10.alDeleteBuffers(bufId);
                    }
                }
                PENDING_DELETE_BUFFERS.clear();
            }

            if (!sourcesInitialized) {
                for (int i = 0; i < SOURCE_POOL_SIZE; i++) {
                    int src = AL10.alGenSources();
                    AL10.alSourcei(src, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
                    AL10.alSource3f(src, AL10.AL_POSITION, 0.0f, 0.0f, 0.0f);
                    AL10.alSourcef(src, AL10.AL_ROLLOFF_FACTOR, 0.0f);
                    SOURCE_POOL[i] = src;
                }
                sourcesInitialized = true;
            }

            PcmClip clip = variants.size() == 1
                    ? variants.get(0)
                    : variants.get(ThreadLocalRandom.current().nextInt(variants.size()));

            if (clip.alBufferId == 0) {
                int bufId = AL10.alGenBuffers();
                int format = (clip.channels == 2) ? AL10.AL_FORMAT_STEREO16 : AL10.AL_FORMAT_MONO16;
                AL10.alBufferData(bufId, format, clip.samples, clip.sampleRate);
                clip.alBufferId = bufId;
            }

            int src = SOURCE_POOL[nextSourceIdx];
            nextSourceIdx = (nextSourceIdx + 1) % SOURCE_POOL_SIZE;
            if (src == 0) return false;

            float clampedPitch = Math.max(0.4f, Math.min(2.5f, pitch));
            AL10.alSourceStop(src);
            AL10.alSourcei(src, AL10.AL_BUFFER, clip.alBufferId);
            AL10.alSourcef(src, AL10.AL_GAIN, finalGain);
            AL10.alSourcef(src, AL10.AL_PITCH, clampedPitch);
            AL10.alSourcePlay(src);
            return true;
        } catch (Throwable t) {
            LOGGER.warn("[mc-cn-camera] OpenAL play failed for {}: {}", name, t.toString());
            return false;
        }
    }

    private static float computeMinecraftGain() {
        try {
            class_310 mc = class_310.method_1551();
            if (mc != null && mc.field_1690 != null) {
                float master = mc.field_1690.method_1630(class_3419.field_15250);
                float players = mc.field_1690.method_1630(class_3419.field_15248);
                return master * players;
            }
        } catch (Throwable ignored) {}
        return 1.0f;
    }

    public static synchronized void shutdown() {
        SHUTDOWN = true;
        try {
            long curCtx = ALC10.alcGetCurrentContext();
            if (curCtx != 0L && curCtx == lastAlContext) {
                for (int i = 0; i < SOURCE_POOL_SIZE; i++) {
                    if (SOURCE_POOL[i] != 0) {
                        AL10.alSourceStop(SOURCE_POOL[i]);
                        AL10.alSourcei(SOURCE_POOL[i], AL10.AL_BUFFER, 0);
                        AL10.alDeleteSources(SOURCE_POOL[i]);
                        SOURCE_POOL[i] = 0;
                    }
                }
                for (List<PcmClip> list : CLIPS.values()) {
                    for (PcmClip c : list) {
                        if (c.alBufferId != 0) {
                            AL10.alDeleteBuffers(c.alBufferId);
                            c.alBufferId = 0;
                        }
                    }
                }
                for (int bufId : PENDING_DELETE_BUFFERS) {
                    if (bufId != 0) {
                        AL10.alDeleteBuffers(bufId);
                    }
                }
            }
        } catch (Throwable ignored) {}
        PENDING_DELETE_BUFFERS.clear();
        sourcesInitialized = false;
        Arrays.fill(SOURCE_POOL, 0);
        CLIPS.clear();
    }
}
