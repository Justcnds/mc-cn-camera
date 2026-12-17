package com.cncamera.hot;

import com.cncamera.shell.CamBridge;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.class_1011;
import net.minecraft.class_1043;
import net.minecraft.class_2540;
import net.minecraft.class_2960;
import net.minecraft.class_310;
import net.minecraft.class_3222;
import net.minecraft.class_5218;
import net.minecraft.server.MinecraftServer;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Dual-side photo storage, chunked multiplayer sync (24KB chunks), and RenderThread-safe client texture cache.
 */
public final class PhotoStorageManager {
    public static final int CHUNK_SIZE = 24 * 1024;
    private static final class_2960 PLACEHOLDER = new class_2960(CamBridge.MOD_ID, "textures/entity/placeholder_photo.png");

    private final ExecutorService ioPool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "CnCamera-IO");
        t.setDaemon(true);
        return t;
    });

    // Server chunk reassembly: key = playerUuid + ":" + photoId
    private final Map<String, ChunkBuffer> serverIncoming = new ConcurrentHashMap<>();
    // Client chunk reassembly: key = photoId
    private final Map<String, ChunkBuffer> clientIncoming = new ConcurrentHashMap<>();

    // Client texture cache: photoId -> TextureEntry (bounded LRU to prevent unbounded VRAM growth!)
    private static final int MAX_CLIENT_TEXTURES = 64;
    private final Map<String, ClientPhotoTex> clientTextures = new ConcurrentHashMap<>();
    private final Set<String> clientRequested = ConcurrentHashMap.newKeySet();

    public static final class ClientPhotoTex {
        public final class_2960 id;
        public final int width;
        public final int height;
        public final class_1043 texture;
        public volatile long lastUsedMs = System.currentTimeMillis();

        public ClientPhotoTex(class_2960 id, int width, int height, class_1043 texture) {
            this.id = id;
            this.width = width;
            this.height = height;
            this.texture = texture;
        }
    }

    private static final class ChunkBuffer {
        final int totalChunks;
        final byte[][] parts;
        int receivedCount = 0;
        String metaJson = "";

        ChunkBuffer(int totalChunks) {
            this.totalChunks = Math.max(1, totalChunks);
            this.parts = new byte[this.totalChunks][];
        }

        synchronized boolean add(int idx, byte[] data, String meta) {
            if (idx < 0 || idx >= totalChunks) return false;
            if (parts[idx] == null) receivedCount++;
            parts[idx] = data;
            if (meta != null && !meta.isBlank()) this.metaJson = meta;
            return receivedCount >= totalChunks;
        }

        synchronized byte[] assemble() {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (byte[] p : parts) {
                if (p != null) out.write(p, 0, p.length);
            }
            return out.toByteArray();
        }
    }

    public void shutdown() {
        ioPool.shutdownNow();
        clearClientTextures();
    }

    public void clearClientTextures() {
        class_310 mc = class_310.method_1551();
        if (mc == null) {
            clientTextures.clear();
            clientRequested.clear();
            return;
        }
        Runnable task = () -> {
            for (ClientPhotoTex entry : clientTextures.values()) {
                try {
                    if (entry.texture != null) entry.texture.close();
                } catch (Throwable ignored) {}
            }
            clientTextures.clear();
            clientRequested.clear();
        };
        if (RenderSystem.isOnRenderThread()) {
            task.run();
        } else {
            mc.execute(task);
        }
    }

    public ExecutorService getIoPool() {
        return ioPool;
    }

    public void submitIo(Runnable task) {
        if (task == null || ioPool.isShutdown() || ioPool.isTerminated()) return;
        try {
            ioPool.submit(task);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {}
    }

    // ---- Server storage ----

    public Path getServerPhotoDir(MinecraftServer server) {
        if (server == null) {
            return FabricLoader.getInstance().getGameDir().resolve("cn_camera_photos");
        }
        return server.method_27050(class_5218.field_24188).resolve("cn_camera_photos");
    }

    public Path getClientCacheDir() {
        return FabricLoader.getInstance().getConfigDir().resolve("cncamera").resolve("cache");
    }

    public Path getLocalHdScreenshotDir() {
        return FabricLoader.getInstance().getGameDir().resolve("screenshots").resolve("cn_camera");
    }

    public static String sanitizeId(String id) {
        if (id == null) return "";
        return id.replaceAll("[^a-zA-Z0-9_\\-]", "");
    }

    public interface OnServerPhotoReady {
        void onReady(class_3222 player, String photoId, byte[] jpegBytes, PhotoMetadata meta);
    }

    public void handleServerChunk(MinecraftServer server, class_3222 player, String rawId, int idx, int total, byte[] data, String metaJson, OnServerPhotoReady callback) {
        String photoId = sanitizeId(rawId);
        if (photoId.isEmpty() || total <= 0 || total > 96 || data == null || data.length > 65536) return;
        String key = player.method_5667() + ":" + photoId;
        ChunkBuffer buf = serverIncoming.computeIfAbsent(key, k -> new ChunkBuffer(total));
        if (buf.add(idx, data, metaJson)) {
            serverIncoming.remove(key);
            byte[] full = buf.assemble();
            PhotoMetadata meta = PhotoMetadata.fromJson(buf.metaJson);
            meta.photoId = photoId;
            // Save to world/cn_camera_photos/<photoId>.jpg
            Path dir = getServerPhotoDir(server);
            submitIo(() -> {
                try {
                    Files.createDirectories(dir);
                    Files.write(dir.resolve(photoId + ".jpg"), full);
                } catch (Throwable t) {
                    System.err.println("[CnCamera] Failed writing server photo " + photoId + ": " + t.getMessage());
                }
            });
            if (callback != null) {
                callback.onReady(player, photoId, full, meta);
            }
        }
    }

    public void sendPhotoToClient(MinecraftServer server, class_3222 target, String rawId) {
        String photoId = sanitizeId(rawId);
        if (photoId.isEmpty() || target == null) return;
        Path file = getServerPhotoDir(server).resolve(photoId + ".jpg");
        submitIo(() -> {
            try {
                if (!Files.isRegularFile(file)) return;
                byte[] bytes = Files.readAllBytes(file);
                int total = Math.max(1, (bytes.length + CHUNK_SIZE - 1) / CHUNK_SIZE);
                server.execute(() -> {
                    for (int i = 0; i < total; i++) {
                        int start = i * CHUNK_SIZE;
                        int len = Math.min(CHUNK_SIZE, bytes.length - start);
                        byte[] slice = new byte[len];
                        System.arraycopy(bytes, start, slice, 0, len);
                        class_2540 buf = PacketByteBufs.create();
                        buf.method_10814(photoId);
                        buf.method_10804(i);
                        buf.method_10804(total);
                        buf.method_10813(slice);
                        ServerPlayNetworking.send(target, CamBridge.S2C_PHOTO_CHUNK, buf);
                    }
                });
            } catch (Throwable t) {
                System.err.println("[CnCamera] Failed reading server photo " + photoId + ": " + t.getMessage());
            }
        });
    }

    // ---- Client upload / receive / texture resolution ----

    public void uploadPhotoToServer(String rawId, byte[] jpegBytes, PhotoMetadata meta) {
        String photoId = sanitizeId(rawId);
        if (photoId.isEmpty() || jpegBytes == null || jpegBytes.length == 0) return;
        // Register locally immediately for zero-latency preview
        registerClientPhotoBytes(photoId, jpegBytes);
        String metaJson = meta != null ? meta.toJson() : "{}";

        int total = Math.max(1, (jpegBytes.length + CHUNK_SIZE - 1) / CHUNK_SIZE);
        class_310 mc = class_310.method_1551();
        if (mc == null) return;
        mc.execute(() -> {
            if (mc.method_1562() == null) return;
            for (int i = 0; i < total; i++) {
                int start = i * CHUNK_SIZE;
                int len = Math.min(CHUNK_SIZE, jpegBytes.length - start);
                byte[] slice = new byte[len];
                System.arraycopy(jpegBytes, start, slice, 0, len);
                class_2540 buf = PacketByteBufs.create();
                buf.method_10814(photoId);
                buf.method_10804(i);
                buf.method_10804(total);
                buf.method_10813(slice);
                buf.method_10814(i == 0 ? metaJson : "");
                ClientPlayNetworking.send(CamBridge.C2S_PHOTO_CHUNK, buf);
            }
        });
    }

    public void handleClientChunk(String rawId, int idx, int total, byte[] data) {
        String photoId = sanitizeId(rawId);
        if (photoId.isEmpty() || total <= 0 || total > 96 || data == null) return;
        ChunkBuffer buf = clientIncoming.computeIfAbsent(photoId, k -> new ChunkBuffer(total));
        if (buf.add(idx, data, "")) {
            clientIncoming.remove(photoId);
            byte[] full = buf.assemble();
            registerClientPhotoBytes(photoId, full);
        }
    }

    public void registerClientPhotoBytes(String rawId, byte[] imageBytes) {
        String photoId = sanitizeId(rawId);
        if (photoId.isEmpty() || imageBytes == null || imageBytes.length == 0) return;
        submitIo(() -> {
            try {
                // Persist in client local cache
                Path cacheDir = getClientCacheDir();
                Files.createDirectories(cacheDir);
                Files.write(cacheDir.resolve(photoId + ".jpg"), imageBytes);

                BufferedImage bi = ImageIO.read(new ByteArrayInputStream(imageBytes));
                if (bi == null) return;
                int w = bi.getWidth();
                int h = bi.getHeight();
                int[] argb = bi.getRGB(0, 0, w, h, null, 0, w);

                // Upload NativeImageBackedTexture strictly on RenderThread!
                class_310 mc = class_310.method_1551();
                if (mc == null) return;
                Runnable upload = () -> {
                    if (!RenderSystem.isOnRenderThread()) {
                        mc.execute(() -> uploadTextureOnRenderThread(photoId, w, h, argb));
                        return;
                    }
                    uploadTextureOnRenderThread(photoId, w, h, argb);
                };
                if (RenderSystem.isOnRenderThread()) upload.run();
                else mc.execute(upload);
            } catch (Throwable t) {
                System.err.println("[CnCamera] Failed decoding client photo " + photoId + ": " + t.getMessage());
            }
        });
    }

    private void uploadTextureOnRenderThread(String photoId, int w, int h, int[] argb) {
        try {
            class_310 mc = class_310.method_1551();
            if (mc == null) return;
            class_1011 ni = new class_1011(w, h, true);
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x < w; x++) {
                    int c = argb[row + x];
                    int a = (c >>> 24) & 0xFF;
                    int r = (c >>> 16) & 0xFF;
                    int g = (c >>> 8) & 0xFF;
                    int b = c & 0xFF;
                    int abgr = (a << 24) | (b << 16) | (g << 8) | r;
                    ni.method_4305(x, y, abgr);
                }
            }
            class_1043 tex = new class_1043(ni);
            class_2960 id = new class_2960(CamBridge.MOD_ID, "dynamic_photo/" + photoId.toLowerCase());
            mc.method_1531().method_4616(id, tex);
            ClientPhotoTex prev = clientTextures.put(photoId, new ClientPhotoTex(id, w, h, tex));
            if (prev != null && prev.texture != null && prev.texture != tex) {
                try { prev.texture.close(); } catch (Throwable ignored) {}
            }
            evictLruTexturesOnRenderThread(mc, photoId);
        } catch (Throwable t) {
            System.err.println("[CnCamera] RenderThread texture register failed for " + photoId + ": " + t.getMessage());
        }
    }

    private void evictLruTexturesOnRenderThread(class_310 mc, String keepKey) {
        while (clientTextures.size() > MAX_CLIENT_TEXTURES) {
            String oldestKey = null;
            long oldestTs = Long.MAX_VALUE;
            for (Map.Entry<String, ClientPhotoTex> e : clientTextures.entrySet()) {
                if (e.getKey().equals(keepKey)) continue;
                long ts = e.getValue().lastUsedMs;
                if (ts < oldestTs) {
                    oldestTs = ts;
                    oldestKey = e.getKey();
                }
            }
            if (oldestKey == null) break;
            ClientPhotoTex evicted = clientTextures.remove(oldestKey);
            clientRequested.remove(oldestKey);
            if (evicted != null) {
                try {
                    if (mc != null && mc.method_1531() != null && evicted.id != null) {
                        mc.method_1531().method_4615(evicted.id);
                    }
                } catch (Throwable ignored) {}
                try {
                    if (evicted.texture != null) evicted.texture.close();
                } catch (Throwable ignored) {}
            }
        }
    }

    public ClientPhotoTex getOrRequestClientTexture(String rawId) {
        String photoId = sanitizeId(rawId);
        if (photoId.isEmpty()) return null;
        ClientPhotoTex cached = clientTextures.get(photoId);
        if (cached != null) {
            cached.lastUsedMs = System.currentTimeMillis();
            return cached;
        }

        if (clientRequested.add(photoId)) {
            // 1. Check client local cache first
            Path cachedFile = getClientCacheDir().resolve(photoId + ".jpg");
            if (Files.isRegularFile(cachedFile)) {
                submitIo(() -> {
                    try {
                        registerClientPhotoBytes(photoId, Files.readAllBytes(cachedFile));
                    } catch (Throwable ignored) {}
                });
            } else {
                // 2. Request from server via C2S
                class_310 mc = class_310.method_1551();
                if (mc != null && mc.method_1562() != null) {
                    class_2540 buf = PacketByteBufs.create();
                    buf.method_10814("req_photo");
                    buf.method_10814(photoId);
                    ClientPlayNetworking.send(CamBridge.C2S_ACTION, buf);
                }
            }
        }
        return null;
    }

    public class_2960 getPlaceholderTexture() {
        return PLACEHOLDER;
    }
}
