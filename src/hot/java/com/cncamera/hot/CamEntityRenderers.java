package com.cncamera.hot;

import com.cncamera.shell.CamBridge;
import com.cncamera.shell.PhotoFrameEntity;
import com.cncamera.shell.TripodEntity;
import net.minecraft.class_1799;
import net.minecraft.class_1921;
import net.minecraft.class_2338;
import net.minecraft.class_2350;
import net.minecraft.class_243;
import net.minecraft.class_2960;
import net.minecraft.class_310;
import net.minecraft.class_4587;
import net.minecraft.class_4588;
import net.minecraft.class_4597;
import net.minecraft.class_4608;
import net.minecraft.class_761;
import net.minecraft.class_811;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * Hot-reloadable 3D entity renderers for Carbon-Fiber Tripod (with mounted mirrorless camera)
 * and Resizable Multi-Block Wall Photo Frame (1x1..4x4, 4 styles, real synced photo texture).
 */
public final class CamEntityRenderers {
    private static final class_2960 TEX_TRIPOD = new class_2960(CamBridge.MOD_ID, "textures/entity/tripod.png");
    private static final class_2960[] FRAME_STYLES = {
            new class_2960(CamBridge.MOD_ID, "textures/entity/photo_frame_wood.png"),
            new class_2960(CamBridge.MOD_ID, "textures/entity/photo_frame_dark.png"),
            new class_2960(CamBridge.MOD_ID, "textures/entity/photo_frame_gold.png"),
            new class_2960(CamBridge.MOD_ID, "textures/entity/photo_frame_dark.png")
    };

    private CamEntityRenderers() {}

    public static void renderTripod(TripodEntity entity, float yaw, float tickDelta,
                                    class_4587 matrices, class_4597 consumers, int light) {
        if (light == 0) light = 0x00E00080;
        matrices.method_22903();
        if (!BlenderCameraMesh.renderTripod(matrices, consumers, light)) {
            class_2960 fallbackTex = BlenderCameraMesh.getSolidWhiteTex();
            class_4588 vc = consumers.getBuffer(class_1921.method_23572(fallbackTex != null ? fallbackTex : TEX_TRIPOD));
            for (int i = 0; i < 3; i++) {
                float angle = (float) Math.toRadians(i * 120.0 + entity.getCamYaw());
                float fx = (float) Math.sin(angle) * 0.34f;
                float fz = (float) Math.cos(angle) * 0.34f;
                drawSlantedStrut(matrices, vc, fx, 0.0f, fz, 0.0f, 1.04f, 0.0f, 0.028f, light);
            }
            drawBox(matrices, vc, -0.045f, 0.88f, -0.045f, 0.045f, 1.18f, 0.045f, light);
            drawBox(matrices, vc, -0.085f, 1.16f, -0.085f, 0.085f, 1.24f, 0.085f, light);
        }

        // Mounted 3D Mirrorless Camera oriented to exact (camYaw, camPitch) with live zooming lens barrel & body finish!
        class_1799 cam = entity.getCameraStack();
        if (!cam.method_7960()) {
            CameraSettings cs = PhotoMetadata.readCameraSettings(cam);
            matrices.method_22903();
            matrices.method_46416(0.0f, 1.36f, 0.0f);
            matrices.method_22907(new Quaternionf().rotationY((float) Math.toRadians(-entity.getCamYaw())));
            matrices.method_22907(new Quaternionf().rotationX((float) Math.toRadians(entity.getCamPitch())));
            matrices.method_22905(0.92f, 0.92f, 0.92f);
            renderMirrorlessCamera3D(matrices, consumers, light, cs.focalLengthMm, cs.bodyStyle);
            matrices.method_22909();
        }
        matrices.method_22909();
    }

