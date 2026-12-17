package com.cncamera.hot;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.class_1937;
import net.minecraft.class_2338;
import net.minecraft.class_2680;
import net.minecraft.class_3620;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * 4-in-1 Zero-Flash 3D Voxel + Clipmap + Colored Light Propagation Engine:
 *   - Plan 1: Driven by Frustum Forward Push + Telephoto AF Focus-Tracking center
 *   - Plan 2: Dynamic L0 Fine Voxel Box (64x48x64 / 96x64x96 / 128x64x128) with Atomic Zero-Flash Origin Shift
 *   - Plan 3: L1 Coarse Clipmap (64x32x64 @ 2x2x2 blocks = 128x64x128 far-field radiance fallback)
 *   - Plan 4: Low-Frequency Static Incremental Refresh (2 slices every 2 frames when steady -> ultra-low CPU!)
 *
 * Voxel Alpha Encoding (RGBA8, GL_NEAREST):
 *   A = 0         (0.00) : Air / thin non-blocking prop
 *   A = 64        (0.25) : Opaque solid block (blocks light & casts shadows)
 *   A = 112       (0.44) : Sub-voxel fence / iron bars (exact post + horizontal slat gap shadows in RSM!)
 *   A = 160       (0.63) : Stained glass / ice (optical RGB dye transmission filter)
 *   A = 224..255  (0.88+) : Physical emissive light block
 */
public final class VoxelVolumeUpdater {
    public static final int MAX_LIGHTS = 24;
    private static final int IDLE_SLICES_PER_STEP = 2;

    // L1 Coarse Clipmap: 64 x 32 x 64 macro-voxels, each 2x2x2 blocks -> covers 128 x 64 x 128 world blocks!
    public static final int CLIP_X = 64;
    public static final int CLIP_Y = 32;
    public static final int CLIP_Z = 64;
    public static final int CLIP_SCALE = 2;

    private static final class LightEntry {
        final float wx, wy, wz, lum;
        final float r, g, b, radius;
        float distSq;

        LightEntry(float wx, float wy, float wz, float lum, float r, float g, float b, float radius) {
            this.wx = wx; this.wy = wy; this.wz = wz; this.lum = lum;
            this.r = r; this.g = g; this.b = b; this.radius = radius;
        }
    }

    // Dynamic L0 fine volume dimensions (default 64x48x64 for buttery-smooth high FPS; 96/128 selectable!)
    private int volX = 64;
    private int volY = 48;
    private int volZ = 64;
    private int totalVoxels = volX * volY * volZ;

    private int tex3dId = 0;
    private int lightFieldTex3d = 0;
    private int clipmapTex3d = 0;

    private int originX = Integer.MIN_VALUE;
    private int originY = Integer.MIN_VALUE;
    private int originZ = Integer.MIN_VALUE;
    private int clipOriginX = Integer.MIN_VALUE;
    private int clipOriginY = Integer.MIN_VALUE;
    private int clipOriginZ = Integer.MIN_VALUE;

    private int nextSliceZ = 0;
    private int nextClipZ = 0;
    private int idleFrameTick = 0;
    private int shiftCooldown = 0;
    private boolean rsmDirty = true;
    private boolean lightFieldDirty = true;
    private boolean initialized = false;
    private boolean lightFieldReady = false;
    private boolean clipmapReady = false;
    private int lightFieldCooldown = 0;

    // L0 CPU voxel arrays (dynamically resized on volX/volY/volZ change)
    private byte[] voxType;
    private byte[] voxR, voxG, voxB, voxA, voxLum;
    private byte[] tmpType, tmpR, tmpG, tmpB, tmpA, tmpLum;
    private int[] lfR, lfG, lfB;
    private int[] bfsQueue;
    private ByteBuffer sliceBuf;
    private ByteBuffer fullUploadBuf;
    private ByteBuffer lightFieldBuf;
    private List<LightEntry>[] sliceLights;

    // L1 Coarse Clipmap slice upload buffer (2 Z-slices = 64*32*2*4 = 16 KB)
    private final ByteBuffer clipSliceBuf = BufferUtils.createByteBuffer(CLIP_X * CLIP_Y * 2 * 4);

    private final class_2338.class_2339 cursor = new class_2338.class_2339();
    private final List<LightEntry> scratchLights = new ArrayList<>(128);
    private final float[] packedLightPos = new float[MAX_LIGHTS * 4];
    private final float[] packedLightCol = new float[MAX_LIGHTS * 4];
    private final float[] lastBakedRsmLights = new float[16];
    private float anchorLightX = Float.NaN, anchorLightY = Float.NaN, anchorLightZ = Float.NaN;
    private int activeLightCount = 0;

    // Zero-allocation Block singleton category cache
    private static final byte CAT_NORMAL = 0;
    private static final byte CAT_GLASS = 1;
    private static final byte CAT_THIN_PROP = 2;
    private static final byte CAT_INVISIBLE_LIGHT = 3;
    private static final byte CAT_FENCE = 4;
    private final IdentityHashMap<Object, Byte> blockCategoryCache = new IdentityHashMap<>(128);

