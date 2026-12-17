package com.cncamera.hot;

import com.cncamera.shell.CamBridge;
import net.minecraft.class_1011;
import net.minecraft.class_1043;
import net.minecraft.class_1921;
import net.minecraft.class_2960;
import net.minecraft.class_310;
import net.minecraft.class_4587;
import net.minecraft.class_4588;
import net.minecraft.class_4597;
import net.minecraft.class_4608;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads and renders the Blender-sculpted, Cycles-baked 3-part telescoping flagship mirrorless camera
 * (camera_body.obj + camera_mid.obj + camera_front.obj + 3 baked 1024x1024 PBR style atlases)
 * directly from mc-cn-camera-hot.jar so /cam reload updates both geometry and textures live!
 */
public final class BlenderCameraMesh {
    private static final String BASE_PATH = "/cncamera_models/";

    private static final class MeshPart {
        // Interleaved per-quad (4 vertices x 8 floats = 32 floats per quad: x,y,z, u,v, nx,ny,nz)
        final float[] quads;
        final int quadCount;

        MeshPart(float[] quads) {
            this.quads = quads;
            this.quadCount = quads.length / 32;
        }
    }

    private static volatile boolean loadAttempted = false;
    private static volatile boolean loadSuccess = false;
    private static MeshPart bodyPart;
    private static MeshPart midPart;
    private static MeshPart frontPart;
    private static MeshPart tripodPart;
    private static MeshPart albumPart;

    private static final class_2960[] STYLE_TEX_IDS = new class_2960[3];
    private static final class_1043[] STYLE_TEX_OBJS = new class_1043[3];
    private static class_2960 solidWhiteTexId;
    private static class_1043 solidWhiteTexObj;
    private static int reloadGeneration = 0;

    private BlenderCameraMesh() {}

    public static boolean isAvailable() {
        ensureLoaded();
        return loadSuccess;
    }

    public static synchronized void ensureLoaded() {
        if (loadAttempted) return;
        loadAttempted = true;
        try {
            bodyPart = loadObj(BASE_PATH + "camera_body.obj");
            midPart = loadObj(BASE_PATH + "camera_mid.obj");
            frontPart = loadObj(BASE_PATH + "camera_front.obj");
            tripodPart = loadObj(BASE_PATH + "tripod_mc.obj");
            albumPart = loadObj(BASE_PATH + "album_mc.obj");
            if (bodyPart == null || midPart == null || frontPart == null) {
                System.err.println("[CnCamera] BlenderCameraMesh missing OBJ resources in hot JAR.");
                return;
            }
            class_310 mc = class_310.method_1551();
            if (mc == null || mc.method_1531() == null) {
                loadAttempted = false;
                return;
            }
            reloadGeneration++;
            // Register a 4x4 pure white dynamic texture for vertex-colored parts (selfie stick) so it NEVER shows purple-black!
            class_1011 whiteImg = new class_1011(4, 4, true);
            for (int wy = 0; wy < 4; wy++) {
                for (int wx = 0; wx < 4; wx++) whiteImg.method_4305(wx, wy, 0xFFFFFFFF);
            }
            solidWhiteTexObj = new class_1043(whiteImg);
            solidWhiteTexObj.method_4524();
            solidWhiteTexId = new class_2960(CamBridge.MOD_ID, "dynamic/solid_white_g" + reloadGeneration);
            mc.method_1531().method_4616(solidWhiteTexId, solidWhiteTexObj);
            for (int i = 0; i < 3; i++) {
                String path = BASE_PATH + "camera_style_" + i + ".png";
                try (InputStream in = BlenderCameraMesh.class.getResourceAsStream(path)) {
                    if (in == null) {
                        System.err.println("[CnCamera] Missing baked texture: " + path);
                        return;
                    }
                    class_1011 img = class_1011.method_4309(in);
                    class_1043 dynTex = new class_1043(img);
                    dynTex.method_4524(); // upload to GPU
                    class_2960 id = new class_2960(CamBridge.MOD_ID, "dynamic/blender_cam_s" + i + "_g" + reloadGeneration);
                    mc.method_1531().method_4616(id, dynTex);
                    STYLE_TEX_IDS[i] = id;
                    STYLE_TEX_OBJS[i] = dynTex;
                }
            }
            loadSuccess = true;
            System.out.println("[CnCamera] Loaded MC-style Blender camera mesh ("
                    + (bodyPart.quadCount + midPart.quadCount + frontPart.quadCount)
                    + " quads, 3x 128px pixel-art atlases)");
        } catch (Throwable t) {
            System.err.println("[CnCamera] Failed loading BlenderCameraMesh: " + t.getMessage());
            t.printStackTrace();
            loadSuccess = false;
        }
    }