    /**
     * Renders a museum-grade flagship 3D Mirrorless Camera (Sony A7R / Nikon Z8 / Leica SL3 silhouette)
     * with a 16-sided smooth cylindrical 3-stage telescopic zooming lens (10mm -> 200mm), ribbed rubber zoom ring,
     * sculpted 4-petal tulip lens hood, recessed multi-coated sapphire glass, slanted shutter grip, twin metallic dials,
     * 2-tier EVF pentaprism + hot shoe + eyecup, and rear articulating LCD screen!
     * 3 Body Finishes: 0 = 经典黑银, 1 = 复古银黑, 2 = 白钛限定.
     */
    public static void renderMirrorlessCamera3D(class_4587 matrices, class_4597 consumers, int light,
                                                float focalMm, int bodyStyle) {
        if (BlenderCameraMesh.render(matrices, consumers, light, focalMm, bodyStyle)) {
            return;
        }
        if (light == 0) light = 0x00E000A0;
        float zoomT = Math.max(0.0f, Math.min(1.0f, (focalMm - 6.0f) / 194.0f));

        // 3 flagship body finish palettes
        int bodyR, bodyG, bodyB, topR, topG, topB, gripR, gripG, gripB, ringR, ringG, ringB, metalR, metalG, metalB;
        if (bodyStyle == 1) { // 复古银黑 (Leica/Fuji Brushed Silver Top + Matte Black Leatherette + Crimson Accent)
            bodyR = 36; bodyG = 39; bodyB = 45;
            topR = 206; topG = 211; topB = 220;
            gripR = 28; gripG = 30; gripB = 36;
            ringR = 226; ringG = 58; ringB = 52;
            metalR = 198; metalG = 204; metalB = 214;
        } else if (bodyStyle == 2) { // 白钛限定 (Pearl Titanium White + Champagne Gold Trim)
            bodyR = 228; bodyG = 232; bodyB = 238;
            topR = 204; topG = 209; topB = 218;
            gripR = 180; gripG = 186; gripB = 196;
            ringR = 224; ringG = 182; ringB = 96;
            metalR = 216; metalG = 220; metalB = 228;
        } else { // 经典黑银 (Pro Matte Graphite + Brushed Gunmetal + Sony G-Master Orange Ring)
            bodyR = 38; bodyG = 42; bodyB = 49;
            topR = 64; topG = 69; topB = 78;
            gripR = 26; gripG = 29; gripB = 35;
            ringR = 238; ringG = 148; ringB = 38;
            metalR = 186; metalG = 192; metalB = 202;
        }

        class_2960 stickTex = BlenderCameraMesh.getSolidWhiteTex();
        class_4588 vc = consumers.getBuffer(class_1921.method_23572(stickTex != null ? stickTex : TEX_TRIPOD));
        class_4587.class_4665 entry = matrices.method_23760();
        Matrix4f m = entry.method_23761();
        Matrix3f n = entry.method_23762();

        // 1. Sculpted Main Chassis (+Z = lens front, -Z = rear EVF/LCD)
        drawBoxColored(matrices, vc, -0.205f, -0.100f, -0.092f, 0.205f, 0.072f, 0.082f, bodyR, bodyG, bodyB, light);
        // Brushed metallic top deck & bottom magnesium baseplate
        drawBoxColored(matrices, vc, -0.205f, 0.072f, -0.092f, 0.205f, 0.118f, 0.082f, topR, topG, topB, light);
        drawBoxColored(matrices, vc, -0.205f, -0.122f, -0.092f, 0.205f, -0.100f, 0.082f, topR, topG, topB, light);
        // Left & right brushed silver strap lugs
        drawBoxColored(matrices, vc, 0.205f, 0.025f, -0.025f, 0.228f, 0.068f, 0.022f, metalR, metalG, metalB, light);
        drawBoxColored(matrices, vc, -0.228f, 0.025f, -0.025f, -0.205f, 0.068f, 0.022f, metalR, metalG, metalB, light);

        // 2. Sculpted Ergonomic Right-Hand Grip + Slanted Shutter Deck + Front Dial + Shutter & REC Buttons
        drawBoxColored(matrices, vc, -0.222f, -0.120f, -0.045f, -0.118f, 0.082f, 0.132f, gripR, gripG, gripB, light);
        drawBoxColored(matrices, vc, -0.236f, -0.105f, -0.025f, -0.220f, 0.068f, 0.102f, gripR, gripG, gripB, light);
        // Front recessed command dial + brushed silver shutter collar + orange/red shutter button
        drawBoxColored(matrices, vc, -0.195f, 0.048f, 0.124f, -0.142f, 0.072f, 0.144f, 74, 80, 90, light);
        drawBoxColored(matrices, vc, -0.192f, 0.118f, 0.036f, -0.136f, 0.134f, 0.092f, metalR, metalG, metalB, light);
        drawBoxColored(matrices, vc, -0.180f, 0.134f, 0.048f, -0.148f, 0.152f, 0.080f, ringR, ringG, ringB, light);
        // Crimson video REC dot + top mini OLED status display
        drawBoxColored(matrices, vc, -0.122f, 0.118f, -0.012f, -0.096f, 0.132f, 0.014f, 224, 48, 48, light);
        drawBoxColored(matrices, vc, -0.175f, 0.116f, -0.076f, -0.095f, 0.123f, -0.022f, 18, 28, 36, 0x00F000F0);

        // 3. Sculpted 2-Tier EVF Pentaprism + Metallic Hot Shoe + Rubber Eyecup
        drawBoxColored(matrices, vc, -0.094f, 0.118f, -0.098f, 0.094f, 0.156f, 0.068f, topR, topG, topB, light);
        drawBoxColored(matrices, vc, -0.072f, 0.156f, -0.094f, 0.072f, 0.190f, 0.052f, topR, topG, topB, light);
        // Hot shoe rails + brass contacts
        drawBoxColored(matrices, vc, -0.046f, 0.190f, -0.046f, 0.046f, 0.204f, 0.034f, metalR, metalG, metalB, light);
        drawBoxColored(matrices, vc, -0.024f, 0.192f, -0.022f, 0.024f, 0.207f, 0.018f, 44, 48, 56, light);
        // Rear rubber EVF eyecup (-Z)
        drawBoxColored(matrices, vc, -0.054f, 0.124f, -0.124f, 0.054f, 0.180f, -0.094f, 24, 27, 32, light);

        // 4. Cylindrical Knurled Top Control Dials (Mode Dial + EV Dial)
        matrices.method_22903();
        matrices.method_46416(0.142f, 0.118f, -0.015f);
        class_4587.class_4665 dEntry = matrices.method_23760();
        drawCylinderSides(vc, dEntry.method_23761(), dEntry.method_23762(), 0, 1, 0, 1, 0, 0, 0, 0, 1, 0.0f, 0.034f, 0.042f, 0.040f, 52, 56, 65, light, false, true, 12);
        matrices.method_22909();

        matrices.method_22903();
        matrices.method_46416(-0.142f, 0.118f, -0.052f);
        class_4587.class_4665 d2Entry = matrices.method_23760();
        drawCylinderSides(vc, d2Entry.method_23761(), d2Entry.method_23762(), 0, 1, 0, 1, 0, 0, 0, 0, 1, 0.0f, 0.026f, 0.028f, 0.028f, 58, 63, 72, light, false, true, 12);
        matrices.method_22909();

        // 5. Rear Articulating LCD Monitor (-Z face, sleek bezel + subtle backlit live screen!)
        drawBoxColored(matrices, vc, -0.145f, -0.092f, -0.106f, 0.175f, 0.064f, -0.090f, 24, 27, 34, light);
        drawBoxColored(matrices, vc, -0.132f, -0.080f, -0.109f, 0.162f, 0.052f, -0.103f, 24, 42, 66, 0x00D000D0);
        // Tiny green AF reticle hint on rear screen
        drawBoxColored(matrices, vc, -0.004f, -0.022f, -0.111f, 0.034f, 0.002f, -0.107f, 68, 224, 140, 0x00F000F0);

        // 6. 16-Sided Silky-Round Pro S-Line / G-Master Telescopic Lens Barrel (extends 10mm -> 200mm!)
        float baseLen = 0.095f;
        float midExt = 0.030f + zoomT * 0.145f;
        float frontExt = 0.026f + zoomT * 0.135f;

        // Brushed Stainless Bayonet Flange
        drawCylinderSides(vc, m, n, 0, 0, 1, 1, 0, 0, 0, 1, 0, 0.082f, 0.106f, 0.108f, 0.103f, metalR, metalG, metalB, light, false, true, 16);
        // Signature Anodized Accent Ring (Orange / Red / Champagne Gold)
        drawCylinderSides(vc, m, n, 0, 0, 1, 1, 0, 0, 0, 1, 0, 0.106f, 0.124f, 0.102f, 0.102f, ringR, ringG, ringB, light, false, false, 16);
        // Rear Control Ring Barrel
        float z1 = 0.124f + baseLen;
        drawCylinderSides(vc, m, n, 0, 0, 1, 1, 0, 0, 0, 1, 0, 0.124f, z1, 0.098f, 0.096f, 40, 44, 52, light, false, true, 16);
        // Tactile Ribbed Rubber Zoom Grip Ring (raised matte groove band!)
        float zGrip0 = 0.136f;
        float zGrip1 = z1 - 0.014f;
        drawCylinderSides(vc, m, n, 0, 0, 1, 1, 0, 0, 0, 1, 0, zGrip0, zGrip1, 0.103f, 0.103f, 25, 28, 34, light, true, true, 16);
        // Telescoping Mid Barrel (satin anodized alloy + metallic trim ring)
        float z2 = z1 + midExt;
        drawCylinderSides(vc, m, n, 0, 0, 1, 1, 0, 0, 0, 1, 0, z1, z2, 0.084f, 0.082f, 58, 63, 73, light, false, true, 16);
        drawCylinderSides(vc, m, n, 0, 0, 1, 1, 0, 0, 0, 1, 0, z2 - 0.012f, z2, 0.086f, 0.086f, metalR, metalG, metalB, light, false, false, 16);
        // Telescoping Front Focus Barrel + Filter Rim
        float z3 = z2 + frontExt;
        drawCylinderSides(vc, m, n, 0, 0, 1, 1, 0, 0, 0, 1, 0, z2, z3, 0.074f, 0.079f, 36, 40, 48, light, false, true, 16);
        // Deep Recessed Multi-Coated Sapphire/Emerald Optical Glass Element + Glint
        drawCylinderSides(vc, m, n, 0, 0, 1, 1, 0, 0, 0, 1, 0, z3 - 0.008f, z3 + 0.002f, 0.064f, 0.062f, 22, 48, 88, 0x00D000D0, false, true, 16);
        drawCylinderSides(vc, m, n, 0, 0, 1, 1, 0, 0, 0, 1, 0, z3 - 0.004f, z3 + 0.005f, 0.044f, 0.040f, 36, 98, 148, 0x00F000F0, false, true, 16);
        drawCylinderSides(vc, m, n, 0, 0, 1, 1, 0, 0, 0, 1, 0, z3 + 0.001f, z3 + 0.007f, 0.018f, 0.016f, 10, 16, 28, light, false, true, 12);

        // 7. Sculpted 4-Petal Tulip Lens Hood extending cleanly at front of zooming barrel!
        float hoodR = 0.082f;
        float hoodT = 0.012f;
        drawBoxColored(matrices, vc, -0.058f, hoodR - hoodT, z3 - 0.008f, 0.058f, hoodR + 0.004f, z3 + 0.048f, 26, 29, 36, light);
        drawBoxColored(matrices, vc, -0.058f, -hoodR - 0.004f, z3 - 0.008f, 0.058f, -hoodR + hoodT, z3 + 0.048f, 26, 29, 36, light);
        drawBoxColored(matrices, vc, hoodR - hoodT, -0.042f, z3 - 0.008f, hoodR + 0.004f, 0.042f, z3 + 0.026f, 26, 29, 36, light);
        drawBoxColored(matrices, vc, -hoodR - 0.004f, -0.042f, z3 - 0.008f, -hoodR + hoodT, 0.042f, z3 + 0.026f, 26, 29, 36, light);
    }