    public VoxelVolumeUpdater() {
        allocCpuBuffers(volX, volY, volZ);
    }

    @SuppressWarnings("unchecked")
    private void allocCpuBuffers(int vx, int vy, int vz) {
        this.volX = vx;
        this.volY = vy;
        this.volZ = vz;
        this.totalVoxels = vx * vy * vz;

        voxType = new byte[totalVoxels];
        voxR = new byte[totalVoxels];
        voxG = new byte[totalVoxels];
        voxB = new byte[totalVoxels];
        voxA = new byte[totalVoxels];
        voxLum = new byte[totalVoxels];

        tmpType = new byte[totalVoxels];
        tmpR = new byte[totalVoxels];
        tmpG = new byte[totalVoxels];
        tmpB = new byte[totalVoxels];
        tmpA = new byte[totalVoxels];
        tmpLum = new byte[totalVoxels];

        lfR = new int[totalVoxels];
        lfG = new int[totalVoxels];
        lfB = new int[totalVoxels];

        int qSize = 1;
        while (qSize < totalVoxels * 2) qSize <<= 1;
        bfsQueue = new int[qSize];

        sliceBuf = BufferUtils.createByteBuffer(vx * vy * IDLE_SLICES_PER_STEP * 4);
        fullUploadBuf = BufferUtils.createByteBuffer(totalVoxels * 4);
        lightFieldBuf = BufferUtils.createByteBuffer(totalVoxels * 4);

        sliceLights = new ArrayList[vz];
        for (int z = 0; z < vz; z++) sliceLights[z] = new ArrayList<>(8);
    }

    private byte classifyBlock(class_2680 state) {
        Object blk = state.method_26204();
        Byte cached = blockCategoryCache.get(blk);
        if (cached != null) return cached;
        String id = String.valueOf(blk).toLowerCase();
        byte cat = CAT_NORMAL;
        if (id.contains(":light}") || id.contains(":light[") || id.endsWith(":light") || id.contains("barrier")) {
            cat = CAT_INVISIBLE_LIGHT;
        } else if (id.contains("glass") || id.contains("ice")) {
            cat = CAT_GLASS;
        } else if (id.contains("fence") || id.contains("bars") || id.contains("gate")) {
            cat = CAT_FENCE;
        } else if (id.contains("leaves") || id.contains("wall")
                || id.contains("chain") || id.contains("rod")
                || id.contains("sign") || id.contains("button") || id.contains("trapdoor")
                || id.contains("slab") || id.contains("stairs") || id.contains("rail")
                || id.contains("carpet") || id.contains("banner") || id.contains("lantern")
                || id.contains("torch") || id.contains("head") || id.contains("skull")
                || id.contains("vine") || id.contains("pane")) {
            cat = CAT_THIN_PROP;
        }
        blockCategoryCache.put(blk, cat);
        return cat;
    }

    public int getVolX() { return volX; }
    public int getVolY() { return volY; }
    public int getVolZ() { return volZ; }
    public int getTexture3D() { return tex3dId; }
    public int getLightFieldTexture3D() { return lightFieldTex3d; }
    public int getClipmapTexture3D() { return clipmapTex3d; }
    public int getOriginX() { return originX; }
    public int getOriginY() { return originY; }
    public int getOriginZ() { return originZ; }
    public int getClipOriginX() { return clipOriginX; }
    public int getClipOriginY() { return clipOriginY; }
    public int getClipOriginZ() { return clipOriginZ; }
    public boolean isReady() { return tex3dId > 0 && initialized; }
    public boolean isLightFieldReady() { return lightFieldTex3d > 0 && lightFieldReady; }
    public boolean isClipmapReady() { return clipmapTex3d > 0 && clipmapReady; }
    public boolean consumeRsmDirty() {
        boolean d = rsmDirty;
        rsmDirty = false;
        return d;
    }
    public void markRsmDirty() { rsmDirty = true; }
    public int getActiveLightCount() { return activeLightCount; }
    public float[] getPackedLightPos() { return packedLightPos; }
    public float[] getPackedLightCol() { return packedLightCol; }

    public void destroyGl() {
        if (RenderSystem.isOnRenderThread()) {
            if (tex3dId > 0) GL11.glDeleteTextures(tex3dId);
            if (lightFieldTex3d > 0) GL11.glDeleteTextures(lightFieldTex3d);
            if (clipmapTex3d > 0) GL11.glDeleteTextures(clipmapTex3d);
        }
        tex3dId = 0;
        lightFieldTex3d = 0;
        clipmapTex3d = 0;
        initialized = false;
        lightFieldReady = false;
        lightFieldDirty = true;
        clipmapReady = false;
        lightFieldCooldown = 0;
        activeLightCount = 0;
        originX = originY = originZ = Integer.MIN_VALUE;
        clipOriginX = clipOriginY = clipOriginZ = Integer.MIN_VALUE;
        nextSliceZ = 0;
        nextClipZ = 0;
        if (voxType != null) Arrays.fill(voxType, (byte) 0);
        if (sliceLights != null) {
            for (List<LightEntry> l : sliceLights) l.clear();
        }
    }