    public static synchronized void destroyGl() {
        class_310 mc = class_310.method_1551();
        for (int i = 0; i < 3; i++) {
            if (STYLE_TEX_IDS[i] != null && mc != null && mc.method_1531() != null) {
                try {
                    mc.method_1531().method_4615(STYLE_TEX_IDS[i]);
                } catch (Throwable ignored) {}
            }
            if (STYLE_TEX_OBJS[i] != null) {
                try {
                    STYLE_TEX_OBJS[i].close();
                } catch (Throwable ignored) {}
            }
            STYLE_TEX_IDS[i] = null;
            STYLE_TEX_OBJS[i] = null;
        }
        if (solidWhiteTexId != null && mc != null && mc.method_1531() != null) {
            try { mc.method_1531().method_4615(solidWhiteTexId); } catch (Throwable ignored) {}
        }
        if (solidWhiteTexObj != null) {
            try { solidWhiteTexObj.close(); } catch (Throwable ignored) {}
        }
        solidWhiteTexId = null;
        solidWhiteTexObj = null;
        bodyPart = null;
        midPart = null;
        frontPart = null;
        tripodPart = null;
        albumPart = null;
        loadAttempted = false;
        loadSuccess = false;
    }

    public static class_2960 getSolidWhiteTex() {
        ensureLoaded();
        return solidWhiteTexId;
    }

    public static boolean renderTripod(class_4587 matrices, class_4597 consumers, int light) {
        ensureLoaded();
        if (!loadSuccess || tripodPart == null || STYLE_TEX_IDS[0] == null) return false;
        if (light == 0) light = 0x00E000A0;
        class_4588 vc = consumers.getBuffer(class_1921.method_23572(STYLE_TEX_IDS[0]));
        drawPart(matrices, vc, tripodPart, 0.0f, light);
        return true;
    }

    public static boolean renderAlbum(class_4587 matrices, class_4597 consumers, int light) {
        ensureLoaded();
        if (!loadSuccess || albumPart == null || STYLE_TEX_IDS[0] == null) return false;
        if (light == 0) light = 0x00E000A0;
        class_4588 vc = consumers.getBuffer(class_1921.method_23572(STYLE_TEX_IDS[0]));
        drawPart(matrices, vc, albumPart, 0.0f, light);
        return true;
    }

    public static boolean render(class_4587 matrices, class_4597 consumers, int light, float focalMm, int bodyStyle) {
        ensureLoaded();
        if (!loadSuccess) return false;
        int style = Math.max(0, Math.min(2, bodyStyle));
        class_2960 texId = STYLE_TEX_IDS[style];
        if (texId == null) return false;
        if (light == 0) light = 0x00E000A0;

        float zoomT = Math.max(0.0f, Math.min(1.0f, (focalMm - 6.0f) / 194.0f));
        float midSlideZ = zoomT * 0.105f;
        float frontSlideZ = zoomT * 0.200f;

        class_4588 vc = consumers.getBuffer(class_1921.method_23572(texId));

        // 1. Static sculpted chassis + base lens barrel
        drawPart(matrices, vc, bodyPart, 0.0f, light);
        // 2. Telescoping mid barrel
        drawPart(matrices, vc, midPart, midSlideZ, light);
        // 3. Telescoping front barrel + curved 4-petal tulip hood + domed sapphire glass
        drawPart(matrices, vc, frontPart, frontSlideZ, light);
        return true;
    }