    public static void renderPhotoFrame(PhotoFrameEntity entity, PhotoStorageManager storage,
                                        float yaw, float tickDelta,
                                        class_4587 matrices, class_4597 consumers, int light) {
        class_2350 facing = entity.getFacingDir();
        float fw = entity.getFrameWidth();
        float fh = entity.getFrameHeight();
        int style = entity.getFrameStyle(); // 0=wood, 1=dark, 2=gold, 3=frameless

        matrices.method_22903();
        // Rotate local +Z to match facing direction
        Quaternionf rot = new Quaternionf();
        if (facing == class_2350.field_11043) { // NORTH (-Z)
            rot.rotationY((float) Math.PI);
        } else if (facing == class_2350.field_11035) { // SOUTH (+Z)
            // identity
        } else if (facing == class_2350.field_11039) { // WEST (-X)
            rot.rotationY((float) (-Math.PI * 0.5));
        } else if (facing == class_2350.field_11034) { // EAST (+X)
            rot.rotationY((float) (Math.PI * 0.5));
        } else if (facing == class_2350.field_11036) { // UP (+Y)
            rot.rotationX((float) (-Math.PI * 0.5));
        } else if (facing == class_2350.field_11033) { // DOWN (-Y)
            rot.rotationX((float) (Math.PI * 0.5));
        }
        matrices.method_22907(rot);

        float hw = fw * 0.5f;
        float hh = fh * 0.5f;
        float border = (style == 3) ? 0.015f : 0.055f;
        float depth = (style == 3) ? 0.018f : 0.036f;

        if (light == 0) light = 0x00E00080; // Fallback light if frame clips into leaves/vines

        // 1. Frame Backing & Moldings (RenderLayer.getEntitySolid matches PaintingEntityRenderer)
        class_4588 frameVc = consumers.getBuffer(class_1921.method_23572(FRAME_STYLES[Math.max(0, Math.min(3, style))]));
        drawBox(matrices, frameVc, -hw, -hh, -0.01f, hw, hh, depth * 0.45f, light);
        if (style != 3) {
            // 4 raised bezel bars
            drawBox(matrices, frameVc, -hw, hh - border, 0.0f, hw, hh, depth, light);
            drawBox(matrices, frameVc, -hw, -hh, 0.0f, hw, -hh + border, depth, light);
            drawBox(matrices, frameVc, -hw, -hh + border, 0.0f, -hw + border, hh - border, depth, light);
            drawBox(matrices, frameVc, hw - border, -hh + border, 0.0f, hw, hh - border, depth, light);
        }

        // 2. Front Photo Canvas Quad (slightly proud of backing to prevent Z-fighting)
        class_2960 photoTex = storage.getPlaceholderTexture();
        float photoAspect = 1.5f;
        class_1799 photoStack = entity.getPhotoStack();
        PhotoMetadata meta = PhotoMetadata.readFromPhotograph(photoStack);
        if (meta != null && meta.photoId != null && !meta.photoId.isBlank()) {
            PhotoStorageManager.ClientPhotoTex entry = storage.getOrRequestClientTexture(meta.photoId);
            if (entry != null) {
                photoTex = entry.id;
                if (entry.width > 0 && entry.height > 0) {
                    photoAspect = entry.width / (float) entry.height;
                }
            }
        }

        float phZ = depth * 0.48f + 0.004f;
        float x0 = -hw + border, x1 = hw - border;
        float y0 = -hh + border, y1 = hh - border;
        int rotQ = entity.getRotationQuarter(); // 0=0°, 1=90° CW, 2=180°, 3=270°
        boolean rotated90 = (rotQ == 1 || rotQ == 3);
        float effPhotoAspect = rotated90 ? (1.0f / Math.max(0.1f, photoAspect)) : photoAspect;

        // Center-crop UV so photos never stretch in square/portrait/landscape frames
        float canvasAspect = Math.max(0.1f, (x1 - x0) / Math.max(0.1f, y1 - y0));
        float u0 = 0f, u1 = 1f, v0 = 0f, v1 = 1f;
        if (effPhotoAspect > canvasAspect * 1.02f) {
            float keep = canvasAspect / effPhotoAspect;
            if (rotated90) {
                v0 = (1f - keep) * 0.5f;
                v1 = 1f - v0;
            } else {
                u0 = (1f - keep) * 0.5f;
                u1 = 1f - u0;
            }
        } else if (effPhotoAspect < canvasAspect * 0.98f) {
            float keep = effPhotoAspect / canvasAspect;
            if (rotated90) {
                u0 = (1f - keep) * 0.5f;
                u1 = 1f - u0;
            } else {
                v0 = (1f - keep) * 0.5f;
                v1 = 1f - v0;
            }
        }

        // Rotate the 4 UV corners cleanly by rotQ * 90° (supports portrait wall frames!)
        float[] uu = {u0, u0, u1, u1};
        float[] vv = {v0, v1, v1, v0};
        int c0 = (0 + rotQ) & 3;
        int c1 = (1 + rotQ) & 3;
        int c2 = (2 + rotQ) & 3;
        int c3 = (3 + rotQ) & 3;

        int canvasLight = entity.isGalleryGlow() ? 0x00F000F0 : light;
        class_4588 photoVc = consumers.getBuffer(class_1921.method_23572(photoTex));
        class_4587.class_4665 entry = matrices.method_23760();
        Matrix4f posMat = entry.method_23761();
        Matrix3f normMat = entry.method_23762();

        putVert(photoVc, posMat, normMat, x0, y1, phZ, uu[c0], vv[c0], 0f, 0f, 1f, canvasLight);
        putVert(photoVc, posMat, normMat, x0, y0, phZ, uu[c1], vv[c1], 0f, 0f, 1f, canvasLight);
        putVert(photoVc, posMat, normMat, x1, y0, phZ, uu[c2], vv[c2], 0f, 0f, 1f, canvasLight);
        putVert(photoVc, posMat, normMat, x1, y1, phZ, uu[c3], vv[c3], 0f, 0f, 1f, canvasLight);

        matrices.method_22909();
    }