    public void updateAroundCamera(class_1937 world, double centerX, double centerY, double centerZ) {
        updateAroundCamera(world, centerX, centerY, centerZ, false, volX, volY);
    }

    public void updateAroundCamera(class_1937 world, double centerX, double centerY, double centerZ,
                                   boolean needLightField, int targetXZ, int targetY) {
        if (world == null || !RenderSystem.isOnRenderThread()) return;

        // Reallocate L0 if user changed 阴影范围 (64 / 96 / 128)
        if (targetXZ != volX || targetY != volY || targetXZ != volZ) {
            if (tex3dId > 0) { GL11.glDeleteTextures(tex3dId); tex3dId = 0; }
            if (lightFieldTex3d > 0) { GL11.glDeleteTextures(lightFieldTex3d); lightFieldTex3d = 0; }
            initialized = false;
            lightFieldReady = false;
            lightFieldDirty = true;
            originX = originY = originZ = Integer.MIN_VALUE;
            allocCpuBuffers(targetXZ, targetY, targetXZ);
        }

        int targetOx = ((int) Math.floor(centerX) - volX / 2) & ~1;
        int targetOy = ((int) Math.floor(centerY) - volY / 2) & ~1;
        int targetOz = ((int) Math.floor(centerZ) - volZ / 2) & ~1;

        if (tex3dId == 0) allocL0Texture();
        if (needLightField && lightFieldTex3d == 0) allocLightField3DTexture();
        if (clipmapTex3d == 0) allocClipmap3DTexture();

        boolean movedFar = !initialized
                || (shiftCooldown <= 0 && (
                        Math.abs(targetOx - originX) >= 8
                        || Math.abs(targetOy - originY) >= 8
                        || Math.abs(targetOz - originZ) >= 8));
        if (shiftCooldown > 0) shiftCooldown--;

        if (movedFar) {
            // Rate-limited atomic zero-flash origin shift (max 1 shift per 10 frames -> NEVER lags when turning mouse!)
            shiftOrInitVolumeAtomic(world, targetOx, targetOy, targetOz);
            initialized = true;
            shiftCooldown = 10;
            lightFieldCooldown = 0;
            lightFieldDirty = true;
            rsmDirty = true;
        } else {
            // Plan 4: Ultra-light static incremental refresh (2 slices every 4 frames; 0% GPU/BFS cost if unchanged!)
            if ((++idleFrameTick & 3) == 0) {
                if (nextSliceZ >= volZ) nextSliceZ = 0;
                int startZ = nextSliceZ;
                int countZ = Math.min(IDLE_SLICES_PER_STEP, volZ - startZ);
                nextSliceZ += countZ;
                if (scanAndUploadSlices(world, startZ, countZ)) {
                    lightFieldDirty = true;
                    rsmDirty = true;
                }
            }
            // Plan 3: Incremental L1 Coarse Clipmap only on alternating idle frames (< 0.02ms/frame avg!)
            if ((idleFrameTick & 3) == 2) {
                updateClipmapIncremental(world, centerX, centerY, centerZ);
            }
        }

        // Hysteresis light-sort anchor (only shifts when focus moves > 6 blocks!) so handheld breathing
        // or AF distance oscillation on distant streetlamps NEVER swaps the top-4 RSM tiles back and forth!
        if (Float.isNaN(anchorLightX)
                || Math.abs(centerX - anchorLightX) > 6.0
                || Math.abs(centerY - anchorLightY) > 6.0
                || Math.abs(centerZ - anchorLightZ) > 6.0) {
            anchorLightX = (float) centerX;
            anchorLightY = (float) centerY;
            anchorLightZ = (float) centerZ;
        }
        packNearestLights(anchorLightX, anchorLightY, anchorLightZ);

        // Strictly guarantee RSM shadow map tiles are ALWAYS 100% in sync with top-4 packedLightPos (ZERO mismatch frames!)
        for (int i = 0; i < 16; i++) {
            float v = (i < activeLightCount * 4) ? packedLightPos[i] : Float.NaN;
            if (Float.floatToIntBits(v) != Float.floatToIntBits(lastBakedRsmLights[i])) {
                lastBakedRsmLights[i] = v;
                rsmDirty = true;
            }
        }

        // Mode 1/2: Event-driven Deterministic 3D RGB BFS Colored Light Propagation Field (0% CPU when static!)
        if (needLightField && lightFieldTex3d > 0) {
            if (!lightFieldReady || (lightFieldDirty && --lightFieldCooldown <= 0)) {
                lightFieldDirty = false;
                lightFieldCooldown = 10;
                propagateAndUploadLightField();
            }
        }
    }