    private static void drawPart(class_4587 matrices, class_4588 vc, MeshPart part, float zOffset, int light) {
        if (part == null || part.quadCount <= 0) return;
        class_4587.class_4665 entry = matrices.method_23760();
        Matrix4f m = entry.method_23761();
        Matrix3f n = entry.method_23762();
        float[] q = part.quads;
        int len = q.length;
        int lu = light & 0xFFFF;
        int lv = (light >>> 16) & 0xFFFF;
        for (int i = 0; i < len; i += 8) {
            vc.method_22918(m, q[i], q[i + 1], q[i + 2] + zOffset)
                    .method_1336(255, 255, 255, 255)
                    .method_22913(q[i + 3], q[i + 4])
                    .method_22922(class_4608.field_21444)
                    .method_22921(lu, lv)
                    .method_23763(n, q[i + 5], q[i + 6], q[i + 7])
                    .method_1344();
        }
    }

    private static MeshPart loadObj(String resourcePath) throws Exception {
        try (InputStream in = BlenderCameraMesh.class.getResourceAsStream(resourcePath)) {
            if (in == null) return null;
            List<Float> pos = new ArrayList<>(4096);
            List<Float> uvs = new ArrayList<>(4096);
            List<Float> nrm = new ArrayList<>(4096);
            List<Float> quadBuf = new ArrayList<>(16384);

            try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.isEmpty() || line.charAt(0) == '#') continue;
                    if (line.startsWith("v ")) {
                        String[] p = line.split("\\s+");
                        if (p.length >= 4) {
                            pos.add(Float.parseFloat(p[1]));
                            pos.add(Float.parseFloat(p[2]));
                            pos.add(Float.parseFloat(p[3]));
                        }
                    } else if (line.startsWith("vt ")) {
                        String[] p = line.split("\\s+");
                        if (p.length >= 3) {
                            uvs.add(Float.parseFloat(p[1]));
                            uvs.add(1.0f - Float.parseFloat(p[2])); // Flip Blender V -> MC PNG V
                        }
                    } else if (line.startsWith("vn ")) {
                        String[] p = line.split("\\s+");
                        if (p.length >= 4) {
                            nrm.add(Float.parseFloat(p[1]));
                            nrm.add(Float.parseFloat(p[2]));
                            nrm.add(Float.parseFloat(p[3]));
                        }
                    } else if (line.startsWith("f ")) {
                        String[] p = line.split("\\s+");
                        int cnt = p.length - 1;
                        if (cnt == 4) {
                            appendVert(quadBuf, p[1], pos, uvs, nrm);
                            appendVert(quadBuf, p[2], pos, uvs, nrm);
                            appendVert(quadBuf, p[3], pos, uvs, nrm);
                            appendVert(quadBuf, p[4], pos, uvs, nrm);
                        } else if (cnt == 3) {
                            // Degenerate quad (v0, v1, v2, v2) for Minecraft ENTITY_SOLID QUADS format
                            appendVert(quadBuf, p[1], pos, uvs, nrm);
                            appendVert(quadBuf, p[2], pos, uvs, nrm);
                            appendVert(quadBuf, p[3], pos, uvs, nrm);
                            appendVert(quadBuf, p[3], pos, uvs, nrm);
                        }
                    }
                }
            }
            float[] arr = new float[quadBuf.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = quadBuf.get(i);
            return new MeshPart(arr);
        }
    }

    private static void appendVert(List<Float> out, String tok, List<Float> pos, List<Float> uvs, List<Float> nrm) {
        String[] idx = tok.split("/");
        int vi = (Integer.parseInt(idx[0]) - 1) * 3;
        int ti = (idx.length > 1 && !idx[1].isEmpty()) ? (Integer.parseInt(idx[1]) - 1) * 2 : -1;
        int ni = (idx.length > 2 && !idx[2].isEmpty()) ? (Integer.parseInt(idx[2]) - 1) * 3 : -1;

        out.add(pos.get(vi));
        out.add(pos.get(vi + 1));
        out.add(pos.get(vi + 2));
        if (ti >= 0 && ti + 1 < uvs.size()) {
            out.add(uvs.get(ti));
            out.add(uvs.get(ti + 1));
        } else {
            out.add(0.5f);
            out.add(0.5f);
        }
        if (ni >= 0 && ni + 2 < nrm.size()) {
            out.add(nrm.get(ni));
            out.add(nrm.get(ni + 1));
            out.add(nrm.get(ni + 2));
        } else {
            out.add(0f);
            out.add(1f);
            out.add(0f);
        }
    }
}