    /**
     * Renders a sleek 3D telescopic carbon-fiber selfie stick connecting the player's holding fist
     * directly to the underside mount of the selfie camera lens (zero floating air gap!).
     */
    public static void renderSelfieStick(class_4587 matrices, class_4597 consumers,
                                         net.minecraft.class_1920 world,
                                         class_243 cameraWorldPos,
                                         class_243 gripWorldPos,
                                         class_243 mountWorldPos) {
        if (matrices == null || consumers == null || gripWorldPos == null || mountWorldPos == null) return;
        double dx = mountWorldPos.field_1352 - gripWorldPos.field_1352;
        double dy = mountWorldPos.field_1351 - gripWorldPos.field_1351;
        double dz = mountWorldPos.field_1350 - gripWorldPos.field_1350;
        double totalLen = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (totalLen < 0.08) return;

        double ux = dx / totalLen, uy = dy / totalLen, uz = dz / totalLen;
        // Build right-handed orthonormal basis (sideA x sideB = +u)
        double rx = (Math.abs(uy) < 0.92) ? 0.0 : 1.0;
        double ry = (Math.abs(uy) < 0.92) ? 1.0 : 0.0;
        double rz = 0.0;
        // sideA = normalize(ref x u)
        double ax = ry * uz - rz * uy;
        double ay = rz * ux - rx * uz;
        double az = rx * uy - ry * ux;
        double alen = Math.max(1e-6, Math.sqrt(ax * ax + ay * ay + az * az));
        ax /= alen; ay /= alen; az /= alen;
        // sideB = u x sideA  => sideA x sideB = +u
        double bx = uy * az - uz * ay;
        double by = uz * ax - ux * az;
        double bz = ux * ay - uy * ax;

        int light = 0x00E000A0;
        if (world != null) {
            class_2338 midPos = class_2338.method_49637(
                    (gripWorldPos.field_1352 + mountWorldPos.field_1352) * 0.5,
                    (gripWorldPos.field_1351 + mountWorldPos.field_1351) * 0.5,
                    (gripWorldPos.field_1350 + mountWorldPos.field_1350) * 0.5
            );
            int sampled = class_761.method_23794(world, midPos);
            if (sampled != 0) light = sampled;
        }

        matrices.method_22903();
        matrices.method_22904(
                gripWorldPos.field_1352 - cameraWorldPos.field_1352,
                gripWorldPos.field_1351 - cameraWorldPos.field_1351,
                gripWorldPos.field_1350 - cameraWorldPos.field_1350
        );

        class_2960 stickTex = BlenderCameraMesh.getSolidWhiteTex();
        class_4588 vc = consumers.getBuffer(class_1921.method_23572(stickTex != null ? stickTex : TEX_TRIPOD));
        class_4587.class_4665 entry = matrices.method_23760();
        Matrix4f m = entry.method_23761();
        Matrix3f n = entry.method_23762();

        float len = (float) totalLen;
        float gripEnd = Math.min(0.085f, len * 0.35f);
        float ringEnd = Math.min(gripEnd + 0.022f, len * 0.45f);
        float mountStart = Math.max(ringEnd + 0.03f, len - 0.035f);
        float span = Math.max(0.02f, mountStart - ringEnd);
        float mid1 = ringEnd + span * 0.38f;
        float mid2 = ringEnd + span * 0.72f;

        // 1. Brushed titanium bottom end-cap (-0.11 .. -0.09)
        drawCylinder(vc, m, n, ux, uy, uz, ax, ay, az, bx, by, bz, -0.115f, -0.092f, 0.027f, 0.030f, 185, 192, 202, light, true, false);
        // 2. Ergonomic matte-black rubber grip handle passing right through player's fist (-0.092 .. gripEnd)
        drawCylinder(vc, m, n, ux, uy, uz, ax, ay, az, bx, by, bz, -0.092f, gripEnd, 0.031f, 0.031f, 44, 48, 56, light, false, false);
        // 3. Signature mirrorless orange-gold anodized collar ring
        drawCylinder(vc, m, n, ux, uy, uz, ax, ay, az, bx, by, bz, gripEnd, ringEnd, 0.033f, 0.031f, 236, 152, 44, light, false, true);
        // 4. Telescoping carbon-fiber section 1 (thickest)
        drawCylinder(vc, m, n, ux, uy, uz, ax, ay, az, bx, by, bz, ringEnd, mid1, 0.021f, 0.021f, 76, 82, 92, light, false, false);
        // 5. Machined silver locking collar #1
        drawCylinder(vc, m, n, ux, uy, uz, ax, ay, az, bx, by, bz, mid1 - 0.010f, mid1 + 0.014f, 0.0245f, 0.0235f, 178, 185, 196, light, false, true);
        // 6. Telescoping satin alloy section 2
        drawCylinder(vc, m, n, ux, uy, uz, ax, ay, az, bx, by, bz, mid1 + 0.014f, mid2, 0.0165f, 0.0165f, 122, 128, 138, light, false, false);
        // 7. Machined silver locking collar #2
        drawCylinder(vc, m, n, ux, uy, uz, ax, ay, az, bx, by, bz, mid2 - 0.008f, mid2 + 0.012f, 0.0195f, 0.0185f, 178, 185, 196, light, false, true);
        // 8. Upper extension carbon tube reaching straight into camera mount
        drawCylinder(vc, m, n, ux, uy, uz, ax, ay, az, bx, by, bz, mid2 + 0.012f, mountStart, 0.013f, 0.013f, 94, 100, 110, light, false, false);
        // 9. Compact ball-head clamp under the camera lens
        drawCylinder(vc, m, n, ux, uy, uz, ax, ay, az, bx, by, bz, mountStart, len + 0.025f, 0.023f, 0.026f, 50, 54, 62, light, true, true);

        matrices.method_22909();
    }