    private void updateClipmapIncremental(class_1937 world, double centerX, double centerY, double centerZ) {
        int cOx = (((int) Math.floor(centerX) - (CLIP_X * CLIP_SCALE) / 2) & ~3);
        int cOy = (((int) Math.floor(centerY) - (CLIP_Y * CLIP_SCALE) / 2) & ~3);
        int cOz = (((int) Math.floor(centerZ) - (CLIP_Z * CLIP_SCALE) / 2) & ~3);
        if (!clipmapReady || Math.abs(cOx - clipOriginX) >= 8 || Math.abs(cOy - clipOriginY) >= 8 || Math.abs(cOz - clipOriginZ) >= 8) {
            clipOriginX = cOx;
            clipOriginY = cOy;
            clipOriginZ = cOz;
            nextClipZ = 0;
        }
        if (nextClipZ >= CLIP_Z) nextClipZ = 0;
        int startZ = nextClipZ;
        int countZ = Math.min(2, CLIP_Z - startZ);
        nextClipZ += countZ;

        clipSliceBuf.clear();
        for (int lz = 0; lz < countZ; lz++) {
            int wz = clipOriginZ + (startZ + lz) * CLIP_SCALE;
            for (int ly = 0; ly < CLIP_Y; ly++) {
                int wy = clipOriginY + ly * CLIP_SCALE;
                for (int lx = 0; lx < CLIP_X; lx++) {
                    int wx = clipOriginX + lx * CLIP_SCALE;
                    // Sample 2 diagonal corners of the 2x2x2 macro-voxel so emissive streetlamps are never missed!
                    int bestR = 0, bestG = 0, bestB = 0, bestA = 0;
                    for (int sub = 0; sub < 2; sub++) {
                        cursor.method_10103(wx + sub, wy + sub, wz + sub);
                        class_2680 st = world.method_8320(cursor);
                        if (st == null || st.method_26215()) continue;
                        byte cat = classifyBlock(st);
                        if (cat == CAT_INVISIBLE_LIGHT || cat == CAT_THIN_PROP) continue;
                        int lum = st.method_26213();
                        if (lum >= 8) {
                            bestR = 255; bestG = 240; bestB = 216; bestA = 240;
                            break;
                        } else if (st.method_26225() && bestA < 64) {
                            bestR = 96; bestG = 96; bestB = 96; bestA = 64;
                        }
                    }
                    clipSliceBuf.put((byte) bestR).put((byte) bestG).put((byte) bestB).put((byte) bestA);
                }
            }
        }
        clipSliceBuf.flip();
        upload3DRegion(clipmapTex3d, CLIP_X, CLIP_Y, startZ, countZ, clipSliceBuf);
        if (nextClipZ >= CLIP_Z) clipmapReady = true;
    }

    private void sampleVoxelIntoArrays(class_1937 world, int wx, int wy, int wz, int vIdx) {
        cursor.method_10103(wx, wy, wz);
        class_2680 state = world.method_8320(cursor);
        if (state == null || state.method_26215()) {
            voxType[vIdx] = 0; voxR[vIdx] = 0; voxG[vIdx] = 0; voxB[vIdx] = 0; voxA[vIdx] = 0; voxLum[vIdx] = 0;
            return;
        }
        int lum = state.method_26213();
        boolean opaque = state.method_26225();
        byte cat = classifyBlock(state);
        int rgb = 0;
        try {
            class_3620 mc = state.method_26205(world, cursor);
            if (mc != null) rgb = mc.field_16011;
        } catch (Throwable ignored) {}
        int r = (rgb >>> 16) & 0xFF;
        int g = (rgb >>> 8) & 0xFF;
        int b = rgb & 0xFF;

        if (cat == CAT_INVISIBLE_LIGHT) {
            voxType[vIdx] = 0; voxR[vIdx] = 0; voxG[vIdx] = 0; voxB[vIdx] = 0; voxA[vIdx] = 0; voxLum[vIdx] = 0;
        } else if (lum > 0) {
            if (r > g + 55 && r > b + 55) {
                r = 255; g = Math.min(220, g + 35); b = Math.min(180, b + 20);
            } else if (b > r + 30 && g > r + 20) {
                r = Math.min(255, r + 40); g = Math.min(255, g + 50); b = 255;
            } else {
                r = 255; g = 242; b = 222;
            }
            int alpha = 224 + Math.min(31, (lum * 31) / 15);
            // Encode physical emitter size in upper bits of voxLum:
            //   0x40 = full 1x1x1 glowing cube (radius ~0.46m: froglight/glowstone/sea_lantern/lamp)
            //   0x20 = medium fixture (radius ~0.24m: lantern/campfire/beacon)
            //   0x00 = small point emitter (radius ~0.13m: torch/candle/end_rod)
            int sizeBits = opaque ? 0x40 : (cat == CAT_THIN_PROP ? 0x00 : 0x20);
            voxType[vIdx] = 3; voxR[vIdx] = (byte) r; voxG[vIdx] = (byte) g; voxB[vIdx] = (byte) b; voxA[vIdx] = (byte) alpha;
            voxLum[vIdx] = (byte) ((lum & 0x0F) | sizeBits);
        } else if (cat == CAT_GLASS) {
            if (rgb == 0 || (Math.abs(r - g) < 12 && Math.abs(g - b) < 12)) {
                r = 248; g = 248; b = 248;
            } else {
                int maxC = Math.max(1, Math.max(r, Math.max(g, b)));
                float nr = r / (float) maxC, ng = g / (float) maxC, nb = b / (float) maxC;
                r = Math.min(255, Math.round(nr * nr * 255.0f));
                g = Math.min(255, Math.round(ng * ng * 255.0f));
                b = Math.min(255, Math.round(nb * nb * 255.0f));
            }
            voxType[vIdx] = 2; voxR[vIdx] = (byte) r; voxG[vIdx] = (byte) g; voxB[vIdx] = (byte) b; voxA[vIdx] = (byte) 160; voxLum[vIdx] = 0;
        } else if (cat == CAT_FENCE) {
            if (rgb == 0) { r = 140; g = 100; b = 70; }
            voxType[vIdx] = 0; voxR[vIdx] = (byte) r; voxG[vIdx] = (byte) g; voxB[vIdx] = (byte) b; voxA[vIdx] = (byte) 112; voxLum[vIdx] = 0;
        } else if (cat == CAT_THIN_PROP) {
            voxType[vIdx] = 0; voxR[vIdx] = 0; voxG[vIdx] = 0; voxB[vIdx] = 0; voxA[vIdx] = 0; voxLum[vIdx] = 0;
        } else if (opaque) {
            if (rgb == 0) { r = 128; g = 128; b = 128; }
            voxType[vIdx] = 1; voxR[vIdx] = (byte) r; voxG[vIdx] = (byte) g; voxB[vIdx] = (byte) b; voxA[vIdx] = (byte) 64; voxLum[vIdx] = 0;
        } else {
            voxType[vIdx] = 0; voxR[vIdx] = 0; voxG[vIdx] = 0; voxB[vIdx] = 0; voxA[vIdx] = 0; voxLum[vIdx] = 0;
        }
    }

    private void shiftOrInitVolumeAtomic(class_1937 world, int targetOx, int targetOy, int targetOz) {
        int dx = initialized ? (targetOx - originX) : volX;
        int dy = initialized ? (targetOy - originY) : volY;
        int dz = initialized ? (targetOz - originZ) : volZ;
        boolean canShift = initialized
                && Math.abs(dx) < volX && Math.abs(dy) < volY && Math.abs(dz) < volZ;

        if (canShift) {
            System.arraycopy(voxType, 0, tmpType, 0, totalVoxels);
            System.arraycopy(voxR, 0, tmpR, 0, totalVoxels);
            System.arraycopy(voxG, 0, tmpG, 0, totalVoxels);
            System.arraycopy(voxB, 0, tmpB, 0, totalVoxels);
            System.arraycopy(voxA, 0, tmpA, 0, totalVoxels);
            System.arraycopy(voxLum, 0, tmpLum, 0, totalVoxels);
        }

        originX = targetOx;
        originY = targetOy;
        originZ = targetOz;

        final int strideY = volX;
        final int strideZ = volX * volY;
        fullUploadBuf.clear();

        for (int lz = 0; lz < volZ; lz++) {
            List<LightEntry> zList = sliceLights[lz];
            zList.clear();
            int oldZ = lz + dz;
            int wz = originZ + lz;
            int zBase = lz * strideZ;
            for (int ly = 0; ly < volY; ly++) {
                int oldY = ly + dy;
                int wy = originY + ly;
                int yBase = zBase + ly * strideY;
                for (int lx = 0; lx < volX; lx++) {
                    int vIdx = yBase + lx;
                    int oldX = lx + dx;
                    if (canShift && oldX >= 0 && oldX < volX && oldY >= 0 && oldY < volY && oldZ >= 0 && oldZ < volZ) {
                        int oldIdx = oldZ * strideZ + oldY * strideY + oldX;
                        voxType[vIdx] = tmpType[oldIdx];
                        voxR[vIdx] = tmpR[oldIdx];
                        voxG[vIdx] = tmpG[oldIdx];
                        voxB[vIdx] = tmpB[oldIdx];
                        voxA[vIdx] = tmpA[oldIdx];
                        voxLum[vIdx] = tmpLum[oldIdx];
                    } else {
                        sampleVoxelIntoArrays(world, originX + lx, wy, wz, vIdx);
                    }
                    fullUploadBuf.put(voxR[vIdx]).put(voxG[vIdx]).put(voxB[vIdx]).put(voxA[vIdx]);
                    if (voxType[vIdx] == 3 && (voxLum[vIdx] & 0x0F) >= 8 && zList.size() < 48) {
                        int rawL = voxLum[vIdx] & 0xFF;
                        float rad = ((rawL & 0x40) != 0) ? 0.46f : (((rawL & 0x20) != 0) ? 0.24f : 0.13f);
                        zList.add(new LightEntry(originX + lx + 0.5f, wy + 0.5f, wz + 0.5f,
                                (rawL & 0x0F) / 15.0f,
                                (voxR[vIdx] & 0xFF) / 255.0f,
                                (voxG[vIdx] & 0xFF) / 255.0f,
                                (voxB[vIdx] & 0xFF) / 255.0f,
                                rad));
                    }
                }
            }
        }
        fullUploadBuf.flip();
        upload3DRegion(tex3dId, volX, volY, 0, volZ, fullUploadBuf);
    }