    private static void drawCylinder(class_4588 vc, Matrix4f m, Matrix3f n,
                                     double ux, double uy, double uz,
                                     double ax, double ay, double az,
                                     double bx, double by, double bz,
                                     float t0, float t1, float r0, float r1,
                                     int cr, int cg, int cb, int light,
                                     boolean capStart, boolean capEnd) {
        drawCylinderSides(vc, m, n, ux, uy, uz, ax, ay, az, bx, by, bz, t0, t1, r0, r1, cr, cg, cb, light, capStart, capEnd, 8);
    }

    private static void drawCylinderSides(class_4588 vc, Matrix4f m, Matrix3f n,
                                          double ux, double uy, double uz,
                                          double ax, double ay, double az,
                                          double bx, double by, double bz,
                                          float t0, float t1, float r0, float r1,
                                          int cr, int cg, int cb, int light,
                                          boolean capStart, boolean capEnd, int sides) {
        if (t1 <= t0 + 0.001f) return;
        float[] cx = new float[sides], cy = new float[sides], cz = new float[sides];
        for (int i = 0; i < sides; i++) {
            double ang = (Math.PI * 2.0 * i) / sides;
            double c = Math.cos(ang), s = Math.sin(ang);
            cx[i] = (float) (c * ax + s * bx);
            cy[i] = (float) (c * ay + s * by);
            cz[i] = (float) (c * az + s * bz);
        }
        float p0x = (float) (ux * t0), p0y = (float) (uy * t0), p0z = (float) (uz * t0);
        float p1x = (float) (ux * t1), p1y = (float) (uy * t1), p1z = (float) (uz * t1);

        for (int i = 0; i < sides; i++) {
            int j = (i + 1) % sides;
            float u0 = i / (float) sides;
            float u1 = (i + 1) / (float) sides;
            // Outward CCW: p00 -> p10 -> p11 -> p01
            putVertColored(vc, m, n, p0x + cx[i] * r0, p0y + cy[i] * r0, p0z + cz[i] * r0, u0, 0f, cx[i], cy[i], cz[i], cr, cg, cb, light);
            putVertColored(vc, m, n, p0x + cx[j] * r0, p0y + cy[j] * r0, p0z + cz[j] * r0, u1, 0f, cx[j], cy[j], cz[j], cr, cg, cb, light);
            putVertColored(vc, m, n, p1x + cx[j] * r1, p1y + cy[j] * r1, p1z + cz[j] * r1, u1, 1f, cx[j], cy[j], cz[j], cr, cg, cb, light);
            putVertColored(vc, m, n, p1x + cx[i] * r1, p1y + cy[i] * r1, p1z + cz[i] * r1, u0, 1f, cx[i], cy[i], cz[i], cr, cg, cb, light);
        }

        if (capStart) {
            float nux = (float) -ux, nuy = (float) -uy, nuz = (float) -uz;
            for (int i = 0; i < sides; i += 2) {
                int i1 = (i + 1) % sides;
                int i2 = (i + 2) % sides;
                putVertColored(vc, m, n, p0x, p0y, p0z, 0.5f, 0.5f, nux, nuy, nuz, cr, cg, cb, light);
                putVertColored(vc, m, n, p0x + cx[i2] * r0, p0y + cy[i2] * r0, p0z + cz[i2] * r0, 1f, 0f, nux, nuy, nuz, cr, cg, cb, light);
                putVertColored(vc, m, n, p0x + cx[i1] * r0, p0y + cy[i1] * r0, p0z + cz[i1] * r0, 1f, 1f, nux, nuy, nuz, cr, cg, cb, light);
                putVertColored(vc, m, n, p0x + cx[i] * r0, p0y + cy[i] * r0, p0z + cz[i] * r0, 0f, 1f, nux, nuy, nuz, cr, cg, cb, light);
            }
        }
        if (capEnd) {
            float pux = (float) ux, puy = (float) uy, puz = (float) uz;
            for (int i = 0; i < sides; i += 2) {
                int i1 = (i + 1) % sides;
                int i2 = (i + 2) % sides;
                putVertColored(vc, m, n, p1x, p1y, p1z, 0.5f, 0.5f, pux, puy, puz, cr, cg, cb, light);
                putVertColored(vc, m, n, p1x + cx[i] * r1, p1y + cy[i] * r1, p1z + cz[i] * r1, 0f, 1f, pux, puy, puz, cr, cg, cb, light);
                putVertColored(vc, m, n, p1x + cx[i1] * r1, p1y + cy[i1] * r1, p1z + cz[i1] * r1, 1f, 1f, pux, puy, puz, cr, cg, cb, light);
                putVertColored(vc, m, n, p1x + cx[i2] * r1, p1y + cy[i2] * r1, p1z + cz[i2] * r1, 1f, 0f, pux, puy, puz, cr, cg, cb, light);
            }
        }
    }