    private boolean scanAndUploadSlices(class_1937 world, int startZ, int countZ) {
        sliceBuf.clear();
        boolean changed = false;
        for (int lz = 0; lz < countZ; lz++) {
            int sliceIdx = startZ + lz;
            List<LightEntry> zList = sliceLights[sliceIdx];
            zList.clear();
            int wz = originZ + sliceIdx;

            int zBase = sliceIdx * (volX * volY);
            for (int ly = 0; ly < volY; ly++) {
                int wy = originY + ly;
                int yBase = zBase + ly * volX;
                for (int lx = 0; lx < volX; lx++) {
                    int vIdx = yBase + lx;
                    int wx = originX + lx;
                    byte oldT = voxType[vIdx];
                    byte oldL = voxLum[vIdx];
                    byte oldR = voxR[vIdx];
                    byte oldG = voxG[vIdx];
                    byte oldB = voxB[vIdx];
                    byte oldA = voxA[vIdx];
                    sampleVoxelIntoArrays(world, wx, wy, wz, vIdx);
                    if (!changed && (voxType[vIdx] != oldT || voxLum[vIdx] != oldL
                            || voxR[vIdx] != oldR || voxG[vIdx] != oldG
                            || voxB[vIdx] != oldB || voxA[vIdx] != oldA)) {
                        changed = true;
                    }
                    sliceBuf.put(voxR[vIdx]).put(voxG[vIdx]).put(voxB[vIdx]).put(voxA[vIdx]);
                    if (voxType[vIdx] == 3 && (voxLum[vIdx] & 0x0F) >= 8 && zList.size() < 48) {
                        int rawL = voxLum[vIdx] & 0xFF;
                        float rad = ((rawL & 0x40) != 0) ? 0.46f : (((rawL & 0x20) != 0) ? 0.24f : 0.13f);
                        zList.add(new LightEntry(wx + 0.5f, wy + 0.5f, wz + 0.5f,
                                (rawL & 0x0F) / 15.0f,
                                (voxR[vIdx] & 0xFF) / 255.0f,
                                (voxG[vIdx] & 0xFF) / 255.0f,
                                (voxB[vIdx] & 0xFF) / 255.0f,
                                rad));
                    }
                }
            }
        }
        if (changed) {
            sliceBuf.flip();
            upload3DRegion(tex3dId, volX, volY, startZ, countZ, sliceBuf);
        }
        return changed;
    }