    private static void putVertColored(class_4588 vc, Matrix4f m, Matrix3f n,
                                       float x, float y, float z, float u, float v,
                                       float nx, float ny, float nz,
                                       int r, int g, int b, int light) {
        vc.method_22918(m, x, y, z)
          .method_1336(r, g, b, 255)
          .method_22913(u, v)
          .method_22922(class_4608.field_21444)
          .method_22916(light)
          .method_23763(n, nx, ny, nz)
          .method_1344();
    }

    private static void drawSlantedStrut(class_4587 matrices, class_4588 vc,
                                         float x0, float y0, float z0,
                                         float x1, float y1, float z1,
                                         float r, int light) {
        int segs = 6;
        for (int i = 0; i < segs; i++) {
            float t0 = i / (float) segs;
            float t1 = (i + 1) / (float) segs;
            float mx = (x0 + (x1 - x0) * ((t0 + t1) * 0.5f));
            float my0 = y0 + (y1 - y0) * t0;
            float my1 = y0 + (y1 - y0) * t1;
            float mz = (z0 + (z1 - z0) * ((t0 + t1) * 0.5f));
            drawBox(matrices, vc, mx - r, my0, mz - r, mx + r, my1, mz + r, light);
        }
    }

    private static void drawBox(class_4587 matrices, class_4588 vc,
                                float x0, float y0, float z0,
                                float x1, float y1, float z1, int light) {
        drawBoxColored(matrices, vc, x0, y0, z0, x1, y1, z1, 255, 255, 255, light);
    }

    private static void drawBoxColored(class_4587 matrices, class_4588 vc,
                                       float x0, float y0, float z0,
                                       float x1, float y1, float z1,
                                       int r, int g, int b, int light) {
        class_4587.class_4665 entry = matrices.method_23760();
        Matrix4f m = entry.method_23761();
        Matrix3f n = entry.method_23762();
        // Front (+Z)
        putVertColored(vc, m, n, x0, y1, z1, 0, 0, 0, 0, 1, r, g, b, light);
        putVertColored(vc, m, n, x0, y0, z1, 0, 1, 0, 0, 1, r, g, b, light);
        putVertColored(vc, m, n, x1, y0, z1, 1, 1, 0, 0, 1, r, g, b, light);
        putVertColored(vc, m, n, x1, y1, z1, 1, 0, 0, 0, 1, r, g, b, light);
        // Back (-Z)
        putVertColored(vc, m, n, x1, y1, z0, 0, 0, 0, 0, -1, r, g, b, light);
        putVertColored(vc, m, n, x1, y0, z0, 0, 1, 0, 0, -1, r, g, b, light);
        putVertColored(vc, m, n, x0, y0, z0, 1, 1, 0, 0, -1, r, g, b, light);
        putVertColored(vc, m, n, x0, y1, z0, 1, 0, 0, 0, -1, r, g, b, light);
        // Left (-X)
        putVertColored(vc, m, n, x0, y1, z0, 0, 0, -1, 0, 0, r, g, b, light);
        putVertColored(vc, m, n, x0, y0, z0, 0, 1, -1, 0, 0, r, g, b, light);
        putVertColored(vc, m, n, x0, y0, z1, 1, 1, -1, 0, 0, r, g, b, light);
        putVertColored(vc, m, n, x0, y1, z1, 1, 0, -1, 0, 0, r, g, b, light);
        // Right (+X)
        putVertColored(vc, m, n, x1, y1, z1, 0, 0, 1, 0, 0, r, g, b, light);
        putVertColored(vc, m, n, x1, y0, z1, 0, 1, 1, 0, 0, r, g, b, light);
        putVertColored(vc, m, n, x1, y0, z0, 1, 1, 1, 0, 0, r, g, b, light);
        putVertColored(vc, m, n, x1, y1, z0, 1, 0, 1, 0, 0, r, g, b, light);
        // Top (+Y)
        putVertColored(vc, m, n, x0, y1, z0, 0, 0, 0, 1, 0, r, g, b, light);
        putVertColored(vc, m, n, x0, y1, z1, 0, 1, 0, 1, 0, r, g, b, light);
        putVertColored(vc, m, n, x1, y1, z1, 1, 1, 0, 1, 0, r, g, b, light);
        putVertColored(vc, m, n, x1, y1, z0, 1, 0, 0, 1, 0, r, g, b, light);
        // Bottom (-Y)
        putVertColored(vc, m, n, x0, y0, z1, 0, 0, 0, -1, 0, r, g, b, light);
        putVertColored(vc, m, n, x0, y0, z0, 0, 1, 0, -1, 0, r, g, b, light);
        putVertColored(vc, m, n, x1, y0, z0, 1, 1, 0, -1, 0, r, g, b, light);
        putVertColored(vc, m, n, x1, y0, z1, 1, 0, 0, -1, 0, r, g, b, light);
    }

    private static void putVert(class_4588 vc, Matrix4f m, Matrix3f n,
                                float x, float y, float z, float u, float v,
                                float nx, float ny, float nz, int light) {
        vc.method_22918(m, x, y, z)
          .method_1336(255, 255, 255, 255)
          .method_22913(u, v)
          .method_22922(class_4608.field_21444) // overlay(DEFAULT_UV)
          .method_22916(light)                 // light(packedLight)
          .method_23763(n, nx, ny, nz)         // normal(normalMatrix, nx, ny, nz)
          .method_1344();
    }
}