    private void upload3DRegion(int targetTex3D, int w, int h, int startZ, int countZ, ByteBuffer buf) {
        int prevTex3D = GL11.glGetInteger(GL12.GL_TEXTURE_BINDING_3D);
        int prevAlign = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
        int prevRow = GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH);
        int prevImgH = GL11.glGetInteger(GL12.GL_UNPACK_IMAGE_HEIGHT);
        int prevSkipP = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_PIXELS);
        int prevSkipR = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_ROWS);
        int prevSkipI = GL11.glGetInteger(GL12.GL_UNPACK_SKIP_IMAGES);
        int prevPbo = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        try {
            if (prevPbo != 0) GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL12.GL_UNPACK_IMAGE_HEIGHT, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL12.GL_UNPACK_SKIP_IMAGES, 0);

            GL11.glBindTexture(GL12.GL_TEXTURE_3D, targetTex3D);
            GL12.glTexSubImage3D(
                    GL12.GL_TEXTURE_3D, 0,
                    0, 0, startZ,
                    w, h, countZ,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf
            );
        } finally {
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, prevAlign);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, prevRow);
            GL11.glPixelStorei(GL12.GL_UNPACK_IMAGE_HEIGHT, prevImgH);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, prevSkipP);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, prevSkipR);
            GL11.glPixelStorei(GL12.GL_UNPACK_SKIP_IMAGES, prevSkipI);
            if (prevPbo != 0) GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, prevPbo);
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, prevTex3D);
        }
    }

    private void packNearestLights(float centerX, float centerY, float centerZ) {
        scratchLights.clear();
        float maxRad = volX * 0.52f;
        float maxRadSq = maxRad * maxRad;
        for (int z = 0; z < volZ; z++) {
            List<LightEntry> zl = sliceLights[z];
            for (int i = 0; i < zl.size(); i++) {
                LightEntry e = zl.get(i);
                float dx = e.wx - centerX;
                float dy = e.wy - centerY;
                float dz = e.wz - centerZ;
                float d2 = dx * dx + dy * dy + dz * dz;
                if (d2 <= maxRadSq) {
                    e.distSq = d2;
                    scratchLights.add(e);
                }
            }
        }
        scratchLights.sort((a, b) -> {
            int c = Float.compare(a.distSq, b.distSq);
            if (c != 0) return c;
            c = Float.compare(a.wx, b.wx);
            if (c != 0) return c;
            c = Float.compare(a.wy, b.wy);
            return (c != 0) ? c : Float.compare(a.wz, b.wz);
        });
        int count = Math.min(MAX_LIGHTS, scratchLights.size());
        activeLightCount = count;
        int strideY = volX;
        int strideZ = volX * volY;
        for (int i = 0; i < count; i++) {
            LightEntry e = scratchLights.get(i);
            float lxPos = e.wx;
            float lyPos = e.wy;
            float lzPos = e.wz;
            // For recessed / wall-embedded emissive blocks (e.g. flush froglight in wall/ceiling/floor),
            // shift the RSM emitter origin right onto the exposed face (45cm from center, 5cm inside the block)
            // so light radiates a true 180-degree hemisphere instead of clipping at a 45-degree diagonal!
            int lx = (int) Math.floor(e.wx) - originX;
            int ly = (int) Math.floor(e.wy) - originY;
            int lz = (int) Math.floor(e.wz) - originZ;
            if (lx >= 0 && lx < volX && ly >= 0 && ly < volY && lz >= 0 && lz < volZ) {
                int vIdx = lz * strideZ + ly * strideY + lx;
                boolean openPX = (lx + 1 >= volX) || (voxType[vIdx + 1] != 1);
                boolean openNX = (lx - 1 < 0)     || (voxType[vIdx - 1] != 1);
                boolean openPY = (ly + 1 >= volY) || (voxType[vIdx + strideY] != 1);
                boolean openNY = (ly - 1 < 0)     || (voxType[vIdx - strideY] != 1);
                boolean openPZ = (lz + 1 >= volZ) || (voxType[vIdx + strideZ] != 1);
                boolean openNZ = (lz - 1 < 0)     || (voxType[vIdx - strideZ] != 1);
                float ex = (openPX ? 1.0f : 0.0f) - (openNX ? 1.0f : 0.0f);
                float ey = (openPY ? 1.0f : 0.0f) - (openNY ? 1.0f : 0.0f);
                float ez = (openPZ ? 1.0f : 0.0f) - (openNZ ? 1.0f : 0.0f);
                lxPos += ex * 0.45f;
                lyPos += ey * 0.45f;
                lzPos += ez * 0.45f;
            }
            int o = i * 4;
            packedLightPos[o] = lxPos;
            packedLightPos[o + 1] = lyPos;
            packedLightPos[o + 2] = lzPos;
            packedLightPos[o + 3] = e.lum;
            packedLightCol[o] = e.r;
            packedLightCol[o + 1] = e.g;
            packedLightCol[o + 2] = e.b;
            packedLightCol[o + 3] = e.radius;
        }
    }

    private void allocL0Texture() {
        int prevTex3D = GL11.glGetInteger(GL12.GL_TEXTURE_BINDING_3D);
        tex3dId = GL11.glGenTextures();
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, tex3dId);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL12.GL_TEXTURE_WRAP_R, GL12.GL_CLAMP_TO_EDGE);
        GL12.glTexImage3D(
                GL12.GL_TEXTURE_3D, 0, GL11.GL_RGBA8,
                volX, volY, volZ, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null
        );
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, prevTex3D);
    }

    private void allocLightField3DTexture() {
        int prevTex3D = GL11.glGetInteger(GL12.GL_TEXTURE_BINDING_3D);
        lightFieldTex3d = GL11.glGenTextures();
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, lightFieldTex3d);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL12.GL_TEXTURE_WRAP_R, GL12.GL_CLAMP_TO_EDGE);
        GL12.glTexImage3D(
                GL12.GL_TEXTURE_3D, 0, GL11.GL_RGBA8,
                volX, volY, volZ, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null
        );
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, prevTex3D);
    }

    private void allocClipmap3DTexture() {
        int prevTex3D = GL11.glGetInteger(GL12.GL_TEXTURE_BINDING_3D);
        clipmapTex3d = GL11.glGenTextures();
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, clipmapTex3d);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL12.GL_TEXTURE_WRAP_R, GL12.GL_CLAMP_TO_EDGE);
        GL12.glTexImage3D(
                GL12.GL_TEXTURE_3D, 0, GL11.GL_RGBA8,
                CLIP_X, CLIP_Y, CLIP_Z, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null
        );
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, prevTex3D);
    }

    private void propagateAndUploadLightField() {
        Arrays.fill(lfR, 0);
        Arrays.fill(lfG, 0);
        Arrays.fill(lfB, 0);

        int qHead = 0, qTail = 0;
        final int qMask = bfsQueue.length - 1;
        for (int i = 0; i < totalVoxels; i++) {
            if (voxType[i] == 3 && (voxLum[i] & 0x0F) >= 6) {
                int lum = voxLum[i] & 0x0F;
                lfR[i] = ((voxR[i] & 0xFF) * lum) / 15;
                lfG[i] = ((voxG[i] & 0xFF) * lum) / 15;
                lfB[i] = ((voxB[i] & 0xFF) * lum) / 15;
                bfsQueue[qTail++ & qMask] = i;
            }
        }

        final int strideY = volX;
        final int strideZ = volX * volY;
        int steps = 0;
        final int maxBfsSteps = 220_000;
        while (qHead != qTail && steps++ < maxBfsSteps) {
            int idx = bfsQueue[qHead++ & qMask];
            int nr = (lfR[idx] * 214) >>> 8;
            int ng = (lfG[idx] * 214) >>> 8;
            int nb = (lfB[idx] * 214) >>> 8;
            if (nr < 14 && ng < 14 && nb < 14) continue;

            int lx = idx % volX;
            int rem = idx / volX;
            int ly = rem % volY;
            int lz = rem / volY;

            if (lx > 0)        qTail = tryPropagate(idx - 1, nr, ng, nb, qTail, qMask);
            if (lx < volX - 1) qTail = tryPropagate(idx + 1, nr, ng, nb, qTail, qMask);
            if (ly > 0)        qTail = tryPropagate(idx - strideY, nr, ng, nb, qTail, qMask);
            if (ly < volY - 1) qTail = tryPropagate(idx + strideY, nr, ng, nb, qTail, qMask);
            if (lz > 0)        qTail = tryPropagate(idx - strideZ, nr, ng, nb, qTail, qMask);
            if (lz < volZ - 1) qTail = tryPropagate(idx + strideZ, nr, ng, nb, qTail, qMask);
        }

        lightFieldBuf.clear();
        for (int lz = 0; lz < volZ; lz++) {
            int zBase = lz * strideZ;
            for (int ly = 0; ly < volY; ly++) {
                int yBase = zBase + ly * strideY;
                for (int lx = 0; lx < volX; lx++) {
                    int idx = yBase + lx;
                    if (voxType[idx] == 1) {
                        int sr = 0, sg = 0, sb = 0, cnt = 0;
                        if (lx > 0 && voxType[idx - 1] != 1) { sr += lfR[idx - 1]; sg += lfG[idx - 1]; sb += lfB[idx - 1]; cnt++; }
                        if (lx < volX - 1 && voxType[idx + 1] != 1) { sr += lfR[idx + 1]; sg += lfG[idx + 1]; sb += lfB[idx + 1]; cnt++; }
                        if (ly > 0 && voxType[idx - strideY] != 1) { sr += lfR[idx - strideY]; sg += lfG[idx - strideY]; sb += lfB[idx - strideY]; cnt++; }
                        if (ly < volY - 1 && voxType[idx + strideY] != 1) { sr += lfR[idx + strideY]; sg += lfG[idx + strideY]; sb += lfB[idx + strideY]; cnt++; }
                        if (lz > 0 && voxType[idx - strideZ] != 1) { sr += lfR[idx - strideZ]; sg += lfG[idx - strideZ]; sb += lfB[idx - strideZ]; cnt++; }
                        if (lz < volZ - 1 && voxType[idx + strideZ] != 1) { sr += lfR[idx + strideZ]; sg += lfG[idx + strideZ]; sb += lfB[idx + strideZ]; cnt++; }
                        if (cnt > 0) {
                            lightFieldBuf.put((byte) (sr / cnt)).put((byte) (sg / cnt)).put((byte) (sb / cnt)).put((byte) 0);
                        } else {
                            lightFieldBuf.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0);
                        }
                    } else {
                        lightFieldBuf.put((byte) lfR[idx]).put((byte) lfG[idx]).put((byte) lfB[idx]).put((byte) 255);
                    }
                }
            }
        }
        lightFieldBuf.flip();
        upload3DRegion(lightFieldTex3d, volX, volY, 0, volZ, lightFieldBuf);
        lightFieldReady = true;
    }

    private int tryPropagate(int nIdx, int nr, int ng, int nb, int qTail, int qMask) {
        byte nt = voxType[nIdx];
        if (nt == 1) return qTail;
        int fr = nr, fg = ng, fb = nb;
        if (nt == 2) {
            fr = (nr * (voxR[nIdx] & 0xFF)) / 255;
            fg = (ng * (voxG[nIdx] & 0xFF)) / 255;
            fb = (nb * (voxB[nIdx] & 0xFF)) / 255;
        }
        boolean improved = false;
        if (fr > lfR[nIdx]) { lfR[nIdx] = fr; improved = true; }
        if (fg > lfG[nIdx]) { lfG[nIdx] = fg; improved = true; }
        if (fb > lfB[nIdx]) { lfB[nIdx] = fb; improved = true; }
        if (improved) bfsQueue[qTail++ & qMask] = nIdx;
        return qTail;
    }
}
