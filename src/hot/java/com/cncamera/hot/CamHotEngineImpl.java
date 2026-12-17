package com.cncamera.hot;

import com.cncamera.hot.ui.CamConfigScreen;
import com.cncamera.hot.ui.CamUiKit;
import com.cncamera.hot.ui.InCameraGalleryScreen;
import com.cncamera.hot.ui.PhotoAlbumScreen;
import com.cncamera.hot.ui.PhotoViewerScreen;
import com.cncamera.hot.ui.ViewfinderDialScreen;
import com.cncamera.hot.ui.ViewfinderHudRenderer;
import com.cncamera.shell.CamBridge;
import com.cncamera.shell.CamCameraAccess;
import com.cncamera.shell.CamHotEngine;
import com.cncamera.shell.PhotoAlbumBlock;
import com.cncamera.shell.PhotoAlbumBlockEntity;
import com.cncamera.shell.PhotoAlbumEntity;
import com.cncamera.shell.PhotoFrameEntity;
import com.cncamera.shell.TripodEntity;
import com.cncamera.shell.CnHubCompat;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.class_1268;
import net.minecraft.class_1269;
import net.minecraft.class_1271;
import net.minecraft.class_1282;
import net.minecraft.class_1297;
import net.minecraft.class_1306;
import net.minecraft.class_1309;
import net.minecraft.class_1542;
import net.minecraft.class_1657;
import net.minecraft.class_1661;
import net.minecraft.class_1792;
import net.minecraft.class_1799;
import net.minecraft.class_1802;
import net.minecraft.class_1836;
import net.minecraft.class_1838;
import net.minecraft.class_1937;
import net.minecraft.class_2248;
import net.minecraft.class_2338;
import net.minecraft.class_2350;
import net.minecraft.class_239;
import net.minecraft.class_243;
import net.minecraft.class_2540;
import net.minecraft.class_2561;
import net.minecraft.class_2680;
import net.minecraft.class_2960;
import net.minecraft.class_310;
import net.minecraft.class_3218;
import net.minecraft.class_3222;
import net.minecraft.class_332;
import net.minecraft.class_3419;
import net.minecraft.class_3959;
import net.minecraft.class_3965;
import net.minecraft.class_4184;
import net.minecraft.class_437;
import net.minecraft.class_4587;
import net.minecraft.class_4597;
import net.minecraft.class_5498;
import net.minecraft.class_572;
import net.minecraft.class_6089;
import net.minecraft.class_7923;
import net.minecraft.class_811;
import net.minecraft.server.MinecraftServer;
import org.joml.Quaternionf;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hot-reloadable core engine for CIEN Camera ("CIEN 相机").
 */
public final class CamHotEngineImpl implements CamHotEngine {
    private static final int[][] FRAME_SIZES = {
            {1, 1}, {2, 1}, {2, 2}, {3, 2}, {4, 3}, {1, 2}
    };
    private static final String[] FRAME_STYLE_NAMES = {"原木画框", "黑胡桃画框", "黑金画框", "极简无框"};

    private final CamConfig config;
    private final PhotoStorageManager storage = new PhotoStorageManager();
    private final CameraPostProcessor postProcessor = new CameraPostProcessor();
    private final ViewfinderHudRenderer hudRenderer = new ViewfinderHudRenderer();

    // Server & client synced remote camera states (pose + live selfie stick distance + focal length + body finish!)
    private static final class RemoteCamState {
        int pose = CamBridge.POSE_NONE;
        float selfieDist = 1.05f;
        float focalMm = 35.0f;
        int bodyStyle = 0;
    }
    private final List<TempFlashLight> activeFlashLights = new ArrayList<>();
    private final Map<UUID, Integer> playerPoseModes = new ConcurrentHashMap<>();
    private final Map<UUID, RemoteCamState> remoteCamStates = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> playerBoundTripodEntityId = new ConcurrentHashMap<>();
    private final IdentityHashMap<Object, Float> localPartAlphas = new IdentityHashMap<>();

    // Client-side viewfinder, perspective lock & sequential multi-stage animation state
    private static final int ANIM_IDLE = 0;
    private static final int ANIM_RAISING = 1;           // Stage 1: Raise camera from hand -> LCD powers on -> push into forward EVF
    private static final int ANIM_SWIVEL_TO_SELFIE = 2;  // Stage 2: Smooth 180° swivel forward -> selfie (after raise or on toggle)
    private static final int ANIM_ACTIVE = 3;            // Steady viewfinder (forward or selfie)
    private static final int ANIM_SWIVEL_TO_FORWARD = 4; // Manual toggle selfie -> forward
    private static final int ANIM_CLOSING_SWIVEL = 5;    // Selfie close Stage 1: Swivel 180° back to forward first
    private static final int ANIM_LOWERING = 6;          // Close Stage 2 (or direct forward close): Exit EVF -> LCD off -> lower to hand

    private boolean viewfinderActive = false;
    private int animStage = ANIM_IDLE;
    private float evfRaiseProgress = 0.0f;  // 0.0 (resting in hand) -> 1.0 (full-screen EVF)
    private long viewfinderEnteredMs = 0L;
    private float selfieBlend = 0.0f;       // 0.0 (forward EVF) <-> 1.0 (180° swiveled selfie stick)
    private boolean lcdPowerBeepPlayed = false;
    private boolean shellHandTransformSeen = false;
    private double lastOriginalFovDeg = 70.0;
    private float smoothFocalMm = 35.0f;
    private float smoothRollDeg = 0.0f;
    private float smoothLookYaw = 0.0f;
    private float smoothLookPitch = 0.0f;
    private boolean smoothLookInitialized = false;
    private long lastTransitionNs = 0L;
    private class_5498 savedPerspective = null;
    private int activeTripodEntityId = -1; // >= 0 when viewing through a placed TripodEntity
    private int pendingRemoteShootTripodId = -1; // >= 0 to snapshot player POV first before seamless remote capture
    private int remoteShootTripodId = -1;  // >= 0 during brief 2-frame remote tripod capture
    private int remoteShootWarmupFrames = 0;
    private boolean remoteShootHasMask = false;
    private CameraSettings activeSettings = new CameraSettings();
    private float measuredFocusDist = 12.0f;
    private long shutterFlashUntilMs = 0L;
    private long opticalFlashBoostUntilMs = 0L;
    private long flashCaptureReadyAtMs = 0L;
    private boolean pendingInstantCapture = false;
    private boolean pendingLongExposureStart = false;
    private boolean pendingDenoiseStart = false;
    private long countdownEndMs = 0L;
    private int countdownTripodEntityId = -1;
    private int lastCountdownSecSpoken = -1;
    private PhotoMetadata lastToastMeta = null;
    private long lastToastUntilMs = 0L;
    private int tripodAngleSyncTicker = 0;
    private long lastViewfinderToggleMs = 0L;
    private long lastDialSoundMs = 0L;
    private long lastZoomSoundMs = 0L;

    // Realistic Handheld Camera Physics Simulator (Breathing + Walk/Sprint Step Bob + Landing Spring + Turn Inertia)
    private long lastPhysicsNs = 0L;
    private float breathTime = 0.0f;
    private float walkPhase = 0.0f;
    private float smoothSpeed = 0.0f;
    private float smoothSprint = 0.0f;
    private boolean prevOnGround = true;
    private float prevVelY = 0.0f;
    private float landSpringPos = 0.0f;
    private float landSpringVel = 0.0f;
    private float prevPlayerYaw = 0.0f;
    private float prevPlayerPitch = 0.0f;
    private boolean hasPrevYaw = false;
    private float handheldBreathEnv = 0.0f;
    private boolean lastShakeFromMove = false;
    private float turnRollSpring = 0.0f;
    private float shutterKickSpring = 0.0f;
    private float liveShakePosX = 0.0f;
    private float liveShakePosY = 0.0f;
    private float liveShakePosZ = 0.0f;
    private float liveShakeYawDeg = 0.0f;
    private float liveShakePitchDeg = 0.0f;
    private float liveShakeRollDeg = 0.0f;
    private float liveActiveTotalRollDeg = 0.0f;
    private long lastFramingInputNs = 0L;
    private boolean framingDirty = false;
    private boolean resetKeyWasDown = false;
    private boolean cleanKeyWasDown = false;
    private String cleanModeNoticeText = null;
    private long cleanModeNoticeUntilMs = 0L;

    // Unified per-frame Selfie Stick + Head Look-At-Lens Kinematics (shared across Camera, BipedPose & 3D Selfie Stick)
    private volatile boolean hotUnloaded = false;
    private boolean worldRenderHookRegistered = false;
    private volatile boolean selfieKinematicsValid = false;
    private class_243 selfieGripPos = null;
    private class_243 selfieMountPos = null;
    private class_243 selfieShoulderBase = null;
    private float selfieBodyYawDeg = 0.0f;
    private float selfieArmPitchRad = 0.0f;
    private float selfieArmYawRad = 0.0f;
    private float selfieHeadPitchRad = 0.0f;
    private float selfieHeadYawRad = 0.0f;
    private float lastSelfieCameraYawDeg = 0.0f;
    // Live Selfie Eye-AF tracking (exact 3D distance + screen-space projected eye coords!)
    private float selfieEyeAfDist = -1.0f;
    private float selfieEyeScreenX = 0.5f;
    private float selfieEyeScreenY = 0.5f;
    private boolean selfieEyeVisible = false;

    private static final class TempFlashLight {
        final class_3218 world;
        final class_2338 pos;
        final class_2680 previousState;
        int ticksRemaining;

        TempFlashLight(class_3218 world, class_2338 pos, class_2680 previousState, int ticksRemaining) {
            this.world = world;
            this.pos = pos;
            this.previousState = previousState;
            this.ticksRemaining = ticksRemaining;
        }
    }

    public CamHotEngineImpl() {
        this.config = CamConfig.load();
    }

    public CamConfig getConfig() {
        return config;
    }

    @Override
    public void onHotLoaded(String reason) {
        hotUnloaded = false;
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
            if (!worldRenderHookRegistered) {
                worldRenderHookRegistered = true;
                WorldRenderEvents.AFTER_ENTITIES.register(this::onAfterEntitiesWorldRender);
            }
            if (reason != null && !reason.startsWith("shell-")) {
                reloadTexturesFromDisk();
            } else {
                HotCameraSoundPlayer.reloadFromDisk();
            }
        }
    }

    private void onAfterEntitiesWorldRender(WorldRenderContext ctx) {
        if (hotUnloaded) return;
        if (ctx == null || ctx.camera() == null || ctx.matrixStack() == null || ctx.consumers() == null || ctx.world() == null) return;
        class_310 mc = class_310.method_1551();
        class_243 camWorldPos = ctx.camera().method_19326();

        // 1. Local player's 3D Telescopic Carbon-Fiber Selfie Stick (visible whenever swiveled into Selfie Mode!)
        if (viewfinderActive && activeTripodEntityId < 0 && selfieBlend > 0.25f && selfieKinematicsValid
                && selfieGripPos != null && selfieMountPos != null) {
            CamEntityRenderers.renderSelfieStick(
                    ctx.matrixStack(), ctx.consumers(), ctx.world(),
                    camWorldPos, selfieGripPos, selfieMountPos
            );
        }

        // 2. Multiplayer Remote Players' 3D Telescopic Selfie Stick + Mounted Zooming Mirrorless Camera at the Tip!
        float td = ctx.tickDelta();
        for (class_1657 other : ctx.world().method_18456()) {
            if (other == null || (mc != null && other == mc.field_1724)) continue;
            RemoteCamState st = remoteCamStates.get(other.method_5667());
            if (st == null || st.pose != CamBridge.POSE_SELFIE) continue;
            renderRemotePlayerSelfieRig(ctx, other, st, td, camWorldPos);
        }
    }

    private void renderRemotePlayerSelfieRig(WorldRenderContext ctx, class_1657 p, RemoteCamState st,
                                             float tickDelta, class_243 viewerCamPos) {
        class_243 eye = p.method_5836(tickDelta);
        boolean leftHand = isCameraHeldInLeftArm(p);
        double handSign = leftHand ? -1.0 : 1.0;

        float bodyYaw = lerpAngleDeg(tickDelta, p.field_6220, p.field_6283);
        float headYaw = p.method_5705(tickDelta);
        float headPitch = p.method_5695(tickDelta);
        float relYaw = clampFloat(wrapDeg(headYaw - bodyYaw), -68.0f, 68.0f);
        float clampedPitch = clampFloat(headPitch, -78.0f, 68.0f);

        double bodyRad = Math.toRadians(bodyYaw);
        double rightX = -Math.cos(bodyRad);
        double rightZ = -Math.sin(bodyRad);
        class_243 shoulder = new class_243(
                eye.field_1352 + rightX * (0.335 * handSign),
                eye.field_1351 - 0.33,
                eye.field_1350 + rightZ * (0.335 * handSign)
        );

        float armPitchDeg = clampFloat(clampedPitch + 10.0f, -76.0f, 72.0f);
        double armYawRad = Math.toRadians(bodyYaw + relYaw);
        double armPitchRad = Math.toRadians(armPitchDeg);
        class_243 armUnit = new class_243(
                -Math.sin(armYawRad) * Math.cos(armPitchRad),
                -Math.sin(armPitchRad),
                Math.cos(armYawRad) * Math.cos(armPitchRad)
        );
        class_243 rGrip = shoulder.method_1019(armUnit.method_1021(0.56));

        double stickPitchRad = Math.toRadians(clampedPitch);
        class_243 stickDir = new class_243(
                -Math.sin(armYawRad) * Math.cos(stickPitchRad),
                -Math.sin(stickPitchRad),
                Math.cos(armYawRad) * Math.cos(stickPitchRad)
        );
        double dist = Math.max(1.05, Math.min(2.8, st.selfieDist));
        class_243 tipPos = shoulder.method_1019(stickDir.method_1021(dist)).method_1031(0.0, 0.14 * Math.cos(stickPitchRad), 0.0);
        class_243 mountPos = tipPos.method_1031(0.0, -0.09, 0.0);

        // 1. Render telescopic carbon-fiber selfie stick from their fist to the camera mount!
        CamEntityRenderers.renderSelfieStick(ctx.matrixStack(), ctx.consumers(), ctx.world(), viewerCamPos, rGrip, mountPos);

        // 2. Render their 3D Flagship Mirrorless Camera mounted at the tip facing back toward their face!
        double dx = eye.field_1352 - tipPos.field_1352;
        double dy = (eye.field_1351 - 0.06) - tipPos.field_1351;
        double dz = eye.field_1350 - tipPos.field_1350;
        double horiz = Math.max(1e-4, Math.hypot(dx, dz));
        float camYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float camPitch = (float) Math.toDegrees(-Math.atan2(dy, horiz));

        int light = 0x00E000A0;
        class_2338 bpos = class_2338.method_49637(tipPos.field_1352, tipPos.field_1351, tipPos.field_1350);
        int sampled = net.minecraft.class_761.method_23794(ctx.world(), bpos);
        if (sampled != 0) light = sampled;

        class_4587 ms = ctx.matrixStack();
        ms.method_22903();
        ms.method_22904(
                tipPos.field_1352 - viewerCamPos.field_1352,
                tipPos.field_1351 - viewerCamPos.field_1351,
                tipPos.field_1350 - viewerCamPos.field_1350
        );
        ms.method_22907(new Quaternionf().rotationY((float) Math.toRadians(180.0f - camYaw)));
        ms.method_22907(new Quaternionf().rotationX((float) Math.toRadians(camPitch)));
        ms.method_22905(0.78f, 0.78f, 0.78f);
        CamEntityRenderers.renderMirrorlessCamera3D(ms, ctx.consumers(), light, st.focalMm, st.bodyStyle);
        ms.method_22909();
    }

    @Override
    public void onHotUnloading() {
        hotUnloaded = true;
        selfieKinematicsValid = false;
        localPartAlphas.clear();
        countdownEndMs = 0L;
        countdownTripodEntityId = -1;
        lastCountdownSecSpoken = -1;
        exitViewfinderClient();
        class_310 mc = class_310.method_1551();
        if (mc != null) {
            mc.execute(() -> {
                if (mc.field_1755 != null && mc.field_1755.getClass().getName().startsWith("com.cncamera.hot.")) {
                    mc.method_1507(null);
                }
            });
        }
        postProcessor.cancelLongExposure();
        postProcessor.destroyGl();
        BlenderCameraMesh.destroyGl();
        HotCameraSoundPlayer.shutdown();
        storage.shutdown();
    }

    @Override
    public void reloadTexturesFromDisk() {
        CamUiKit.reloadTexturesFromDisk();
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
            HotCameraSoundPlayer.reloadFromDisk();
        }
    }

    // ---- Server Lifecycle & Voxel Flash Management ----

    @Override
    public void onServerTick(MinecraftServer server) {
        if (!activeFlashLights.isEmpty()) {
            Iterator<TempFlashLight> it = activeFlashLights.iterator();
            while (it.hasNext()) {
                TempFlashLight fl = it.next();
                fl.ticksRemaining--;
                if (fl.ticksRemaining <= 0) {
                    restoreFlashLight(fl);
                    it.remove();
                }
            }
        }
    }

    private void restoreFlashLight(TempFlashLight fl) {
        try {
            if (fl.world != null && fl.pos != null) {
                class_2248 lightBlock = class_7923.field_41175.method_10223(new class_2960("minecraft", "light"));
                if (fl.world.method_8320(fl.pos).method_26204() == lightBlock) {
                    fl.world.method_8652(fl.pos, fl.previousState, 3);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void notifyTouchBoomCameraPhoto(class_3222 player, String payload) {
        if (player == null || payload == null || !FabricLoader.getInstance().isModLoaded("touchboom")) return;
        try {
            Class<?> bridge = Class.forName("com.touchboom.shell.BoomBridge");
            Object engine = bridge.getMethod("getEngine").invoke(null);
            if (engine != null) {
                engine.getClass()
                        .getMethod("onReceiveClientPacket", class_3222.class, String.class, String.class)
                        .invoke(engine, player, "camera_photo", payload);
            }
        } catch (Throwable ignored) {}
    }

    private void spawnVoxelFlashLight(class_3222 player, double ox, double oy, double oz, float yawDeg, float pitchDeg, int lightLevel) {
        if (!config.enableVoxelFlashBlock || player == null) return;
        class_1937 w = player.method_37908();
        if (!(w instanceof class_3218 sw)) return;
        class_2248 lightBlock = class_7923.field_41175.method_10223(new class_2960("minecraft", "light"));
        if (lightBlock == null) return;

        int lvl = Math.max(1, Math.min(15, lightLevel));
        double yawRad = Math.toRadians(yawDeg);
        double pitchRad = Math.toRadians(pitchDeg);
        double dx = -Math.sin(yawRad) * Math.cos(pitchRad);
        double dy = -Math.sin(pitchRad);
        double dz = Math.cos(yawRad) * Math.cos(pitchRad);

        // Try 1.5 blocks ahead, then 0.8 blocks ahead, then exact eye block
        double[] dists = {1.5, 0.8, 0.0};
        for (double d : dists) {
            class_2338 pos = class_2338.method_49637(ox + dx * d, oy + dy * d, oz + dz * d);
            class_2680 cur = sw.method_8320(pos);
            if (cur.method_26215()) {
                class_2680 flashState = lightBlock.method_9564();
                try {
                    flashState = flashState.method_11657(class_6089.field_31187, lvl);
                } catch (Throwable ignored) {}
                sw.method_8652(pos, flashState, 3);
                activeFlashLights.add(new TempFlashLight(sw, pos, cur, 7));
                sw.method_8396(null, pos, CamBridge.SOUND_FLASH_POP, class_3419.field_15248, 0.45f + 0.35f * (lvl / 15.0f), 1.0f);
                break;
            }
        }
    }

    @Override
    public void onPlayerJoin(class_3222 player) {
        // Send existing players' full camera pose + selfie stick / focal / body finish state to the joining player
        for (Map.Entry<UUID, Integer> entry : playerPoseModes.entrySet()) {
            int mode = entry.getValue();
            if (mode != CamBridge.POSE_NONE) {
                RemoteCamState st = remoteCamStates.get(entry.getKey());
                if (st != null) {
                    String msg = String.format(Locale.US, "%s:%d,%.2f,%.1f,%d",
                            entry.getKey(), mode, st.selfieDist, st.focalMm, st.bodyStyle);
                    sendActionToClient(player, "pose_sync", msg);
                } else {
                    sendActionToClient(player, "pose_sync", entry.getKey() + ":" + mode);
                }
            }
        }
    }

    @Override
    public void onPlayerDisconnect(class_3222 player) {
        if (player == null) return;
        UUID id = player.method_5667();
        playerPoseModes.remove(id);
        remoteCamStates.remove(id);
        playerBoundTripodEntityId.remove(id);
        if (player.field_13995 != null) {
            for (class_3222 other : player.field_13995.method_3760().method_14571()) {
                if (other != player) {
                    sendActionToClient(other, "pose_sync", id + ":" + CamBridge.POSE_NONE);
                }
            }
        }
    }

    @Override
    public void forceCleanupOnDisable(MinecraftServer server) {
        for (TempFlashLight fl : activeFlashLights) {
            restoreFlashLight(fl);
        }
        activeFlashLights.clear();
        playerPoseModes.clear();
        remoteCamStates.clear();
        exitViewfinderClient();
    }

    @Override
    public void onHubEnabledChanged(boolean enabled, MinecraftServer server) {
        if (!enabled) {
            exitViewfinderClient();
            if (server != null) forceCleanupOnDisable(server);
        }
    }

    public void toggleModBidirectionalFromUi(boolean next) {
        class_310 mc = class_310.method_1551();
        MinecraftServer srv = (mc != null) ? mc.method_1576() : null;
        CnHubCompat.setEnabled(CamBridge.MOD_ID, next, srv, true);
        if (!next) exitViewfinderClient();
        // Also notify F9 CnHub over network if installed and connected to server
        if (CnHubCompat.isHubLoaded() && mc != null && mc.method_1562() != null) {
            try {
                class_2540 buf = PacketByteBufs.create();
                buf.method_10814("toggle");
                buf.method_10814(CamBridge.MOD_ID);
                buf.method_10814(next ? "1" : "0");
                ClientPlayNetworking.send(new class_2960("cnhub", "c2s_action"), buf);
            } catch (Throwable ignored) {}
        }
    }

    // ---- Commands (/cam ...) ----

    @Override
    public int executeCommand(class_3222 sender, MinecraftServer server, String sub, String arg) {
        if (sender == null) return 0;
        String s = sub == null ? "help" : sub.toLowerCase(Locale.ROOT);
        switch (s) {
            case "give", "kit" -> {
                giveFullKit(sender);
                sender.method_7353(class_2561.method_43470("§a[CIEN 相机] 已发放全套摄影器材（CIEN R1 相机、SD卡、三脚架、相册）！"), false);
                return 1;
            }
            case "config", "ui" -> {
                sendActionToClient(sender, "open_config", "");
                return 1;
            }
            case "album", "gallery" -> {
                sendActionToClient(sender, "open_gallery", "");
                return 1;
            }
            default -> {
                sender.method_7353(class_2561.method_43470("§6=== CIEN 相机 (/cam) ==="), false);
                sender.method_7353(class_2561.method_43470("§e/cam give §7- 领取全套 CIEN 相机器材"), false);
                sender.method_7353(class_2561.method_43470("§e/cam config §7- 打开配置台"), false);
                sender.method_7353(class_2561.method_43470("§e/cam reload §7- 零重启热重载代码与贴图"), false);
                return 1;
            }
        }
    }

    private void giveFullKit(class_3222 player) {
        giveOrDrop(player, new class_1799(CamBridge.ITEM_CAMERA));
        giveOrDrop(player, new class_1799(CamBridge.ITEM_SD_CARD));
        giveOrDrop(player, new class_1799(CamBridge.ITEM_TRIPOD));
        giveOrDrop(player, new class_1799(CamBridge.ITEM_PHOTO_ALBUM));
    }

    private static void giveOrDrop(class_1657 player, class_1799 stack) {
        if (stack == null || stack.method_7960()) return;
        if (!player.method_31548().method_7394(stack)) {
            class_1937 w = player.method_37908();
            if (!w.field_9236) {
                class_1542 itemEnt = new class_1542(w, player.method_23317(), player.method_23318() + 0.5, player.method_23321(), stack);
                w.method_8649(itemEnt);
            }
        }
    }

    // ---- Item Interactions & Tooltips ----

    @Override
    public class_1271<class_1799> onItemUse(String itemKind, class_1937 world, class_1657 player, class_1268 hand) {
        class_1799 stack = player.method_5998(hand);
        if ("camera".equals(itemKind)) {
            if (world.field_9236) {
                // Suppress vanilla hand-swing animation ("像挥手一样") when raising the camera!
                player.field_6252 = false;
                player.field_6279 = 0;
                if (player.method_5715()) {
                    openInCameraGallery();
                } else {
                    toggleViewfinderClient(stack);
                }
            }
            // swingHand = false suppresses vanilla's right-click arm-swing animation!
            return class_1271.method_29237(stack, false);
        }
        if ("photograph".equals(itemKind)) {
            if (world.field_9236) {
                PhotoMetadata meta = PhotoMetadata.readFromPhotograph(stack);
                if (meta != null) {
                    class_310 mc = class_310.method_1551();
                    if (mc != null) mc.method_1507(new PhotoViewerScreen(meta, storage));
                } else {
                    player.method_7353(class_2561.method_43470("§7这是一张空白相纸，请从 CIEN 相机机内相册冲印实体照片。"), true);
                }
            }
            return class_1271.method_29237(stack, world.field_9236);
        }
        if ("photo_album".equals(itemKind)) {
            if (player.method_5715()) {
                // Allow Shift + Right-Click on a block to place the physical album!
                return class_1271.method_22430(stack);
            }
            if (world.field_9236) {
                class_310 mc = class_310.method_1551();
                if (mc != null) mc.method_1507(new PhotoAlbumScreen(this, storage));
            }
            return class_1271.method_29237(stack, world.field_9236);
        }
        if ("sd_card".equals(itemKind)) {
            if (world.field_9236) {
                List<PhotoMetadata> list = PhotoMetadata.readPhotoListDirect(stack);
                player.method_7353(class_2561.method_43470("§6[SD存储卡] §f当前存有 §e" + list.size() + "§f 张照片（打开 CIEN 相机机内相册即可插入或弹出）"), true);
            }
            return class_1271.method_29237(stack, world.field_9236);
        }
        return class_1271.method_22430(stack);
    }

    @Override
    public class_1269 onItemUseOnBlock(String itemKind, class_1838 ctx) {
        class_1937 world = ctx.method_8045();
        class_1657 player = ctx.method_8036();
        class_1799 stack = ctx.method_8041();
        if (player == null) return class_1269.field_5811;

        if ("photo_album".equals(itemKind) && player.method_5715()) {
            class_2338 clicked = ctx.method_8037();
            class_2338 placePos = world.method_8320(clicked).method_45474()
                    ? clicked : clicked.method_10093(ctx.method_8038());
            if (!world.method_8320(placePos).method_45474()) {
                return class_1269.field_5811;
            }
            if (!world.field_9236) {
                class_2350 facing = player.method_5735().method_10153();
                class_2680 state = CamBridge.BLOCK_PHOTO_ALBUM.method_9564().method_11657(PhotoAlbumBlock.FACING, facing);
                world.method_8652(placePos, state, 3);
                if (world.method_8321(placePos) instanceof PhotoAlbumBlockEntity be) {
                    class_1799 one = stack.method_7972();
                    one.method_7939(1);
                    be.setAlbumStack(one);
                }
                if (!player.method_7337()) stack.method_7934(1);
                player.method_7353(class_2561.method_43470("§a[精装相册] 已摆放在方块中央！任何人右键即可翻阅，潜行右键或破坏可收回。"), true);
            }
            return class_1269.method_29236(world.field_9236);
        }

        if ("tripod".equals(itemKind)) {
            if (!world.field_9236) {
                class_243 hit = ctx.method_17698();
                TripodEntity tripod = new TripodEntity(CamBridge.ENTITY_TRIPOD, world);
                tripod.method_5808(hit.field_1352, hit.field_1351, hit.field_1350, player.method_36454(), 0.0f);
                tripod.setCamYaw(player.method_36454());
                tripod.setCamPitch(0.0f);
                tripod.setOwnerUuid(player.method_5667());
                world.method_8649(tripod);
                if (!player.method_7337()) stack.method_7934(1);
                player.method_7353(class_2561.method_43470("§a[三脚架] 已架设！右键将微单相机装上三脚架。"), true);
            }
            return class_1269.method_29236(world.field_9236);
        }

        if ("photo_frame".equals(itemKind)) {
            if (!world.field_9236) {
                class_2350 side = ctx.method_8038();
                class_2338 base = ctx.method_8037().method_10093(side);
                double cx = base.method_10263() + 0.5 - side.method_10148() * 0.46;
                double cy = base.method_10264() + 0.5 - side.method_10164() * 0.46;
                double cz = base.method_10260() + 0.5 - side.method_10165() * 0.46;
                PhotoFrameEntity frame = new PhotoFrameEntity(CamBridge.ENTITY_PHOTO_FRAME, world);
                frame.method_5808(cx, cy, cz, 0f, 0f);
                frame.setFacingDir(side);
                frame.setFrameWidth(1);
                frame.setFrameHeight(1);
                frame.setFrameStyle(0);
                frame.refreshFrameBox();
                world.method_8649(frame);
                if (!player.method_7337()) stack.method_7934(1);
                player.method_7353(class_2561.method_43470("§a[拼接相框] 右键放入照片 · 潜行+右键切换尺寸(1×1~4×3) · 持相框右键切边框风格"), true);
            }
            return class_1269.method_29236(world.field_9236);
        }
        return class_1269.field_5811;
    }

    @Override
    public void appendItemTooltip(String itemKind, class_1799 stack, class_1937 world, List<class_2561> tooltip, class_1836 ctx) {
        switch (itemKind) {
            case "camera" -> {
                CameraSettings s = PhotoMetadata.readCameraSettings(stack);
                int count = PhotoMetadata.readPhotoList(stack).size();
                tooltip.add(class_2561.method_43470(String.format(Locale.US, "§6%dmm §fF%s %s §7· §b%s §7(%d/%d)",
                        Math.round(s.focalLengthMm), CameraSettings.formatAperture(s.apertureFStop), s.getShutterLabel(),
                        s.getPresetName(), count, config.sdCardCapacity)));
            }
            case "sd_card" -> {
                int count = PhotoMetadata.readPhotoListDirect(stack).size();
                tooltip.add(class_2561.method_43470("§7已存照片: §e" + count + " §7张"));
            }
            case "photograph" -> {
                PhotoMetadata m = PhotoMetadata.readFromPhotograph(stack);
                if (m != null) {
                    tooltip.add(class_2561.method_43470("§f" + m.photographer + " §7· " + m.dateText));
                    tooltip.add(class_2561.method_43470(String.format(Locale.US, "§7%dmm · f/%s · %s · %s", Math.round(m.focalMm), CameraSettings.formatAperture(m.aperture), m.shutter, m.preset)));
                } else {
                    tooltip.add(class_2561.method_43470("§7空白相纸"));
                }
            }
            case "photo_album" -> {
                int count = PhotoMetadata.readPhotoListDirect(stack).size();
                tooltip.add(class_2561.method_43470("§7收录照片: §e" + count + "/32 §7张"));
            }
            case "tripod" -> tooltip.add(class_2561.method_43470("§7碳纤维摄影三脚架"));
            case "photo_frame" -> tooltip.add(class_2561.method_43470("§7自由拼接挂墙相框"));
        }
    }

    // ---- Entity Interactions (Tripod & PhotoFrame) ----

    @Override
    public class_1269 onTripodInteract(TripodEntity tripod, class_1657 player, class_1268 hand) {
        class_1799 held = player.method_5998(hand);
        class_1799 mounted = tripod.getCameraStack();
        boolean isClient = tripod.method_37908().field_9236;

        // 1. Mount camera onto empty tripod
        if (mounted.method_7960() && held.method_7909() == CamBridge.ITEM_CAMERA) {
            if (!isClient) {
                tripod.setCameraStack(held.method_7972());
                tripod.setOwnerUuid(player.method_5667());
                tripod.setCamYaw(player.method_36454());
                tripod.setCamPitch(player.method_36455());
                playerBoundTripodEntityId.put(player.method_5667(), tripod.method_5628());
                if (!player.method_7337()) held.method_7934(1);
                String kRem = CamBridge.getBoundKeyName(CamBridge.KEY_REMOTE_SHUTTER);
                player.method_7353(class_2561.method_43470("§a[三脚架] 已装上微单！空手右键进入机位调角度，走远按 [" + kRem + "] 遥控拍合影！"), true);
            }
            return class_1269.method_29236(isClient);
        }

        // 2. Shift + Right-click to dismount camera
        if (!mounted.method_7960() && player.method_5715()) {
            if (!isClient) {
                giveOrDrop(player, mounted.method_7972());
                tripod.setCameraStack(class_1799.field_8037);
                player.method_7353(class_2561.method_43470("§e[三脚架] 已取下微单相机。"), true);
            }
            return class_1269.method_29236(isClient);
        }

        // 3. Empty-hand right-click mounted tripod -> enter Tripod Live Viewfinder!
        if (!mounted.method_7960()) {
            if (!isClient) {
                tripod.setOwnerUuid(player.method_5667());
                playerBoundTripodEntityId.put(player.method_5667(), tripod.method_5628());
                if (player instanceof class_3222 sp) {
                    sendActionToClient(sp, "enter_tripod_view", String.valueOf(tripod.method_5628()));
                }
            }
            return class_1269.method_29236(isClient);
        }

        // Empty tripod without camera -> rotate tripod towards player facing
        if (!isClient) {
            tripod.setCamYaw(player.method_36454());
            player.method_7353(class_2561.method_43470("§7[三脚架] 请手持微单相机右键装上三脚架。"), true);
        }
        return class_1269.method_29236(isClient);
    }

    @Override
    public boolean onTripodDamage(TripodEntity tripod, class_1282 source, float amount) {
        if (tripod.method_37908().field_9236 || tripod.method_31481()) return true;
        class_1799 mounted = tripod.getCameraStack();
        boolean creativeBreaker = (source.method_5529() instanceof class_1657 p && p.method_7337());
        if (!mounted.method_7960()) {
            tripod.method_37908().method_8649(new class_1542(tripod.method_37908(), tripod.method_23317(), tripod.method_23318() + 0.5, tripod.method_23321(), mounted.method_7972()));
        }
        if (!creativeBreaker) {
            tripod.method_37908().method_8649(new class_1542(tripod.method_37908(), tripod.method_23317(), tripod.method_23318() + 0.3, tripod.method_23321(), new class_1799(CamBridge.ITEM_TRIPOD)));
        }
        tripod.method_5650(class_1297.class_5529.field_26998);
        return true;
    }

    @Override
    public class_1269 onPhotoFrameInteract(PhotoFrameEntity frame, class_1657 player, class_1268 hand) {
        class_1799 held = player.method_5998(hand);
        boolean isClient = frame.method_37908().field_9236;

        // 0. Holding Glowstone Dust -> toggle Gallery Self-Illumination Glow directly!
        if (!held.method_7960() && "glowstone_dust".equals(class_7923.field_41178.method_10221(held.method_7909()).method_12832())) {
            if (!isClient) {
                boolean nextGlow = !frame.isGalleryGlow();
                frame.setGalleryGlow(nextGlow);
                player.method_7353(class_2561.method_43470("§6[拼接相框] 画廊微自发光：" + (nextGlow ? "§a已开启" : "§7已关闭")), true);
            }
            return class_1269.method_29236(isClient);
        }

        // 0B. Holding Camera -> Right-click rotates photo 90°, Shift+Right-click toggles Gallery Glow!
        if (held.method_7909() == CamBridge.ITEM_CAMERA) {
            if (!isClient) {
                if (player.method_5715()) {
                    boolean nextGlow = !frame.isGalleryGlow();
                    frame.setGalleryGlow(nextGlow);
                    player.method_7353(class_2561.method_43470("§6[拼接相框] 画廊微自发光：" + (nextGlow ? "§a已开启" : "§7已关闭")), true);
                } else {
                    int nextQ = (frame.getRotationQuarter() + 1) % 4;
                    frame.setRotationQuarter(nextQ);
                    player.method_7353(class_2561.method_43470("§6[拼接相框] 照片已旋转至 §e" + (nextQ * 90) + "°"), true);
                }
            }
            return class_1269.method_29236(isClient);
        }

        // 1. Shift + Right-click cycles multi-block frame size (1x1 -> 2x1 -> 2x2 -> 3x2 -> 4x3 -> 1x2)
        if (player.method_5715()) {
            if (!isClient) {
                int cw = frame.getFrameWidth(), ch = frame.getFrameHeight();
                int nextIdx = 0;
                for (int i = 0; i < FRAME_SIZES.length; i++) {
                    if (FRAME_SIZES[i][0] == cw && FRAME_SIZES[i][1] == ch) {
                        nextIdx = (i + 1) % FRAME_SIZES.length;
                        break;
                    }
                }
                frame.setFrameWidth(FRAME_SIZES[nextIdx][0]);
                frame.setFrameHeight(FRAME_SIZES[nextIdx][1]);
                player.method_7353(class_2561.method_43470("§6[拼接相框] 尺寸已切换为 §e" + FRAME_SIZES[nextIdx][0] + " × " + FRAME_SIZES[nextIdx][1] + " 格"), true);
            }
            return class_1269.method_29236(isClient);
        }

        // 2. Holding another Photo Frame -> cycle border style
        if (held.method_7909() == CamBridge.ITEM_PHOTO_FRAME) {
            if (!isClient) {
                int nextStyle = (frame.getFrameStyle() + 1) % 4;
                frame.setFrameStyle(nextStyle);
                player.method_7353(class_2561.method_43470("§6[拼接相框] 边框风格：§e" + FRAME_STYLE_NAMES[nextStyle]), true);
            }
            return class_1269.method_29236(isClient);
        }

        // 3. Holding Photograph -> mount photo into frame
        if (held.method_7909() == CamBridge.ITEM_PHOTOGRAPH) {
            if (!isClient) {
                class_1799 old = frame.getPhotoStack();
                class_1799 one = held.method_7972();
                one.method_7939(1);
                frame.setPhotoStack(one);
                if (!player.method_7337()) held.method_7934(1);
                if (!old.method_7960()) giveOrDrop(player, old);
                player.method_7353(class_2561.method_43470("§a[拼接相框] 照片已装裱！(手持相机右键旋转90° / 潜行+相机右键开关画廊自发光)"), true);
            }
            return class_1269.method_29236(isClient);
        }

        // 4. Empty hand right-click when photo present -> open full-screen viewer!
        class_1799 curPhoto = frame.getPhotoStack();
        if (!curPhoto.method_7960()) {
            if (isClient) {
                PhotoMetadata meta = PhotoMetadata.readFromPhotograph(curPhoto);
                if (meta != null) {
                    class_310 mc = class_310.method_1551();
                    if (mc != null) mc.method_1507(new PhotoViewerScreen(meta, storage));
                }
            }
            return class_1269.method_29236(isClient);
        }
        return class_1269.field_5811;
    }

    @Override
    public boolean onPhotoFrameDamage(PhotoFrameEntity frame, class_1282 source, float amount) {
        if (frame.method_37908().field_9236 || frame.method_31481()) return true;
        class_1799 photo = frame.getPhotoStack();
        boolean creative = (source.method_5529() instanceof class_1657 p && p.method_7337());
        if (!photo.method_7960()) {
            // First hit pops out the photo; second hit breaks the empty frame!
            frame.method_37908().method_8649(new class_1542(frame.method_37908(), frame.method_23317(), frame.method_23318(), frame.method_23321(), photo.method_7972()));
            frame.setPhotoStack(class_1799.field_8037);
            return true;
        }
        if (!creative) {
            frame.method_37908().method_8649(new class_1542(frame.method_37908(), frame.method_23317(), frame.method_23318(), frame.method_23321(), new class_1799(CamBridge.ITEM_PHOTO_FRAME)));
        }
        frame.method_5650(class_1297.class_5529.field_26998);
        return true;
    }

    // ---- Entity Rendering Delegation ----

    @Override
    public void renderTripodEntity(TripodEntity entity, float yaw, float tickDelta, class_4587 matrices, class_4597 consumers, int light) {
        if (entity != null) {
            int eid = entity.method_5628();
            if ((viewfinderActive && eid == activeTripodEntityId) || eid == remoteShootTripodId) {
                return; // Never let the active tripod's own 3D camera body/lens hood block its own lens!
            }
        }
        CamEntityRenderers.renderTripod(entity, yaw, tickDelta, matrices, consumers, light);
    }

    @Override
    public class_1269 onPhotoAlbumInteract(PhotoAlbumEntity album, class_1657 player, class_1268 hand) {
        boolean isClient = album.method_37908().field_9236;
        if (player.method_5715()) {
            // Shift + Right-click picks the placed album back up cleanly with all its photos!
            if (!isClient && !album.method_31481()) {
                class_1799 saved = album.getAlbumStack();
                if (saved.method_7960()) saved = new class_1799(CamBridge.ITEM_PHOTO_ALBUM);
                giveOrDrop(player, saved.method_7972());
                album.method_5650(class_1297.class_5529.field_26998);
                player.method_7353(class_2561.method_43470("§e[精装相册] 已收回背包。"), true);
            }
            return class_1269.method_29236(isClient);
        }
        // Any player right-clicking opens and browses this placed album!
        if (!isClient && player instanceof class_3222 sp) {
            sendActionToClient(sp, "open_placed_album", String.valueOf(album.method_5628()));
        }
        return class_1269.method_29236(isClient);
    }

    @Override
    public boolean onPhotoAlbumDamage(PhotoAlbumEntity album, class_1282 source, float amount) {
        if (album.method_37908().field_9236 || album.method_31481()) return true;
        class_1799 saved = album.getAlbumStack();
        if (saved.method_7960()) saved = new class_1799(CamBridge.ITEM_PHOTO_ALBUM);
        if (source.method_5529() instanceof class_1657 p) {
            if (!p.method_7337() || !PhotoMetadata.readPhotoListDirect(saved).isEmpty()) {
                giveOrDrop(p, saved.method_7972());
            }
        } else {
            album.method_37908().method_8649(new class_1542(album.method_37908(), album.method_23317(), album.method_23318() + 0.25, album.method_23321(), saved.method_7972()));
        }
        album.method_5650(class_1297.class_5529.field_26998);
        return true;
    }

    @Override
    public class_1269 onPhotoAlbumBlockUse(class_2680 state, class_1937 world, class_2338 pos,
                                           class_1657 player, class_1268 hand) {
        boolean isClient = world.field_9236;
        if (player.method_5715()) {
            if (!isClient) {
                class_1799 saved = new class_1799(CamBridge.ITEM_PHOTO_ALBUM);
                if (world.method_8321(pos) instanceof PhotoAlbumBlockEntity be) {
                    saved = be.getAlbumStack().method_7972();
                }
                world.method_8650(pos, false);
                giveOrDrop(player, saved);
                player.method_7353(class_2561.method_43470("§e[精装相册] 已收回背包。"), true);
            }
            return class_1269.method_29236(isClient);
        }
        if (!isClient && player instanceof class_3222 sp) {
            sendActionToClient(sp, "open_placed_album_block",
                    pos.method_10263() + "," + pos.method_10264() + "," + pos.method_10260());
        }
        return class_1269.method_29236(isClient);
    }

    @Override
    public void onPhotoAlbumBlockBreak(class_1937 world, class_2338 pos, class_2680 state, class_1657 player) {
        if (world.field_9236) return;
        class_1799 saved = new class_1799(CamBridge.ITEM_PHOTO_ALBUM);
        if (world.method_8321(pos) instanceof PhotoAlbumBlockEntity be) {
            saved = be.getAlbumStack().method_7972();
        }
        if (player == null || !player.method_7337() || !PhotoMetadata.readPhotoListDirect(saved).isEmpty()) {
            world.method_8649(new class_1542(world, pos.method_10263() + 0.5, pos.method_10264() + 0.25, pos.method_10260() + 0.5, saved));
        }
    }

    @Override
    public void renderPhotoAlbumBlock(PhotoAlbumBlockEntity be, float tickDelta,
                                      class_4587 matrices, class_4597 consumers, int light, int overlay) {
        if (be == null || !BlenderCameraMesh.isAvailable()) return;
        class_2680 st = be.method_11010();
        class_2350 dir = st.method_28498(PhotoAlbumBlock.FACING) ? st.method_11654(PhotoAlbumBlock.FACING) : class_2350.field_11043;
        float yawDeg = dir.method_10144();
        matrices.method_22903();
        // Centered dead-center on the block (0.5, 0.06, 0.5), lying flat with front cover facing UP!
        matrices.method_46416(0.5f, 0.06f, 0.5f);
        matrices.method_22907(new Quaternionf().rotationY((float) Math.toRadians(-yawDeg)));
        matrices.method_22907(new Quaternionf().rotationX((float) Math.toRadians(-90.0)));
        matrices.method_22905(1.05f, 1.05f, 1.05f);
        BlenderCameraMesh.renderAlbum(matrices, consumers, light);
        matrices.method_22909();
    }

    @Override
    public void renderPhotoAlbumEntity(PhotoAlbumEntity entity, float yaw, float tickDelta, class_4587 matrices, class_4597 consumers, int light) {
        if (entity == null || !BlenderCameraMesh.isAvailable()) return;
        matrices.method_22903();
        matrices.method_46416(0.0f, 0.06f, 0.0f);
        matrices.method_22907(new Quaternionf().rotationY((float) Math.toRadians(-entity.getPlacedYaw())));
        // Rotate -90° around X so front cover (+Z in MC) faces straight UP (+Y) on tables/floors!
        matrices.method_22907(new Quaternionf().rotationX((float) Math.toRadians(-90.0)));
        matrices.method_22905(1.05f, 1.05f, 1.05f);
        BlenderCameraMesh.renderAlbum(matrices, consumers, light);
        matrices.method_22909();
    }

    @Override
    public void renderPhotoFrameEntity(PhotoFrameEntity entity, float yaw, float tickDelta, class_4587 matrices, class_4597 consumers, int light) {
        CamEntityRenderers.renderPhotoFrame(entity, storage, yaw, tickDelta, matrices, consumers, light);
    }

    @Override
    public boolean renderHeldCamera3D(class_1309 entity, class_1799 stack, class_811 mode, class_1306 arm,
                                      class_4587 matrices, class_4597 consumers, int light) {
        // Legacy pre-setArmAngle HEAD hook: return false so Minecraft applies setArmAngle + palm transform cleanly!
        return false;
    }

    public boolean isFirstPersonBodyOnlyActive() {
        return viewfinderActive && activeSettings.showFpBody && activeTripodEntityId < 0
                && !isSelfieModeActive() && selfieBlend <= 0.002f
                && evfRaiseProgress >= 0.995f;
    }

    @Override
    public boolean renderHeldCameraInHand3D(class_1309 entity, class_1799 stack, class_811 mode, class_1306 arm,
                                            class_4587 matrices, class_4597 consumers, int light) {
        if (stack == null || stack.method_7909() != CamBridge.ITEM_CAMERA) return false;
        class_310 mc = class_310.method_1551();
        if (mc != null && entity == mc.field_1724 && isFirstPersonBodyOnlyActive()) {
            // Suppress 3D held camera item in palm during first-person lower-body EVF view (immediately even on hot-reload!)
            return true;
        }
        CameraSettings cs = (mc != null && mc.field_1724 == entity && viewfinderActive && activeTripodEntityId < 0)
                ? activeSettings
                : PhotoMetadata.readCameraSettings(stack);

        boolean left = (arm == class_1306.field_6182);
        matrices.method_22903();
        // Called AFTER HeldItemFeatureRenderer applies setArmAngle + rotX(-90) + rotY(180) + palm translate!
        // Here -Z is forward out of the fist, +Y is up, +X is right. Rotate Y 180° so lens (+Z) points forward!
        matrices.method_46416(left ? -0.02f : 0.02f, 0.05f, -0.04f);
        matrices.method_22907(new Quaternionf().rotationY((float) Math.toRadians(180.0)));
        matrices.method_22905(0.84f, 0.84f, 0.84f);
        CamEntityRenderers.renderMirrorlessCamera3D(matrices, consumers, light, cs.focalLengthMm, cs.bodyStyle);
        matrices.method_22909();
        return true;
    }

    @Override
    public boolean renderCameraItem3D(class_1799 stack, class_811 mode, boolean leftHanded,
                                      class_4587 matrices, class_4597 consumers, int light) {
        if (stack == null || stack.method_7960()) return false;
        String mName = (mode != null) ? mode.method_15434() : "none";

        // Render real photo inside vanilla Minecraft Item Frames / Glow Item Frames!
        if (stack.method_7909() == CamBridge.ITEM_PHOTOGRAPH) {
            if (!"fixed".equals(mName)) return false;
            PhotoMetadata meta = PhotoMetadata.readFromPhotograph(stack);
            if (meta == null || meta.photoId == null || meta.photoId.isBlank()) return false;
            PhotoStorageManager.ClientPhotoTex photoEntry = storage.getOrRequestClientTexture(meta.photoId);
            if (photoEntry == null || photoEntry.id == null) return false;
            class_2960 photoTex = photoEntry.id;
            float aspect = (photoEntry.width > 0 && photoEntry.height > 0)
                    ? (photoEntry.width / (float) photoEntry.height)
                    : (meta.aspectRatio > 0.2f ? meta.aspectRatio : 1.5f);
            float maxHalf = 0.88f;
            float hw, hh;
            if (aspect >= 1.0f) {
                hw = maxHalf;
                hh = maxHalf / aspect;
            } else {
                hh = maxHalf;
                hw = maxHalf * aspect;
            }
            matrices.method_22903();
            int useLight = (light == 0) ? 0x00F000F0 : light;
            class_4587.class_4665 entry = matrices.method_23760();
            org.joml.Matrix4f m = entry.method_23761();
            org.joml.Matrix3f n = entry.method_23762();
            net.minecraft.class_4588 vc = consumers.getBuffer(net.minecraft.class_1921.method_23580(photoTex));
            vc.method_22918(m, -hw, -hh, 0.015f).method_1336(255, 255, 255, 255).method_22913(0f, 1f).method_22922(net.minecraft.class_4608.field_21444).method_22916(useLight).method_23763(n, 0f, 0f, 1f).method_1344();
            vc.method_22918(m,  hw, -hh, 0.015f).method_1336(255, 255, 255, 255).method_22913(1f, 1f).method_22922(net.minecraft.class_4608.field_21444).method_22916(useLight).method_23763(n, 0f, 0f, 1f).method_1344();
            vc.method_22918(m,  hw,  hh, 0.015f).method_1336(255, 255, 255, 255).method_22913(1f, 0f).method_22922(net.minecraft.class_4608.field_21444).method_22916(useLight).method_23763(n, 0f, 0f, 1f).method_1344();
            vc.method_22918(m, -hw,  hh, 0.015f).method_1336(255, 255, 255, 255).method_22913(0f, 0f).method_22922(net.minecraft.class_4608.field_21444).method_22916(useLight).method_23763(n, 0f, 0f, 1f).method_1344();
            matrices.method_22909();
            return true;
        }

        // Render MC-Stylized Blender Hardcover Photo Album in GUI, Hand, Ground & Item Frames!
        if (stack.method_7909() == CamBridge.ITEM_PHOTO_ALBUM) {
            if (!BlenderCameraMesh.isAvailable()) return false;
            matrices.method_22903();
            int albumLight = light;
            switch (mName) {
                case "gui" -> {
                    matrices.method_46416(0.0f, -0.02f, 0.0f);
                    matrices.method_22907(new Quaternionf().rotationX((float) Math.toRadians(22.0)));
                    matrices.method_22907(new Quaternionf().rotationY((float) Math.toRadians(-32.0)));
                    matrices.method_22905(1.36f, 1.36f, 1.36f);
                    albumLight = 0x00F000F0;
                }
                case "firstperson_righthand" -> {
                    matrices.method_46416(0.04f, -0.02f, -0.04f);
                    matrices.method_22907(new Quaternionf().rotationY((float) Math.toRadians(152.0)));
                    matrices.method_22907(new Quaternionf().rotationX((float) Math.toRadians(-16.0)));
                    matrices.method_22905(0.96f, 0.96f, 0.96f);
                }
                case "firstperson_lefthand" -> {
                    matrices.method_46416(-0.04f, -0.02f, -0.04f);
                    matrices.method_22907(new Quaternionf().rotationY((float) Math.toRadians(-152.0)));
                    matrices.method_22907(new Quaternionf().rotationX((float) Math.toRadians(-16.0)));
                    matrices.method_22905(0.96f, 0.96f, 0.96f);
                }
                case "ground" -> {
                    matrices.method_46416(0.0f, 0.08f, 0.0f);
                    matrices.method_22907(new Quaternionf().rotationX((float) Math.toRadians(-90.0)));
                    matrices.method_22905(0.85f, 0.85f, 0.85f);
                }
                case "fixed" -> {
                    matrices.method_46416(0.0f, 0.0f, -0.02f);
                    matrices.method_22907(new Quaternionf().rotationY((float) Math.toRadians(180.0)));
                    matrices.method_22905(1.24f, 1.24f, 1.24f);
                }
                default -> {
                    matrices.method_46416(leftHanded ? -0.02f : 0.02f, 0.04f, -0.04f);
                    matrices.method_22907(new Quaternionf().rotationY((float) Math.toRadians(165.0)));
                    matrices.method_22905(0.76f, 0.76f, 0.76f);
                }
            }
            boolean ok = BlenderCameraMesh.renderAlbum(matrices, consumers, albumLight);
            matrices.method_22909();
            return ok;
        }

        if (stack.method_7909() != CamBridge.ITEM_CAMERA) return false;
        if (!BlenderCameraMesh.isAvailable()) return false;

        class_310 mc = class_310.method_1551();
        boolean isActiveHeld = mc != null && mc.field_1724 != null && viewfinderActive && activeTripodEntityId < 0
                && (stack == mc.field_1724.method_6047() || stack == mc.field_1724.method_6079());
        CameraSettings cs = isActiveHeld ? activeSettings : PhotoMetadata.readCameraSettings(stack);

        matrices.method_22903();
        int renderLight = light;

        switch (mName) {
            case "gui" -> {
                // Hero 3/4 product-shot angle in Inventory / Hotbar / Creative Tab!
                matrices.method_46416(0.02f, -0.02f, 0.0f);
                matrices.method_22907(new Quaternionf().rotationX((float) Math.toRadians(22.0)));
                matrices.method_22907(new Quaternionf().rotationY((float) Math.toRadians(-34.0)));
                matrices.method_22905(1.62f, 1.62f, 1.62f);
                renderLight = 0x00F000F0;
            }
            case "firstperson_righthand" -> {
                // Smoothly square up to dead-level straight facing the eye while raising into viewfinder!
                float raiseSq = (viewfinderActive && activeTripodEntityId < 0)
                        ? smoothstep(0.00f, 0.42f, evfRaiseProgress) : 0.0f;
                matrices.method_46416(0.06f * (1.0f - raiseSq), -0.04f * (1.0f - raiseSq), -0.06f);
                matrices.method_22907(new Quaternionf().rotationY((float) Math.toRadians(164.0 + 16.0 * raiseSq)));
                matrices.method_22907(new Quaternionf().rotationX((float) Math.toRadians(-8.0 * (1.0f - raiseSq))));
                matrices.method_22907(new Quaternionf().rotationZ((float) Math.toRadians(4.0 * (1.0f - raiseSq))));
                matrices.method_22905(1.22f, 1.22f, 1.22f);
            }
            case "firstperson_lefthand" -> {
                float raiseSq = (viewfinderActive && activeTripodEntityId < 0)
                        ? smoothstep(0.00f, 0.42f, evfRaiseProgress) : 0.0f;
                matrices.method_46416(-0.06f * (1.0f - raiseSq), -0.04f * (1.0f - raiseSq), -0.06f);
                matrices.method_22907(new Quaternionf().rotationY((float) Math.toRadians(-164.0 - 16.0 * raiseSq)));
                matrices.method_22907(new Quaternionf().rotationX((float) Math.toRadians(-8.0 * (1.0f - raiseSq))));
                matrices.method_22907(new Quaternionf().rotationZ((float) Math.toRadians(-4.0 * (1.0f - raiseSq))));
                matrices.method_22905(1.22f, 1.22f, 1.22f);
            }
            case "ground" -> {
                matrices.method_46416(0.0f, 0.08f, 0.0f);
                matrices.method_22905(0.88f, 0.88f, 0.88f);
            }
            case "fixed" -> {
                // Item Frame display: 3/4 showcase angle
                matrices.method_46416(0.0f, -0.02f, -0.04f);
                matrices.method_22907(new Quaternionf().rotationY((float) Math.toRadians(148.0)));
                matrices.method_22907(new Quaternionf().rotationX((float) Math.toRadians(10.0)));
                matrices.method_22905(1.38f, 1.38f, 1.38f);
            }
            default -> {
                matrices.method_46416(leftHanded ? -0.02f : 0.02f, 0.05f, -0.04f);
                matrices.method_22907(new Quaternionf().rotationY((float) Math.toRadians(180.0)));
                matrices.method_22905(0.84f, 0.84f, 0.84f);
            }
        }

        // In GUI / ground / fixed, keep focal compact (~35mm) so lens hood fits cleanly in the 16x16 slot
        float showFocal = "gui".equals(mName) ? 28.0f : cs.focalLengthMm;
        boolean ok = BlenderCameraMesh.render(matrices, consumers, renderLight, showFocal, cs.bodyStyle);
        matrices.method_22909();
        return ok;
    }

    // ---- Client Viewfinder / Keys / Capture State Machine ----

    public class_1799 getClientHeldCameraStack() {
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.field_1724 == null) return class_1799.field_8037;
        if (activeTripodEntityId >= 0 && mc.field_1687 != null) {
            class_1297 ent = mc.field_1687.method_8469(activeTripodEntityId);
            if (ent instanceof TripodEntity t && !t.getCameraStack().method_7960()) {
                return t.getCameraStack();
            }
        }
        class_1799 main = mc.field_1724.method_6047();
        if (main.method_7909() == CamBridge.ITEM_CAMERA) return main;
        class_1799 off = mc.field_1724.method_6079();
        if (off.method_7909() == CamBridge.ITEM_CAMERA) return off;
        return class_1799.field_8037;
    }

    public class_1799 getClientHeldAlbumStack() {
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.field_1724 == null) return class_1799.field_8037;
        class_1799 main = mc.field_1724.method_6047();
        if (main.method_7909() == CamBridge.ITEM_PHOTO_ALBUM) return main;
        class_1799 off = mc.field_1724.method_6079();
        if (off.method_7909() == CamBridge.ITEM_PHOTO_ALBUM) return off;
        return class_1799.field_8037;
    }

    private void toggleViewfinderClient(class_1799 camStack) {
        long now = System.currentTimeMillis();
        if (now - lastViewfinderToggleMs < 240L) return;
        lastViewfinderToggleMs = now;
        releaseMouseKeys();
        if (viewfinderActive) {
            if (animStage == ANIM_LOWERING) {
                // Reverse smoothly back into raising if player right-clicks mid-lower!
                animStage = ANIM_RAISING;
                lcdPowerBeepPlayed = (evfRaiseProgress >= 0.45f);
                return;
            }
            if (animStage == ANIM_CLOSING_SWIVEL) {
                // Reverse smoothly back into selfie!
                animStage = ANIM_SWIVEL_TO_SELFIE;
                return;
            }
            requestSmoothExitViewfinder();
        } else {
            class_310 mc = class_310.method_1551();
            if (mc != null && mc.field_1690 != null) {
                savedPerspective = mc.field_1690.method_31044();
                mc.field_1690.method_31043(class_5498.field_26664); // Lock to FIRST_PERSON so F5 cannot break viewfinder!
            }
            activeTripodEntityId = -1;
            activeSettings = PhotoMetadata.readCameraSettings(camStack);
            viewfinderActive = true;
            viewfinderEnteredMs = System.currentTimeMillis();
            evfRaiseProgress = 1.0f; // Instant clean entry into full-screen viewfinder with sleek optical EVF wake!
            selfieBlend = 0.0f;
            animStage = activeSettings.selfieMode ? ANIM_SWIVEL_TO_SELFIE : ANIM_ACTIVE;
            smoothFocalMm = activeSettings.focalLengthMm;
            smoothRollDeg = activeSettings.cameraRollDeg;
            smoothLookInitialized = false;
            lcdPowerBeepPlayed = true;
            lastTransitionNs = System.nanoTime();
            setVanillaRenderHand(false);
            syncLocalPoseToServer();
            playNamedSound(activeSettings.selfieMode ? "selfie_swivel" : "camera_power",
                    CamBridge.SOUND_FOCUS_BEEP, 0.80f, 1.04f, 0.36f);
        }
    }

    public void requestSmoothExitViewfinder() {
        if (!viewfinderActive) return;
        if (activeTripodEntityId >= 0) {
            exitViewfinderClient();
            return;
        }
        releaseMouseKeys();
        if (selfieBlend > 0.02f || animStage == ANIM_SWIVEL_TO_SELFIE) {
            animStage = ANIM_CLOSING_SWIVEL;
            playNamedSound("selfie_swivel", CamBridge.SOUND_FOCUS_BEEP, 0.80f, 0.94f, 0.36f);
        } else {
            playNamedSound("camera_power", CamBridge.SOUND_FOCUS_BEEP, 0.78f, 0.85f, 0.36f);
            exitViewfinderClient();
        }
    }

    private static void setVanillaRenderHand(boolean renderHand) {
        class_310 mc = class_310.method_1551();
        if (mc != null && mc.field_1773 != null) {
            mc.field_1773.method_35768(renderHand);
        }
    }

    private static void releaseMouseKeys() {
        class_310 mc = class_310.method_1551();
        if (mc != null && mc.field_1690 != null) {
            mc.field_1690.field_1904.method_23481(false); // useKey
            mc.field_1690.field_1886.method_23481(false); // attackKey
        }
    }

    public void exitViewfinderClient() {
        selfieKinematicsValid = false;
        localPartAlphas.clear();
        animStage = ANIM_IDLE;
        evfRaiseProgress = 0.0f;
        selfieBlend = 0.0f;
        smoothLookInitialized = false;
        lcdPowerBeepPlayed = false;
        setVanillaRenderHand(true);
        class_310 mc = class_310.method_1551();
        if (mc != null && mc.field_1724 != null) {
            EmfCameraPoseBridge.resumePlayer(mc.field_1724);
        }
        if (mc != null && mc.field_1690 != null && savedPerspective != null) {
            mc.field_1690.method_31043(savedPerspective);
            savedPerspective = null;
        }
        if (!viewfinderActive && activeTripodEntityId < 0) return;
        boolean keepTripodTimer = (activeTripodEntityId >= 0 && countdownEndMs > 0L && countdownTripodEntityId == activeTripodEntityId);
        viewfinderActive = false;
        activeTripodEntityId = -1;
        if (!keepTripodTimer) {
            countdownEndMs = 0L;
            countdownTripodEntityId = -1;
            lastCountdownSecSpoken = -1;
        }
        lastViewfinderToggleMs = System.currentTimeMillis();
        releaseMouseKeys();
        postProcessor.cancelLongExposure();
        sendActionToServer("pose", String.valueOf(CamBridge.POSE_NONE));
    }

    public void toggleSelfieMode() {
        if (!viewfinderActive || activeTripodEntityId >= 0) return;
        activeSettings.selfieMode = !activeSettings.selfieMode;
        persistActiveCameraSettings();
        if (evfRaiseProgress >= 0.99f && animStage != ANIM_CLOSING_SWIVEL && animStage != ANIM_LOWERING) {
            animStage = activeSettings.selfieMode ? ANIM_SWIVEL_TO_SELFIE : ANIM_SWIVEL_TO_FORWARD;
        }
        syncLocalPoseToServer();
        playNamedSound("selfie_swivel", CamBridge.SOUND_FOCUS_BEEP, 0.82f, activeSettings.selfieMode ? 1.04f : 0.92f, 0.45f);
    }

    public void toggleCleanViewfinder() {
        if (!viewfinderActive) return;
        activeSettings.cleanViewfinder = !activeSettings.cleanViewfinder;
        persistActiveCameraSettings();
        cleanModeNoticeText = activeSettings.cleanViewfinder
                ? "纯净取景已开启 · 按 [H] 或按住 [Alt] 恢复界面"
                : "已恢复专业取景界面";
        cleanModeNoticeUntilMs = System.currentTimeMillis() + 2100L;
        playNamedSound("dial_tick", CamBridge.SOUND_FOCUS_BEEP, 0.36f, activeSettings.cleanViewfinder ? 1.15f : 0.92f, 0.38f);
    }

    private void syncLocalPoseToServer() {
        if (!viewfinderActive) {
            sendActionToServer("pose", String.valueOf(CamBridge.POSE_NONE));
        } else if (activeTripodEntityId >= 0) {
            sendActionToServer("pose", String.valueOf(CamBridge.POSE_TRIPOD));
        } else {
            boolean showingSelfiePose = (animStage == ANIM_SWIVEL_TO_SELFIE)
                    || (animStage == ANIM_CLOSING_SWIVEL && selfieBlend > 0.12f)
                    || (animStage == ANIM_ACTIVE && activeSettings.selfieMode)
                    || (animStage == ANIM_SWIVEL_TO_FORWARD && selfieBlend > 0.12f);
            int pMode = showingSelfiePose ? CamBridge.POSE_SELFIE : CamBridge.POSE_VIEWFINDER;
            String payload = String.format(Locale.US, "%d,%.2f,%.1f,%d",
                    pMode, activeSettings.selfieDistance, activeSettings.focalLengthMm, activeSettings.bodyStyle);
            sendActionToServer("pose", payload);
        }
    }

    public void persistActiveCameraSettings() {
        class_1799 cam = getClientHeldCameraStack();
        if (!cam.method_7960()) {
            PhotoMetadata.writeCameraSettings(cam, activeSettings);
        }
        JsonObject obj = new JsonObject();
        obj.addProperty("tripodId", activeTripodEntityId);
        obj.addProperty("nbt", activeSettings.toNbt().toString());
        sendActionToServer("save_settings", obj.toString());
        if (viewfinderActive && activeTripodEntityId < 0) {
            syncLocalPoseToServer();
        }
    }

    public void openInCameraGallery() {
        class_310 mc = class_310.method_1551();
        if (mc == null) return;
        class_1799 cam = getClientHeldCameraStack();
        if (cam.method_7960()) {
            if (mc.field_1724 != null) {
                mc.field_1724.method_7353(class_2561.method_43470("§7请手持微单相机后再打开机内相册。"), true);
            }
            return;
        }
        mc.method_1507(new InCameraGalleryScreen(this, storage));
    }

    @Override
    public void onClientTick() {
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.field_1724 == null || mc.field_1687 == null) {
            viewfinderActive = false;
            activeTripodEntityId = -1;
            countdownEndMs = 0L;
            countdownTripodEntityId = -1;
            return;
        }

        // Validate held camera / active tripod still exists AND lock vanilla F5 perspective switching!
        if (viewfinderActive) {
            if (mc.field_1690 != null && mc.field_1690.method_31044() != class_5498.field_26664) {
                mc.field_1690.method_31043(class_5498.field_26664);
            }
            if (activeTripodEntityId >= 0) {
                class_1297 ent = mc.field_1687.method_8469(activeTripodEntityId);
                if (!(ent instanceof TripodEntity t) || t.getCameraStack().method_7960() || t.method_5739(mc.field_1724) > 12.0f) {
                    exitViewfinderClient();
                } else {
                    // 1. Lock WASD walking & jumping so the photographer stands firmly behind the tripod!
                    if (mc.field_1724.field_3913 != null) {
                        mc.field_1724.field_3913.field_3910 = false;
                        mc.field_1724.field_3913.field_3909 = false;
                        mc.field_1724.field_3913.field_3908 = false;
                        mc.field_1724.field_3913.field_3906 = false;
                        mc.field_1724.field_3913.field_3904 = false;
                        mc.field_1724.field_3913.field_3905 = 0.0f;
                        mc.field_1724.field_3913.field_3907 = 0.0f;
                    }
                    class_243 vel = mc.field_1724.method_18798();
                    mc.field_1724.method_18800(0.0, Math.min(0.0, vel.field_1351), 0.0);

                    // 2. Continuously aim tripod camera to player's look direction & smoothly pivot player behind the tripod!
                    float aimYaw = mc.field_1724.method_36454();
                    float aimPitch = mc.field_1724.method_36455();
                    t.setCamYaw(aimYaw);
                    t.setCamPitch(aimPitch);

                    double yawRad = Math.toRadians(aimYaw);
                    double standDist = 0.62;
                    class_243 tripodMid = new class_243(t.method_23317(), t.method_23318() + 0.9, t.method_23321());
                    class_243 idealBack = new class_243(
                            t.method_23317() + Math.sin(yawRad) * standDist,
                            t.method_23318() + 0.9,
                            t.method_23321() - Math.cos(yawRad) * standDist
                    );
                    class_3965 wallHit = mc.field_1687.method_17742(new class_3959(
                            tripodMid, idealBack, class_3959.class_3960.field_17558, class_3959.class_242.field_1348, mc.field_1724));
                    double targetX = idealBack.field_1352;
                    double targetZ = idealBack.field_1350;
                    if (wallHit != null && wallHit.method_17783() != class_239.class_240.field_1333) {
                        double safeD = Math.max(0.28, tripodMid.method_1022(wallHit.method_17784()) - 0.34);
                        targetX = t.method_23317() + Math.sin(yawRad) * safeD;
                        targetZ = t.method_23321() - Math.cos(yawRad) * safeD;
                    }
                    double curX = mc.field_1724.method_23317();
                    double curY = mc.field_1724.method_23318();
                    double curZ = mc.field_1724.method_23321();
                    double nx = curX + (targetX - curX) * 0.42;
                    double nz = curZ + (targetZ - curZ) * 0.42;
                    mc.field_1724.method_5814(nx, curY, nz);
                    mc.field_1724.field_6283 = aimYaw;
                    mc.field_1724.field_6241 = aimYaw;

                    if (++tripodAngleSyncTicker >= 2) {
                        tripodAngleSyncTicker = 0;
                        sendActionToServer("tripod_aim", activeTripodEntityId + "," + aimYaw + "," + aimPitch);
                    }
                }
            } else {
                class_1799 main = mc.field_1724.method_6047();
                class_1799 off = mc.field_1724.method_6079();
                if (main.method_7909() != CamBridge.ITEM_CAMERA && off.method_7909() != CamBridge.ITEM_CAMERA) {
                    exitViewfinderClient();
                }
            }
        }

        // KeyBinding polling (F6 ONLY opens mod config outside viewfinder; inside viewfinder ONLY ALT opens Fn menu!)
        while (CamBridge.KEY_DIAL_CONFIG != null && CamBridge.KEY_DIAL_CONFIG.method_1436()) {
            if (!viewfinderActive && mc.field_1755 == null) {
                mc.method_1507(createConfigScreen(null));
            }
        }
        while (CamBridge.KEY_GALLERY != null && CamBridge.KEY_GALLERY.method_1436()) {
            if (mc.field_1755 == null || mc.field_1755 instanceof ViewfinderDialScreen) {
                openInCameraGallery();
            }
        }
        while (CamBridge.KEY_SELFIE != null && CamBridge.KEY_SELFIE.method_1436()) {
            if (viewfinderActive) toggleSelfieMode();
        }
        while (CamBridge.KEY_REMOTE_SHUTTER != null && CamBridge.KEY_REMOTE_SHUTTER.method_1436()) {
            if (mc.field_1755 == null) {
                sendActionToServer("tripod_remote_req", "");
            }
        }

        // Hold ALT inside Viewfinder -> instantly pop open the translucent Fn control dock without triggering Axiom!
        if (viewfinderActive) {
            suppressAxiomAltWhileInViewfinder(mc);
            if (mc.field_1755 == null && mc.method_22683() != null) {
                long win = mc.method_22683().method_4490();
                if (win != 0L && (GLFW.glfwGetKey(win, GLFW.GLFW_KEY_LEFT_ALT) == GLFW.GLFW_PRESS
                        || GLFW.glfwGetKey(win, GLFW.GLFW_KEY_RIGHT_ALT) == GLFW.GLFW_PRESS)) {
                    mc.method_1507(new ViewfinderDialScreen(this, activeSettings, true));
                }
            }
        }

        // Update autofocus raycast distance readout
        if (viewfinderActive) {
            updateMeasuredFocusDistance(mc);
        }

        // Self-timer countdown tick (handheld cancels on exit; tripod keeps ticking after exiting viewfinder!)
        if (countdownEndMs > 0L) {
            if (countdownTripodEntityId >= 0) {
                class_1297 tent = mc.field_1687.method_8469(countdownTripodEntityId);
                if (!(tent instanceof TripodEntity t) || t.getCameraStack().method_7960()) {
                    countdownEndMs = 0L;
                    countdownTripodEntityId = -1;
                    lastCountdownSecSpoken = -1;
                }
            } else if (!viewfinderActive) {
                countdownEndMs = 0L;
                lastCountdownSecSpoken = -1;
            }
        }
        if (countdownEndMs > 0L) {
            long rem = countdownEndMs - System.currentTimeMillis();
            if (rem <= 0L) {
                int targetTid = countdownTripodEntityId;
                countdownEndMs = 0L;
                countdownTripodEntityId = -1;
                lastCountdownSecSpoken = -1;
                if (viewfinderActive) {
                    executeShutterCaptureNow();
                } else if (targetTid >= 0 && mc.field_1687.method_8469(targetTid) instanceof TripodEntity t && !t.getCameraStack().method_7960()) {
                    // Player exited tripod viewfinder to pose in front of the tripod -> trigger seamless zero-flash remote tripod capture!
                    pendingRemoteShootTripodId = targetTid;
                }
            } else {
                int sec = (int) Math.ceil(rem / 1000.0);
                if (sec != lastCountdownSecSpoken) {
                    lastCountdownSecSpoken = sec;
                    playClientLocalSound(CamBridge.SOUND_TIMER_TICK, 0.65f, sec <= 1 ? 1.35f : 1.0f);
                }
            }
        }
    }

    private void updateMeasuredFocusDistance(class_310 mc) {
        if (mc.field_1773 == null || mc.field_1773.method_19418() == null) return;
        class_4184 cam = mc.field_1773.method_19418();
        class_243 start = cam.method_19326();
        float yaw = cam.method_19330();
        float pitch = cam.method_19329();
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        class_243 dir = new class_243(
                -Math.sin(yawRad) * Math.cos(pitchRad),
                -Math.sin(pitchRad),
                Math.cos(yawRad) * Math.cos(pitchRad)
        );
        class_243 end = start.method_1019(dir.method_1021(512.0));
        class_3965 hit = mc.field_1687.method_17742(new class_3959(
                start, end, class_3959.class_3960.field_17558, class_3959.class_242.field_1348, mc.field_1724));
        if (hit != null && hit.method_17783() != class_239.class_240.field_1333) {
            measuredFocusDist = (float) Math.max(0.5, start.method_1022(hit.method_17784()));
        } else {
            measuredFocusDist = activeSettings.selfieMode ? activeSettings.selfieDistance : -1.0f;
        }
    }

    public void triggerShutterFromClient() {
        if (!viewfinderActive) return;
        if (postProcessor.isLongExposureActive()) {
            // Left-Click during Live Composite long exposure finishes & saves the accumulated light trails early!
            postProcessor.finishLongExposureEarly(config, storage);
            playClientLocalSound(CamBridge.SOUND_SHUTTER, 0.85f, 1.05f);
            return;
        }
        if (postProcessor.isDenoiseActive()) {
            postProcessor.cancelLongExposure();
            return;
        }
        int timerSec = activeSettings.getTimerSeconds();
        if (timerSec > 0 && countdownEndMs == 0L) {
            countdownEndMs = System.currentTimeMillis() + timerSec * 1000L;
            countdownTripodEntityId = activeTripodEntityId;
            lastCountdownSecSpoken = timerSec + 1;
            return;
        }
        executeShutterCaptureNow();
    }

    private void executeShutterCaptureNow() {
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.field_1724 == null || mc.field_1687 == null) return;

        // Check if flash should fire (ON, or AUTO when local block+sky light < 8)
        boolean fireFlash = (activeSettings.flashMode == 2);
        if (activeSettings.flashMode == 1) {
            class_2338 pos = mc.field_1724.method_24515();
            int light = mc.field_1687.method_22339(pos);
            if (light < 8) fireFlash = true;
        }
        long nowMs = System.currentTimeMillis();
        if (fireFlash) {
            class_4184 cam = mc.field_1773.method_19418();
            class_243 p = cam != null ? cam.method_19326() : mc.field_1724.method_33571();
            float yaw = cam != null ? cam.method_19330() : mc.field_1724.method_36454();
            float pitch = cam != null ? cam.method_19329() : mc.field_1724.method_36455();
            sendActionToServer("flash", p.field_1352 + "," + p.field_1351 + "," + p.field_1350 + "," + yaw + "," + pitch + "," + activeSettings.flashBrightness);
            // X-sync wait (~110ms = ~2 server ticks) so the server's minecraft:light[level=15] block
            // actually arrives & lights the client world BEFORE the photo frame is captured!
            flashCaptureReadyAtMs = config.enableVoxelFlashBlock ? (nowMs + 110L) : nowMs;
            opticalFlashBoostUntilMs = flashCaptureReadyAtMs + 220L;
            shutterFlashUntilMs = flashCaptureReadyAtMs + 140L;
        } else {
            flashCaptureReadyAtMs = 0L;
            shutterFlashUntilMs = nowMs + 140L;
        }

        playClientLocalSound(CamBridge.SOUND_SHUTTER, 0.9f, 1.0f);
        shutterKickSpring = 1.0f; // Crisp mechanical shutter recoil impulse!

        if (activeSettings.isLongExposure()) {
            pendingLongExposureStart = true;
        } else if (activeSettings.getDenoiseFrameCount() > 1 || activeSettings.captureScaleIndex > 0) {
            pendingDenoiseStart = true;
        } else {
            pendingInstantCapture = true;
        }
    }

    private PhotoMetadata buildCurrentPhotoMeta(class_310 mc) {
        PhotoMetadata m = new PhotoMetadata();
        m.photographer = mc.field_1724 != null ? mc.field_1724.method_5477().getString() : "Player";
        m.focalMm = activeSettings.focalLengthMm;
        m.aperture = activeSettings.apertureFStop;
        m.shutter = activeSettings.getShutterLabel();
        m.ev = activeSettings.exposureEv;
        m.preset = activeSettings.getPresetName();
        m.aspectLabel = activeSettings.getAspectLabel();
        m.aspectRatio = activeSettings.getAspectRatio();
        m.shaderName = IrisDepthBridge.getActiveShaderName();
        if (mc.field_1724 != null) {
            class_2338 bp = mc.field_1724.method_24515();
            m.x = bp.method_10263();
            m.y = bp.method_10264();
            m.z = bp.method_10260();
        }
        if (mc.field_1687 != null) {
            String dimPath = mc.field_1687.method_27983().method_29177().method_12832();
            m.dimension = switch (dimPath) {
                case "overworld" -> "主世界";
                case "the_nether" -> "下界";
                case "the_end" -> "末地";
                default -> dimPath;
            };
        }
        return m;
    }

    private void onClientPhotoCaptured(PhotoMetadata meta, byte[] jpegBytes, Path localHdPng, int targetTripodId) {
        lastToastMeta = meta;
        lastToastUntilMs = System.currentTimeMillis() + 4200L;
        // Upload to server (which saves file & appends to held camera / SD card / tripod camera NBT!)
        JsonObject wrapMeta = JsonParser.parseString(meta.toJson()).getAsJsonObject();
        wrapMeta.addProperty("targetTripodId", targetTripodId);
        storage.uploadPhotoToServer(meta.photoId, jpegBytes, meta);
        // Also immediately reflect in client's held camera stack for instant gallery open
        class_1799 cam = getClientHeldCameraStack();
        if (targetTripodId < 0 && !cam.method_7960()) {
            PhotoMetadata.appendPhoto(cam, meta, config.sdCardCapacity);
        }
        sendActionToServer("record_photo_meta", targetTripodId + "|" + meta.toJson());
        // Soft cross-mod hook: report exact camera frustum to server for optional integrations (e.g. mc-touch-boom)
        class_310 mc = class_310.method_1551();
        if (mc != null && FabricLoader.getInstance().isModLoaded("touchboom")) {
            float[] basis = computeRtCameraBasis(mc);
            if (basis != null && basis.length >= 12) {
                double vFovDeg = CameraSettings.computeVerticalFovDeg(smoothFocalMm);
                double tanV = Math.tan(Math.toRadians(Math.max(4.0, vFovDeg) * 0.5));
                double tanH = tanV * Math.max(0.3, activeSettings.getAspectRatio());
                String snapPayload = String.format(Locale.US,
                        "%.3f,%.3f,%.3f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f",
                        basis[0], basis[1], basis[2],
                        basis[9], basis[10], basis[11],
                        basis[3], basis[4], basis[5],
                        basis[6], basis[7], basis[8],
                        tanV, tanH);
                sendActionToServer("photo_snap", snapPayload);
            }
        }
    }

    // ---- Mixin Render / Camera / Input / Pose Hooks ----

    @Override
    public boolean isViewfinderActive() {
        return viewfinderActive || remoteShootTripodId >= 0;
    }

    @Override
    public boolean isSelfieModeActive() {
        // Strictly driven by live selfieBlend so during RAISING / LOWERING Steve stays in forward 1st-person view!
        return viewfinderActive && activeTripodEntityId < 0 && selfieBlend > 0.05f;
    }

    @Override
    public boolean isTripodViewActive() {
        return viewfinderActive && activeTripodEntityId >= 0;
    }

    @Override
    public float getSelfieInputYawDeltaRad() {
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.field_1724 == null || !selfieKinematicsValid) {
            return (float) Math.PI;
        }
        float playerYaw = mc.field_1724.method_36454();
        return (float) Math.toRadians(wrapDeg(lastSelfieCameraYawDeg - playerYaw));
    }

    @Override
    public boolean shouldHideVanillaHud() {
        return viewfinderActive && (activeTripodEntityId >= 0 || evfRaiseProgress > 0.10f);
    }

    @Override
    public boolean shouldHideFirstPersonHand() {
        return viewfinderActive || remoteShootTripodId >= 0 || activeTripodEntityId >= 0;
    }

    @Override
    public void transformFirstPersonHand(class_4587 matrices, float tickDelta) {
        shellHandTransformSeen = true;
        if (!viewfinderActive || activeTripodEntityId >= 0 || matrices == null) return;
        float rp = Math.max(0.0f, Math.min(1.0f, evfRaiseProgress));
        if (rp <= 0.001f || rp >= 0.46f) return;

        class_310 mc = class_310.method_1551();
        boolean leftHand = (mc != null && mc.field_1724 != null) && isCameraHeldInLeftArm(mc.field_1724);
        float handSign = leftHand ? -1.0f : 1.0f; // +1 right hand, -1 left hand

        // Stage 1 (0.00..0.44): Smoothly glide 3D camera from lower-right hand into EXACT screen dead-center & dead-level!
        float lift = smoothstep(0.00f, 0.44f, rp);

        float tx = -0.34f * handSign * lift;
        float ty = 0.48f * lift;
        float tz = 0.24f * lift;
        matrices.method_46416(tx, ty, tz);
        matrices.method_22907(new Quaternionf()
                .rotateZ((float) Math.toRadians(10.5f * handSign * lift))
                .rotateX((float) Math.toRadians(4.0f * lift)));
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Math.max(0.0f, Math.min(1.0f, (x - e0) / Math.max(1e-5f, e1 - e0)));
        return t * t * (3.0f - 2.0f * t);
    }

    @Override
    public double modifyCameraFov(double originalFov, float tickDelta) {
        if (originalFov > 10.0 && originalFov < 170.0) {
            lastOriginalFovDeg = originalFov;
        }
        if (!isViewfinderActive()) return originalFov;
        if (remoteShootTripodId >= 0) return activeSettings.computeVerticalFovDeg();
        // Silky motorized power-zoom FOV (smoothFocalMm glides cleanly toward activeSettings.focalLengthMm!)
        double targetFov = CameraSettings.computeVerticalFovDeg(smoothFocalMm);
        if (activeTripodEntityId >= 0) return targetFov;

        // Silky 0.24s optical FOV glide when putting eye up to EVF (never harsh 1-frame snap!)
        if (viewfinderEnteredMs > 0L) {
            float t = Math.max(0.0f, Math.min(1.0f, (System.currentTimeMillis() - viewfinderEnteredMs) / 240.0f));
            if (t < 0.999f) {
                float ease = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
                return originalFov + (targetFov - originalFov) * ease;
            }
        }
        return targetFov;
    }

    @Override
    public float getActiveCameraRollDeg() {
        if (!isViewfinderActive()) return 0.0f;
        // Never tilt the player's normal outer world while raising/lowering — camera roll shows inside the LCD screen!
        if (activeTripodEntityId < 0 && remoteShootTripodId < 0 && evfRaiseProgress < 0.995f) {
            return 0.0f;
        }
        return liveActiveTotalRollDeg;
    }

    private void updateViewfinderFramingAndRollInput(class_310 mc) {
        long nowNs = System.nanoTime();
        float dt = (lastFramingInputNs == 0L) ? 0.016f : Math.min(0.08f, Math.max(0.0005f, (nowNs - lastFramingInputNs) / 1_000_000_000.0f));
        lastFramingInputNs = nowNs;

        if (mc == null || mc.field_1755 != null || mc.method_22683() == null) {
            if (framingDirty) {
                framingDirty = false;
                persistActiveCameraSettings();
            }
            resetKeyWasDown = false;
            cleanKeyWasDown = false;
            return;
        }
        long win = mc.method_22683().method_4490();
        if (win == 0L) return;

        boolean fine = GLFW.glfwGetKey(win, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS
                || GLFW.glfwGetKey(win, GLFW.GLFW_KEY_RIGHT_SHIFT) == GLFW.GLFW_PRESS;
        boolean changedNow = false;

        // 1. Selfie Mode Directional Arrow Framing (Up/Down/Left/Right with realistic bounded limits!)
        // (Camera roll is adjusted cleanly via Sneak + Scroll Wheel or the Hold-ALT slider!)
        if (activeSettings.selfieMode && activeTripodEntityId < 0) {
            boolean left = GLFW.glfwGetKey(win, GLFW.GLFW_KEY_LEFT) == GLFW.GLFW_PRESS;
            boolean right = GLFW.glfwGetKey(win, GLFW.GLFW_KEY_RIGHT) == GLFW.GLFW_PRESS;
            boolean up = GLFW.glfwGetKey(win, GLFW.GLFW_KEY_UP) == GLFW.GLFW_PRESS;
            boolean down = GLFW.glfwGetKey(win, GLFW.GLFW_KEY_DOWN) == GLFW.GLFW_PRESS;
            float yawRate = fine ? 18.0f : 44.0f;
            float pitchRate = fine ? 15.0f : 36.0f;
            if (left && !right) {
                activeSettings.selfieOffsetYawDeg = clampFloat(activeSettings.selfieOffsetYawDeg - yawRate * dt, -32.0f, 32.0f);
                changedNow = true;
            } else if (right && !left) {
                activeSettings.selfieOffsetYawDeg = clampFloat(activeSettings.selfieOffsetYawDeg + yawRate * dt, -32.0f, 32.0f);
                changedNow = true;
            }
            if (up && !down) {
                activeSettings.selfieOffsetPitchDeg = clampFloat(activeSettings.selfieOffsetPitchDeg - pitchRate * dt, -24.0f, 24.0f);
                changedNow = true;
            } else if (down && !up) {
                activeSettings.selfieOffsetPitchDeg = clampFloat(activeSettings.selfieOffsetPitchDeg + pitchRate * dt, -24.0f, 24.0f);
                changedNow = true;
            }
        }

        // 3. Instant Level, Framing & AF-Point Reset: '\' or Backspace
        boolean resetDown = GLFW.glfwGetKey(win, GLFW.GLFW_KEY_BACKSLASH) == GLFW.GLFW_PRESS
                || GLFW.glfwGetKey(win, GLFW.GLFW_KEY_BACKSPACE) == GLFW.GLFW_PRESS;
        if (resetDown && !resetKeyWasDown) {
            if (Math.abs(activeSettings.cameraRollDeg) > 0.1f
                    || Math.abs(activeSettings.selfieOffsetYawDeg) > 0.1f
                    || Math.abs(activeSettings.selfieOffsetPitchDeg) > 0.1f
                    || Math.abs(activeSettings.afPointX - 0.5f) > 0.01f
                    || Math.abs(activeSettings.afPointY - 0.5f) > 0.01f) {
                activeSettings.cameraRollDeg = 0.0f;
                activeSettings.selfieOffsetYawDeg = 0.0f;
                activeSettings.selfieOffsetPitchDeg = 0.0f;
                activeSettings.afPointX = 0.5f;
                activeSettings.afPointY = 0.5f;
                persistActiveCameraSettings();
                playClientLocalSound(CamBridge.SOUND_FOCUS_BEEP, 0.55f, 1.15f);
            }
            framingDirty = false;
        }
        resetKeyWasDown = resetDown;

        // 4. One-key Clean Viewfinder Mode Toggle ('H'): hides ALL viewfinder HUD/grids/bars/reticles!
        boolean cleanDown = GLFW.glfwGetKey(win, GLFW.GLFW_KEY_H) == GLFW.GLFW_PRESS;
        if (cleanDown && !cleanKeyWasDown) {
            toggleCleanViewfinder();
        }
        cleanKeyWasDown = cleanDown;

        if (changedNow) {
            framingDirty = true;
        } else if (framingDirty) {
            framingDirty = false;
            persistActiveCameraSettings();
        }
    }

    @Override
    public void onCameraUpdateTail(class_4184 camera, float tickDelta) {
        if (!(camera instanceof CamCameraAccess acc)) return;
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.field_1724 == null || mc.field_1687 == null) return;

        // 1. Remote tripod capture OR live Tripod Viewfinder
        int tripodId = (remoteShootTripodId >= 0) ? remoteShootTripodId : activeTripodEntityId;
        if (tripodId >= 0) {
            class_1297 ent = mc.field_1687.method_8469(tripodId);
            if (ent instanceof TripodEntity t) {
                long tNowTripod = System.nanoTime();
                float tdTripod = (lastTransitionNs == 0L) ? 0.016f : Math.min(0.055f, Math.max(0.0005f, (tNowTripod - lastTransitionNs) / 1_000_000_000.0f));
                lastTransitionNs = tNowTripod;
                if (viewfinderActive) {
                    if (mc.field_1690 != null && mc.field_1690.method_31044() != class_5498.field_26664) {
                        mc.field_1690.method_31043(class_5498.field_26664);
                    }
                    updateViewfinderFramingAndRollInput(mc);
                }
                float zoomA = 1.0f - (float) Math.exp(-12.5 * tdTripod);
                float rollA = 1.0f - (float) Math.exp(-11.5 * tdTripod);
                smoothFocalMm += (activeSettings.focalLengthMm - smoothFocalMm) * zoomA;
                smoothRollDeg += (activeSettings.cameraRollDeg - smoothRollDeg) * rollA;

                float rawTyaw = (remoteShootTripodId >= 0) ? t.getCamYaw() : mc.field_1724.method_5705(tickDelta);
                float rawTpitch = (remoteShootTripodId >= 0) ? t.getCamPitch() : mc.field_1724.method_5695(tickDelta);
                float tyaw = rawTyaw, tpitch = rawTpitch;
                if (remoteShootTripodId < 0) {
                    if (!smoothLookInitialized) {
                        smoothLookYaw = rawTyaw;
                        smoothLookPitch = rawTpitch;
                        smoothLookInitialized = true;
                    } else {
                        float tele = Math.max(0.0f, Math.min(1.0f, (smoothFocalMm - 35.0f) / 165.0f));
                        float lAlpha = 1.0f - (float) Math.exp(-(20.0 - 7.5 * tele) * tdTripod);
                        smoothLookYaw = smoothLookYaw + wrapDeg(rawTyaw - smoothLookYaw) * lAlpha;
                        smoothLookPitch = clampFloat(smoothLookPitch + (rawTpitch - smoothLookPitch) * lAlpha, -89.5f, 89.5f);
                    }
                    tyaw = smoothLookYaw;
                    tpitch = smoothLookPitch;
                }
                double yawRad = Math.toRadians(tyaw);
                double pitchRad = Math.toRadians(tpitch);
                double fwd = 0.16; // Place optical entrance pupil slightly in front of tripod center column
                double cx = t.method_23317() - Math.sin(yawRad) * Math.cos(pitchRad) * fwd;
                double cy = t.method_23318() + 1.36 - Math.sin(pitchRad) * fwd;
                double cz = t.method_23321() + Math.cos(yawRad) * Math.cos(pitchRad) * fwd;
                acc.cncam$setThirdPerson(true); // Render local player in the group shot!
                acc.cncam$setPos(cx, cy, cz);
                acc.cncam$setRotation(tyaw, tpitch);
                liveActiveTotalRollDeg = (remoteShootTripodId >= 0) ? activeSettings.cameraRollDeg : smoothRollDeg;
                applyCameraRoll(acc, liveActiveTotalRollDeg);
                return;
            }
        }

        if (!viewfinderActive) {
            liveActiveTotalRollDeg = 0.0f;
            return;
        }

        // Enforce FIRST_PERSON lock every render frame so F5 can never interrupt EVF / Selfie!
        if (mc.field_1690 != null && mc.field_1690.method_31044() != class_5498.field_26664) {
            mc.field_1690.method_31043(class_5498.field_26664);
        }

        // Sequential Multi-Stage Camera Animation State Machine:
        //   Forward Open : ANIM_RAISING (0.78s: lift -> LCD lights up -> push into EVF) -> ANIM_ACTIVE
        //   Selfie Open  : ANIM_RAISING (forward first!) -> ANIM_SWIVEL_TO_SELFIE (0.50s 180° swivel) -> ANIM_ACTIVE
        //   Forward Close: ANIM_LOWERING (0.62s: exit EVF -> LCD off -> lower to hand) -> exitViewfinderClient()
        //   Selfie Close : ANIM_CLOSING_SWIVEL (0.46s 180° swivel back) -> ANIM_LOWERING (0.62s) -> exitViewfinderClient()
        long tNowNs = System.nanoTime();
        float tDt = (lastTransitionNs == 0L) ? 0.016f : Math.min(0.055f, Math.max(0.0005f, (tNowNs - lastTransitionNs) / 1_000_000_000.0f));
        lastTransitionNs = tNowNs;

        switch (animStage) {
            case ANIM_SWIVEL_TO_SELFIE -> {
                evfRaiseProgress = 1.0f;
                setVanillaRenderHand(false);
                selfieBlend = Math.min(1.0f, selfieBlend + tDt / 0.50f);
                if (selfieBlend >= 0.999f) {
                    selfieBlend = 1.0f;
                    animStage = ANIM_ACTIVE;
                }
            }
            case ANIM_SWIVEL_TO_FORWARD -> {
                evfRaiseProgress = 1.0f;
                setVanillaRenderHand(false);
                selfieBlend = Math.max(0.0f, selfieBlend - tDt / 0.46f);
                if (selfieBlend <= 0.001f) {
                    selfieBlend = 0.0f;
                    animStage = ANIM_ACTIVE;
                    syncLocalPoseToServer();
                }
            }
            case ANIM_CLOSING_SWIVEL -> {
                evfRaiseProgress = 1.0f;
                setVanillaRenderHand(false);
                selfieBlend = Math.max(0.0f, selfieBlend - tDt / 0.46f);
                if (selfieBlend <= 0.001f) {
                    selfieBlend = 0.0f;
                    playNamedSound("camera_power", CamBridge.SOUND_FOCUS_BEEP, 0.78f, 0.85f, 0.36f);
                    exitViewfinderClient();
                    return;
                }
            }
            default -> {
                // ANIM_ACTIVE: keep steady
                evfRaiseProgress = 1.0f;
                setVanillaRenderHand(false);
                float targetSelfie = activeSettings.selfieMode ? 1.0f : 0.0f;
                if (Math.abs(selfieBlend - targetSelfie) > 0.01f) {
                    animStage = activeSettings.selfieMode ? ANIM_SWIVEL_TO_SELFIE : ANIM_SWIVEL_TO_FORWARD;
                }
            }
        }

        // 2. Update Real-Time Roll Tilt, Smooth Power-Zoom, Smooth Gimbal Roll & Subtle Fluid-Head View Smoothing
        updateViewfinderFramingAndRollInput(mc);
        updateHandheldCameraPhysics(mc, tickDelta);

        float zoomAlpha = 1.0f - (float) Math.exp(-12.5 * tDt);
        float rollAlpha = 1.0f - (float) Math.exp(-11.5 * tDt);
        smoothFocalMm += (activeSettings.focalLengthMm - smoothFocalMm) * zoomAlpha;
        smoothRollDeg += (activeSettings.cameraRollDeg - smoothRollDeg) * rollAlpha;

        float rawYaw = mc.field_1724.method_5705(tickDelta);
        float rawPitch = mc.field_1724.method_5695(tickDelta);
        float baseYaw = rawYaw;
        float basePitch = rawPitch;
        if (evfRaiseProgress < 0.995f || !smoothLookInitialized) {
            smoothLookYaw = rawYaw;
            smoothLookPitch = rawPitch;
            smoothLookInitialized = true;
        } else {
            // Subtle cinematic fluid-head pan/tilt smoothing (responsive, zero sluggish feel; heavier inertia at telephoto!)
            float tele = Math.max(0.0f, Math.min(1.0f, (smoothFocalMm - 35.0f) / 165.0f));
            float lookRate = 22.0f - 8.5f * tele; // 22/s at wide/normal, 13.5/s at 200mm telephoto
            float lookAlpha = 1.0f - (float) Math.exp(-lookRate * tDt);
            smoothLookYaw = smoothLookYaw + wrapDeg(rawYaw - smoothLookYaw) * lookAlpha;
            smoothLookPitch = clampFloat(smoothLookPitch + (rawPitch - smoothLookPitch) * lookAlpha, -89.5f, 89.5f);
            baseYaw = smoothLookYaw;
            basePitch = smoothLookPitch;
        }
        // Keep the player's eyes 100% steady during raise/lower (no head nod or world shake outside the camera!)
        float enterEase = (evfRaiseProgress >= 0.995f) ? 1.0f : 0.0f;
        float raiseDipY = 0.0f;
        float raisePitchOff = 0.0f;

        // 3. Hand-Mounted Telescopic Selfie Stick Mode (with smooth 180° swivel arc!) vs First-Person EVF Handheld Mode
        if (selfieBlend > 0.002f) {
            class_1657 p = mc.field_1724;
            // Use vanilla Camera.getPos() so MC 1.20.4's smooth crouch ease-in/ease-out is 100% preserved!
            class_243 eye = camera.method_19326();
            boolean leftHand = isCameraHeldInLeftArm(p);
            double handSign = leftHand ? -1.0 : 1.0; // +1 = right shoulder, -1 = left shoulder
            float u = selfieBlend * selfieBlend * (3.0f - 2.0f * selfieBlend); // smoothstep 0..1

            float bodyYaw = lerpAngleDeg(tickDelta, p.field_6220, p.field_6283);
            float relYaw = clampFloat(wrapDeg(baseYaw - bodyYaw), -68.0f, 68.0f);
            float clampedPitch = clampFloat(basePitch, -78.0f, 68.0f);

            double bodyRad = Math.toRadians(bodyYaw);
            double rightX = -Math.cos(bodyRad);
            double rightZ = -Math.sin(bodyRad);
            class_243 shoulder = new class_243(
                    eye.field_1352 + rightX * (0.335 * handSign),
                    eye.field_1351 - 0.33,
                    eye.field_1350 + rightZ * (0.335 * handSign)
            );

            float armPitchDeg = clampFloat(clampedPitch + 10.0f, -76.0f, 72.0f);
            double armYawRad = Math.toRadians(bodyYaw + relYaw);
            double armPitchRad = Math.toRadians(armPitchDeg);
            class_243 armUnit = new class_243(
                    -Math.sin(armYawRad) * Math.cos(armPitchRad),
                    -Math.sin(armPitchRad),
                    Math.cos(armYawRad) * Math.cos(armPitchRad)
            );
            class_243 gripPos = shoulder.method_1019(armUnit.method_1021(0.56));

            double stickPitchRad = Math.toRadians(clampedPitch);
            class_243 stickDir = new class_243(
                    -Math.sin(armYawRad) * Math.cos(stickPitchRad),
                    -Math.sin(stickPitchRad),
                    Math.cos(armYawRad) * Math.cos(stickPitchRad)
            );

            double desiredDist = Math.max(1.05, activeSettings.selfieDistance);
            double levelLift = 0.14 * Math.cos(stickPitchRad);
            class_243 idealCamPos = shoulder.method_1019(stickDir.method_1021(desiredDist)).method_1031(0.0, levelLift, 0.0);
            class_3965 clipHit = mc.field_1687.method_17742(new class_3959(
                    eye, idealCamPos, class_3959.class_3960.field_17558, class_3959.class_242.field_1348, p));
            class_243 camPos = idealCamPos;
            if (clipHit != null && clipHit.method_17783() != class_239.class_240.field_1333) {
                double hitDist = Math.max(0.70, eye.method_1022(clipHit.method_17784()) - 0.14);
                class_243 toIdeal = idealCamPos.method_1020(eye).method_1029();
                camPos = eye.method_1019(toIdeal.method_1021(hitDist));
            }

            // Target full-selfie lens position with shake
            double fullCamX = camPos.field_1352 + rightX * (liveShakePosX * 1.15);
            double fullCamY = camPos.field_1351 + (liveShakePosY * 1.15) + raiseDipY;
            double fullCamZ = camPos.field_1350 + rightZ * (liveShakePosX * 1.15);

            class_243 startCam = eye;
            if (activeSettings.showFpBody && mc.field_1687 != null) {
                double lookDownT = Math.max(0.0, Math.min(1.0, (basePitch - 15.0) / 55.0));
                double pushDist = 0.36 + 0.14 * lookDownT;
                class_243 pushed = new class_243(
                        eye.field_1352 - Math.sin(bodyRad) * pushDist,
                        eye.field_1351 - 0.03 * lookDownT,
                        eye.field_1350 + Math.cos(bodyRad) * pushDist
                );
                class_3965 startHit = mc.field_1687.method_17742(new class_3959(
                        eye, pushed, class_3959.class_3960.field_17558, class_3959.class_242.field_1348, p));
                if (startHit != null && startHit.method_17783() != class_239.class_240.field_1333) {
                    double safeD = Math.max(0.05, eye.method_1022(startHit.method_17784()) - 0.08);
                    class_243 sDir = pushed.method_1020(eye).method_1029();
                    pushed = eye.method_1019(sDir.method_1021(safeD));
                }
                startCam = pushed;
            }

            // Smooth outward swivel arc around holding-hand side during 180° transition (never clips through nose!)
            double arcOut = Math.sin(Math.PI * u) * 0.28 * handSign;
            double camX = startCam.field_1352 + (fullCamX - startCam.field_1352) * u + rightX * arcOut;
            double camY = startCam.field_1351 + raiseDipY + (fullCamY - (startCam.field_1351 + raiseDipY)) * u;
            double camZ = startCam.field_1350 + (fullCamZ - startCam.field_1350) * u + rightZ * arcOut;

            double dx = eye.field_1352 - fullCamX;
            double dy = (eye.field_1351 - 0.06) - fullCamY;
            double dz = eye.field_1350 - fullCamZ;
            double horiz = Math.max(1e-4, Math.hypot(dx, dz));
            float baseLookYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float baseLookPitch = (float) Math.toDegrees(-Math.atan2(dy, horiz));

            float selfieLookYaw = baseLookYaw + activeSettings.selfieOffsetYawDeg + liveShakeYawDeg * 1.1f;
            float selfieLookPitch = clampFloat(baseLookPitch + activeSettings.selfieOffsetPitchDeg + liveShakePitchDeg * 1.1f, -88.0f, 88.0f);

            // Smooth 180° sweep in the natural hand direction between forward (baseYaw) and selfie (selfieLookYaw)!
            float yawDelta = wrapDeg(selfieLookYaw - baseYaw);
            if (Math.abs(yawDelta) > 150.0f) {
                yawDelta = (float) (handSign * 180.0 + wrapDeg(selfieLookYaw - (baseYaw + 180.0f)));
            }
            float finalLookYaw = baseYaw + yawDelta * u;
            float finalLookPitch = clampFloat(basePitch + raisePitchOff + (selfieLookPitch - (basePitch + raisePitchOff)) * u, -88.0f, 88.0f);
            this.lastSelfieCameraYawDeg = finalLookYaw;

            double fYawRad = Math.toRadians(finalLookYaw);
            double fPitchRad = Math.toRadians(finalLookPitch);
            double lx = -Math.sin(fYawRad) * Math.cos(fPitchRad);
            double ly = -Math.sin(fPitchRad);
            double lz = Math.cos(fYawRad) * Math.cos(fPitchRad);
            double crx = -lz, crz = lx;
            double crLen = Math.hypot(crx, crz);
            if (crLen < 1e-4) {
                crx = rightX; crz = rightZ; crLen = 1.0;
            }
            crx /= crLen; crz /= crLen;
            double upX = -crz * ly;
            double upY = crz * lx - crx * lz;
            double upZ = crx * ly;

            selfieShoulderBase = shoulder;
            selfieBodyYawDeg = bodyYaw;
            selfieGripPos = gripPos;
            // Extend selfie stick mount steeply below the active frustum bottom edge (downOff/fwdOff > tanHalfV * 1.35)
            // while staying safely ahead of the 0.05m near clip plane -> solid black stick connects off-screen under the camera at ALL focal lengths (6mm..200mm)!
            double tanHalfVStick = 12.0 / Math.max(6.0, smoothFocalMm);
            double fwdOff = 0.085;
            double downOff = Math.max(0.11, fwdOff * tanHalfVStick * 1.35);
            selfieMountPos = new class_243(
                    camX + lx * fwdOff - upX * downOff,
                    camY + ly * fwdOff - upY * downOff,
                    camZ + lz * fwdOff - upZ * downOff
            );

            double toLensX = camX - eye.field_1352;
            double toLensY = camY - eye.field_1351;
            double toLensZ = camZ - eye.field_1350;
            double toLensHoriz = Math.max(1e-4, Math.hypot(toLensX, toLensZ));
            float lensWorldYaw = (float) Math.toDegrees(Math.atan2(-toLensX, toLensZ));
            float lensPitchDeg = (float) Math.toDegrees(-Math.atan2(toLensY, toLensHoriz));
            selfieHeadYawRad = (float) Math.toRadians(clampFloat(wrapDeg(lensWorldYaw - bodyYaw), -78.0f, 78.0f));
            selfieHeadPitchRad = (float) Math.toRadians(clampFloat(lensPitchDeg, -72.0f, 65.0f));
            selfieArmPitchRad = (float) (-Math.PI * 0.5 + Math.toRadians(armPitchDeg)) + liveShakePitchDeg * 0.012f;
            selfieArmYawRad = (float) Math.toRadians(relYaw);
            selfieKinematicsValid = true;

            liveActiveTotalRollDeg = (smoothRollDeg + liveShakeRollDeg * 1.25f) * enterEase;

            // Compute Exact Selfie Eye-AF 3D distance + Screen-Space Eye Projection (active when swiveled into selfie!)
            selfieEyeAfDist = (float) Math.max(0.45, Math.sqrt(dx * dx + dy * dy + dz * dz));
            double eyeFwd = dx * lx + dy * ly + dz * lz;
            if (u > 0.75f && eyeFwd > 0.1) {
                double eyeRight = dx * crx + dz * crz;
                double eyeUp = dx * upX + dy * upY + dz * upZ;
                double rollRad = Math.toRadians(liveActiveTotalRollDeg);
                double rc = Math.cos(rollRad), rs = Math.sin(rollRad);
                double rRight = eyeRight * rc - eyeUp * rs;
                double rUp = eyeRight * rs + eyeUp * rc;
                double tanHalfV = Math.tan(Math.toRadians(CameraSettings.computeVerticalFovDeg(smoothFocalMm) * 0.5));
                double tanHalfH = tanHalfV * activeSettings.getAspectRatio();
                float nx = (float) (rRight / Math.max(1e-4, eyeFwd * tanHalfH));
                float ny = (float) (rUp / Math.max(1e-4, eyeFwd * tanHalfV));
                selfieEyeScreenX = clampFloat(0.5f + nx * 0.5f, 0.06f, 0.94f);
                selfieEyeScreenY = clampFloat(0.5f - ny * 0.5f, 0.06f, 0.94f);
                selfieEyeVisible = (Math.abs(nx) <= 0.96f && Math.abs(ny) <= 0.96f);
            } else {
                selfieEyeVisible = false;
            }

            acc.cncam$setThirdPerson(activeSettings.showFpBody || u > 0.01f);
            acc.cncam$setPos(camX, camY, camZ);
            acc.cncam$setRotation(finalLookYaw, finalLookPitch);
            applyCameraRoll(acc, liveActiveTotalRollDeg);
        } else {
            selfieKinematicsValid = false;
            selfieEyeAfDist = -1.0f;
            selfieEyeVisible = false;
            boolean fullEvf = (evfRaiseProgress >= 0.995f);
            liveActiveTotalRollDeg = fullEvf ? (smoothRollDeg + liveShakeRollDeg) : 0.0f;
            if (fullEvf) {
                // Use vanilla Camera.getPos() so MC 1.20.4's smooth crouch ease-in/ease-out is 100% preserved!
                class_243 eyePos = camera.method_19326();
                if (activeSettings.showFpBody) {
                    // First-person lower-body view: push lens slightly forward of torso while hiding head & arms
                    acc.cncam$setThirdPerson(true);
                    float bodyYawNow = lerpAngleDeg(tickDelta, mc.field_1724.field_6220, mc.field_1724.field_6283);
                    double bodyRad = Math.toRadians(bodyYawNow);
                    double lookDownT = Math.max(0.0, Math.min(1.0, (basePitch - 15.0) / 55.0));
                    double pushDist = 0.36 + 0.14 * lookDownT;
                    class_243 targetCam = new class_243(
                            eyePos.field_1352 - Math.sin(bodyRad) * pushDist,
                            eyePos.field_1351 - 0.03 * lookDownT,
                            eyePos.field_1350 + Math.cos(bodyRad) * pushDist
                    );
                    if (mc.field_1687 != null) {
                        class_3965 hit = mc.field_1687.method_17742(new class_3959(
                                eyePos, targetCam, class_3959.class_3960.field_17558, class_3959.class_242.field_1348, mc.field_1724));
                        if (hit != null && hit.method_17783() != class_239.class_240.field_1333) {
                            double safeD = Math.max(0.05, eyePos.method_1022(hit.method_17784()) - 0.08);
                            class_243 dir = targetCam.method_1020(eyePos).method_1029();
                            targetCam = eyePos.method_1019(dir.method_1021(safeD));
                        }
                    }
                    acc.cncam$setPos(targetCam.field_1352, targetCam.field_1351, targetCam.field_1350);
                } else {
                    // Default normal mode: clean first-person EVF with own body hidden
                    acc.cncam$setThirdPerson(false);
                    acc.cncam$setPos(eyePos.field_1352, eyePos.field_1351, eyePos.field_1350);
                }
                acc.cncam$setRotation(baseYaw + liveShakeYawDeg, clampFloat(basePitch + liveShakePitchDeg, -89.0f, 89.0f));
                acc.cncam$moveBy(liveShakePosZ, liveShakePosY, liveShakePosX);
                applyCameraRoll(acc, liveActiveTotalRollDeg);
            }
        }
    }

    private static float wrapDeg(float deg) {
        float d = deg % 360.0f;
        if (d >= 180.0f) d -= 360.0f;
        if (d < -180.0f) d += 360.0f;
        return d;
    }

    private static float lerpAngleDeg(float delta, float start, float end) {
        return start + delta * wrapDeg(end - start);
    }

    private static float clampFloat(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    private void updateHandheldCameraPhysics(class_310 mc, float tickDelta) {
        long nowNs = System.nanoTime();
        float dt = (lastPhysicsNs == 0L) ? 0.016f : Math.min(0.08f, Math.max(0.0005f, (nowNs - lastPhysicsNs) / 1_000_000_000.0f));
        lastPhysicsNs = nowNs;

        float strength = activeSettings.handheldShake;
        if (strength <= 0.005f || mc.field_1724 == null || postProcessor.isDenoiseActive()) {
            liveShakePosX = liveShakePosY = liveShakePosZ = 0f;
            liveShakeYawDeg = liveShakePitchDeg = liveShakeRollDeg = 0f;
            return;
        }

        class_1657 p = mc.field_1724;
        class_243 vel = p.method_18798();
        float horizSpeed = (float) Math.hypot(vel.field_1352, vel.field_1350);
        boolean onGround = p.method_24828();
        boolean sprinting = p.method_5624();

        // Smooth speed & sprint envelope
        float envAlpha = 1.0f - (float) Math.exp(-dt * 12.0f);
        float normSpeed = Math.min(1.8f, horizSpeed / 0.22f); // ~1.0 walking, ~1.3-1.6 sprinting
        smoothSpeed += ((onGround ? normSpeed : normSpeed * 0.2f) - smoothSpeed) * envAlpha;
        smoothSprint += ((sprinting && onGround && horizSpeed > 0.14f ? 1.0f : 0.0f) - smoothSprint) * envAlpha;

        // 1. Landing & Jump Spring-Damper Physics (realistic heavy camera thud on landing!)
        if (onGround && !prevOnGround && prevVelY < -0.18f) {
            float impact = Math.min(1.5f, Math.abs(prevVelY) * 1.45f);
            landSpringVel -= impact * 2.4f; // Sharp downward dip impulse
        } else if (!onGround && prevOnGround && vel.field_1351 > 0.2f) {
            landSpringVel += 0.9f; // Subtle jump lift lag
        }
        prevOnGround = onGround;
        prevVelY = (float) vel.field_1351;

        float kSpring = 140.0f;
        float kDamp = 14.5f;
        float springAcc = -kSpring * landSpringPos - kDamp * landSpringVel;
        landSpringVel += springAcc * dt;
        landSpringPos += landSpringVel * dt;
        landSpringPos = Math.max(-0.22f, Math.min(0.18f, landSpringPos));

        // 2. Turn Inertia Banking Roll + Motion-Reactive Shake Envelope
        float curYaw = p.method_5705(tickDelta);
        float curPitch = p.method_5695(tickDelta);
        float yawRate = 0.0f;
        float pitchRate = 0.0f;
        if (hasPrevYaw) {
            float dyaw = curYaw - prevPlayerYaw;
            while (dyaw > 180.0f) dyaw -= 360.0f;
            while (dyaw < -180.0f) dyaw += 360.0f;
            yawRate = dyaw / Math.max(0.005f, dt);
            pitchRate = (curPitch - prevPlayerPitch) / Math.max(0.005f, dt);
        }
        prevPlayerYaw = curYaw;
        prevPlayerPitch = curPitch;
        hasPrevYaw = true;
        float targetTurnRoll = Math.max(-4.2f, Math.min(4.2f, yawRate * 0.011f));
        turnRollSpring += (targetTurnRoll - turnRollSpring) * (1.0f - (float) Math.exp(-dt * 9.0f));

        // 3. Shutter mechanical micro-kick decay
        shutterKickSpring *= (float) Math.exp(-dt * 26.0f);

        // 4. Tactical Crouch-to-Stabilize Handheld Breathing Envelope:
        //    - Standing / walking / running: continuous realistic handheld breathing + motion sway!
        //    - Crouching (Shift) & still: smoothly damps down to 0.0 (100% rock-steady still!)
        //      (~2.0s settle when crouching from standing/walking, ~1.0s settle after micro-adjusting aim while crouched)
        boolean sneaking = p.method_5715();
        boolean isMoving = (horizSpeed > 0.018f) || !onGround;
        boolean isTurning = (Math.abs(yawRate) > 6.5f) || (Math.abs(pitchRate) > 6.5f);
        if (!sneaking) {
            // Standing normally: always maintain natural handheld breathing sway
            lastShakeFromMove = true;
            handheldBreathEnv = Math.min(1.0f, handheldBreathEnv + dt * 3.5f);
        } else if (isMoving) {
            lastShakeFromMove = true;
            handheldBreathEnv = Math.min(1.0f, handheldBreathEnv + dt * 5.0f);
        } else if (isTurning) {
            lastShakeFromMove = false;
            handheldBreathEnv = Math.min(0.85f, handheldBreathEnv + dt * 4.5f);
        } else {
            // Crouched & completely stationary -> smoothly stabilize to 0.0!
            float settleSec = lastShakeFromMove ? 2.0f : 1.0f;
            handheldBreathEnv = Math.max(0.0f, handheldBreathEnv - dt / settleSec);
        }
        float breathScale = handheldBreathEnv * handheldBreathEnv * (3.0f - 2.0f * handheldBreathEnv);

        breathTime += dt;
        float teleScale = Math.max(0.85f, Math.min(2.6f, activeSettings.focalLengthMm / 45.0f));
        float breathPitch = (float) (Math.sin(breathTime * 2.15) * 0.58 + Math.sin(breathTime * 4.4 + 1.1) * 0.22) * teleScale * breathScale;
        float breathYaw   = (float) (Math.cos(breathTime * 1.75 + 0.7) * 0.48 + Math.sin(breathTime * 4.8) * 0.18) * teleScale * breathScale;
        float breathRoll  = (float) (Math.sin(breathTime * 1.55 + 2.3) * 0.72) * breathScale;

        // 5. Realistic Footstep Walk & Sprint Handheld Bounce + Dutch Roll
        float stepFreq = 7.4f + smoothSprint * 4.6f; // Faster heavy cadence while sprinting!
        walkPhase += dt * stepFreq * Math.min(1.35f, 0.45f + smoothSpeed * 0.75f);
        if (smoothSpeed < 0.03f) {
            // Keep phase bounded when idle
            walkPhase = walkPhase % 62.83185f;
        }
        float stepAmp = smoothSpeed * (1.0f + smoothSprint * 0.85f);
        // Vertical double-frequency step bounce (down-up per footstep)
        float bobY = (float) (-Math.abs(Math.sin(walkPhase)) * 0.052 + 0.026) * stepAmp;
        // Horizontal lateral hand sway (left-right alternating steps)
        float bobX = (float) (Math.cos(walkPhase) * 0.042) * stepAmp;
        // Fore-aft slight pump while sprinting
        float bobZ = (float) (Math.sin(walkPhase * 2.0f) * 0.020) * stepAmp * smoothSprint;

        // Rotational handheld sway during walking & sprinting
        float walkPitchDeg = (float) (Math.sin(walkPhase * 2.0f - 0.35f) * 1.35 + Math.cos(walkPhase) * 0.45) * stepAmp;
        float walkYawDeg   = (float) (Math.sin(walkPhase) * 0.95) * stepAmp;
        float walkRollDeg  = (float) (Math.cos(walkPhase) * (1.65 + smoothSprint * 1.55)) * stepAmp;

        // Combine all physical channels scaled by user's handheldShake slider
        liveShakePosX = bobX * strength;
        liveShakePosY = (bobY + landSpringPos * 0.55f) * strength;
        liveShakePosZ = bobZ * strength;
        liveShakeYawDeg = (breathYaw + walkYawDeg) * strength;
        liveShakePitchDeg = (breathPitch + walkPitchDeg + landSpringPos * 14.0f - shutterKickSpring * 0.45f) * strength;
        liveShakeRollDeg = (breathRoll + walkRollDeg + turnRollSpring + landSpringPos * 6.0f) * strength;
    }

    private static void applyCameraRoll(CamCameraAccess acc, float rollDeg) {
        if (Math.abs(rollDeg) < 0.1f) return;
        Quaternionf q = acc.cncam$getRotationQuat();
        if (q != null) {
            q.rotateZ((float) Math.toRadians(rollDeg));
        }
    }

    /**
     * Projects Minecraft's live Sun (or Moon at night) into normalized screen UV [0..1] (bottom-up GL)
     * plus 3D world-space sun direction and 360-degree volumetric visibility for Hybrid 2D + 3D Tyndall God Rays!
     * Returns float[10] = {uvX, uvY, screenVis, rCol, gCol, bCol, sunDirX, sunDirY, sunDirZ, volVis}.
     */
    private float[] computeSunScreenParams(class_310 mc, float tickDelta) {
        float[] out = new float[]{0.5f, 0.8f, 0.0f, 1.0f, 0.92f, 0.78f, 0.0f, 1.0f, 0.0f, 0.0f};
        if (mc == null || mc.field_1687 == null || mc.field_1773 == null) return out;
        class_4184 cam = mc.field_1773.method_19418();
        net.minecraft.class_276 fb = mc.method_1522();
        if (cam == null || fb == null || fb.field_1482 <= 0 || fb.field_1481 <= 0) return out;

        // Exact Minecraft celestial skyAngle from world timeOfDay (0=sunrise 6:00, 6000=noon, 12000=sunset, 18000=midnight)
        double tod = (mc.field_1687.method_8532() + tickDelta) % 24000.0;
        if (tod < 0.0) tod += 24000.0;
        double frac = (tod / 24000.0) - 0.25;
        if (frac < 0.0) frac += 1.0;
        double skyAngle = frac + (1.0 - (Math.cos(frac * Math.PI) + 1.0) * 0.5 - frac) / 3.0;
        double skyRad = skyAngle * Math.PI * 2.0;

        // Sun unit vector in MC world space (+X=East, -X=West, +Y=Up)
        double sx = -Math.sin(skyRad);
        double sy = Math.cos(skyRad);
        double sz = 0.0;

        boolean night = sy < -0.05;
        if (night) {
            sx = -sx;
            sy = -sy;
        }
        if (sy < -0.04) return out; // Below horizon

        float horizFade = (float) Math.max(0.0, Math.min(1.0, (sy + 0.04) / 0.22));

        // Golden-hour sunset/sunrise warmth vs crisp noon sun vs cool silver moonlight
        float rCol, gCol, bCol;
        if (night) {
            rCol = 0.58f; gCol = 0.74f; bCol = 1.08f;
        } else {
            float golden = (float) Math.max(0.0, Math.min(1.0, 1.0 - (sy / 0.38)));
            rCol = 1.00f + 0.18f * golden;
            gCol = 0.96f - 0.22f * golden;
            bCol = 0.88f - 0.44f * golden;
        }

        // Always populate 3D world-space Sun/Moon direction & 360-degree volumetric visibility (even when facing away!)
        out[3] = rCol;
        out[4] = gCol;
        out[5] = bCol;
        out[6] = (float) sx;
        out[7] = (float) sy;
        out[8] = (float) sz;
        out[9] = horizFade * (night ? 0.42f : 1.0f);

        float yaw = cam.method_19330();
        float pitch = cam.method_19329();
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        // Active camera forward, right, up unit basis
        double fx = -Math.sin(yawRad) * Math.cos(pitchRad);
        double fy = -Math.sin(pitchRad);
        double fz = Math.cos(yawRad) * Math.cos(pitchRad);

        double rx = -Math.cos(yawRad);
        double ry = 0.0;
        double rz = -Math.sin(yawRad);

        // Up = right × forward (verified: at yaw=0, r=(-1,0,0), f=(0,0,1) => r × f = (0,+1,0)!)
        double ux = ry * fz - rz * fy;
        double uy = rz * fx - rx * fz;
        double uz = rx * fy - ry * fx;
        double uLen = Math.max(1e-5, Math.sqrt(ux * ux + uy * uy + uz * uz));
        ux /= uLen; uy /= uLen; uz /= uLen;

        double fwdDot = sx * fx + sy * fy + sz * fz;
        if (fwdDot <= 0.08) return out; // Facing away -> 2D screenVis stays 0, 3D volVis stays active!

        double rightDot = sx * rx + sy * ry + sz * rz;
        double upDot = sx * ux + sy * uy + sz * uz;

        // Apply active camera roll to projected screen coords
        double rollRad = Math.toRadians(getActiveCameraRollDeg());
        double rc = Math.cos(rollRad), rs = Math.sin(rollRad);
        double rRight = rightDot * rc - upDot * rs;
        double rUp = rightDot * rs + upDot * rc;

        double vFovDeg = (evfRaiseProgress >= 0.995f || activeTripodEntityId >= 0)
                ? CameraSettings.computeVerticalFovDeg(smoothFocalMm)
                : lastOriginalFovDeg;
        double aspect = (double) fb.field_1482 / Math.max(1.0, fb.field_1481);
        double tanHalfV = Math.tan(Math.toRadians(Math.max(5.0, vFovDeg) * 0.5));
        double tanHalfH = tanHalfV * aspect;

        float uvX = (float) (0.5 + (rRight / Math.max(0.08, fwdDot * tanHalfH)) * 0.5);
        float uvY = (float) (0.5 + (rUp / Math.max(0.08, fwdDot * tanHalfV)) * 0.5);

        float angleFade = (float) Math.max(0.0, Math.min(1.0, (fwdDot - 0.08) / 0.45));
        float vis = horizFade * angleFade * (night ? 0.55f : 1.0f);

        out[0] = uvX;
        out[1] = uvY;
        out[2] = vis;
        return out;
    }

    /**
     * Builds the exact camera world-space orthonormal basis {camX, camY, camZ, rx, ry, rz, ux, uy, uz, fx, fy, fz, vFovDeg}
     * (including active camera roll!) for Hybrid Lumen-Style Screen-Space + 3D Voxel DDA Ray-Traced GI.
     */
    private float[] computeRtCameraBasis(class_310 mc) {
        if (mc == null || mc.field_1773 == null) return null;
        class_4184 cam = mc.field_1773.method_19418();
        if (cam == null) return null;
        class_243 pos = cam.method_19326();
        float yaw = cam.method_19330();
        float pitch = cam.method_19329();
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);

        double fx = -Math.sin(yawRad) * Math.cos(pitchRad);
        double fy = -Math.sin(pitchRad);
        double fz = Math.cos(yawRad) * Math.cos(pitchRad);

        double rx0 = -Math.cos(yawRad);
        double ry0 = 0.0;
        double rz0 = -Math.sin(yawRad);

        double ux0 = ry0 * fz - rz0 * fy;
        double uy0 = rz0 * fx - rx0 * fz;
        double uz0 = rx0 * fy - ry0 * fx;
        double uLen = Math.max(1e-5, Math.sqrt(ux0 * ux0 + uy0 * uy0 + uz0 * uz0));
        ux0 /= uLen; uy0 /= uLen; uz0 /= uLen;

        // Rotate right/up basis by q.rotateZ(+rollRad): local (-1,0,0) -> (-cos, -sin, 0) = cos*right0 - sin*up0!
        double rollRad = Math.toRadians(getActiveCameraRollDeg());
        double rc = Math.cos(rollRad), rs = Math.sin(rollRad);
        double rx = rx0 * rc - ux0 * rs;
        double ry = ry0 * rc - uy0 * rs;
        double rz = rz0 * rc - uz0 * rs;
        double ux = ux0 * rc + rx0 * rs;
        double uy = uy0 * rc + ry0 * rs;
        double uz = uz0 * rc + rz0 * rs;

        float vFovDeg = (float) ((evfRaiseProgress >= 0.995f || activeTripodEntityId >= 0)
                ? CameraSettings.computeVerticalFovDeg(smoothFocalMm)
                : lastOriginalFovDeg);
        return new float[]{
                (float) pos.field_1352, (float) pos.field_1351, (float) pos.field_1350,
                (float) rx, (float) ry, (float) rz,
                (float) ux, (float) uy, (float) uz,
                (float) fx, (float) fy, (float) fz,
                vFovDeg
        };
    }

    @Override
    public void onAfterWorldRender(float tickDelta) {
        class_310 mc = class_310.method_1551();
        if (mc == null) return;

        // Frame 0 of seamless remote/timer tripod capture: snapshot player's normal POV before switching camera!
        if (pendingRemoteShootTripodId >= 0 && remoteShootTripodId < 0) {
            int tid = pendingRemoteShootTripodId;
            pendingRemoteShootTripodId = -1;
            if (mc.field_1687 != null && mc.field_1687.method_8469(tid) instanceof TripodEntity t && !t.getCameraStack().method_7960()) {
                remoteShootHasMask = postProcessor.snapshotPlayerFramebuffer();
                activeSettings = PhotoMetadata.readCameraSettings(t.getCameraStack());
                remoteShootTripodId = tid;
                remoteShootWarmupFrames = 2;
            }
            return;
        }

        if (!isViewfinderActive()) return;

        // While raising/lowering the camera in front of Steve's eyes:
        //   rp < 0.45       : Camera is still lifting & LCD is powered off -> leave player's normal world 100% untouched!
        //   0.45 <= rp < .995: Render the camera's OWN zoomed/rolled/graded optical feed STRICTLY inside the rear LCD
        //                      screen rectangle (PiP), keeping the normal player gameplay world outside 100% untouched!
        //   rp >= 0.995     : Full-screen EVF!
        boolean fullScreenEvf = (activeTripodEntityId >= 0) || (remoteShootTripodId >= 0) || (evfRaiseProgress >= 0.995f);
        if (!fullScreenEvf && evfRaiseProgress < 0.43f) return;

        long nowFlashMs = System.currentTimeMillis();
        boolean waitingForFlashSync = (flashCaptureReadyAtMs > 0L) && (nowFlashMs < flashCaptureReadyAtMs);
        // Strictly hide Focus Peaking & Zebra stripes on any frame being captured into PNG/JPG/DNG!
        boolean capturingCleanFrame = (remoteShootTripodId >= 0)
                || postProcessor.isLongExposureActive()
                || postProcessor.isDenoiseActive()
                || (!waitingForFlashSync && (pendingInstantCapture || pendingLongExposureStart || pendingDenoiseStart));
        float flashBoost = 0.0f;
        if (!waitingForFlashSync && nowFlashMs < opticalFlashBoostUntilMs) {
            float maxFlash = activeSettings.flashBrightness / 15.0f;
            if (capturingCleanFrame) {
                flashBoost = maxFlash;
            } else {
                float rem = Math.max(0.0f, Math.min(1.0f, (opticalFlashBoostUntilMs - nowFlashMs) / 220.0f));
                flashBoost = maxFlash * rem * rem;
            }
        }
        float eyeAfOverride = (isSelfieModeActive() && selfieEyeVisible && selfieEyeAfDist > 0.3f) ? selfieEyeAfDist : -1.0f;
        float[] sunParams = (activeSettings.godRays > 0.004f) ? computeSunScreenParams(mc, tickDelta) : null;
        float[] rtBasis = (activeSettings.rtMode > 0 || activeSettings.godRays > 0.004f) ? computeRtCameraBasis(mc) : null;

        if (!fullScreenEvf) {
            net.minecraft.class_276 fb = mc.method_1522();
            if (fb == null || fb.field_1482 <= 0 || fb.field_1481 <= 0) return;
            int fbW = fb.field_1482;
            int fbH = fb.field_1481;
            float rp = Math.max(0.40f, Math.min(1.0f, evfRaiseProgress));
            float enterT = smoothstep(0.46f, 1.00f, rp);
            float scale = 0.42f + 0.58f * enterT;
            float shiftYNorm = 0.0f;

            int[] lcdFull = CameraPostProcessor.computeCropRect(fbW, fbH, 1.5f);
            int[] innerCrop = CameraPostProcessor.computeCropRect(lcdFull[2], lcdFull[3], activeSettings.getAspectRatio());
            int vw = Math.max(4, Math.round(innerCrop[2] * scale));
            int vh = Math.max(4, Math.round(innerCrop[3] * scale));
            int vx = Math.round((fbW - vw) * 0.5f);
            // Bottom-up OpenGL Y corresponding to GUI center (0.5 + shiftYNorm)
            int vy = Math.round((0.5f - shiftYNorm) * fbH - vh * 0.5f);

            double origFov = Math.max(20.0, Math.min(140.0, lastOriginalFovDeg));
            double camFov = CameraSettings.computeVerticalFovDeg(smoothFocalMm);
            double tanOrig = Math.tan(Math.toRadians(origFov * 0.5));
            double tanCam = Math.tan(Math.toRadians(Math.max(4.0, camFov) * 0.5));
            float previewZoom = (float) Math.max(1.0, Math.min(14.0, tanOrig / Math.max(1e-4, tanCam)));
            float previewRollRad = (float) Math.toRadians(activeSettings.cameraRollDeg);

            postProcessor.setLiveFocalMm(smoothFocalMm);
            postProcessor.applyLivePostProcess(activeSettings, config, measuredFocusDist, flashBoost, eyeAfOverride,
                    false, new int[]{vx, vy, vw, vh}, previewZoom, previewRollRad, sunParams, rtBasis);
            return;
        }

        postProcessor.setLiveFocalMm(remoteShootTripodId >= 0 ? activeSettings.focalLengthMm : smoothFocalMm);
        postProcessor.applyLivePostProcess(activeSettings, config, measuredFocusDist, flashBoost, eyeAfOverride,
                !capturingCleanFrame && !activeSettings.cleanViewfinder, null, 1.0f, 0.0f, sunParams, rtBasis);

        // Remote Tripod 2-frame warm-up & seamless zero-flash capture
        if (remoteShootTripodId >= 0) {
            if (remoteShootWarmupFrames > 0) {
                remoteShootWarmupFrames--;
                if (remoteShootHasMask) postProcessor.restorePlayerFramebuffer();
                return;
            }
            int tid = remoteShootTripodId;
            PhotoMetadata meta = buildCurrentPhotoMeta(mc);
            postProcessor.captureInstantFrame(activeSettings, config, storage, meta,
                    (m, jpg, png) -> onClientPhotoCaptured(m, jpg, png, tid));
            if (remoteShootHasMask) {
                postProcessor.restorePlayerFramebuffer();
                remoteShootHasMask = false;
            }
            remoteShootTripodId = -1;
            playClientLocalSound(CamBridge.SOUND_SHUTTER, 0.9f, 1.0f);
            return;
        }

        // Wait for X-sync flash light block to arrive before capturing the photo frame
        if (waitingForFlashSync) {
            return;
        }
        flashCaptureReadyAtMs = 0L;

        // Multi-frame linear-light shader denoise / 4K super-res burst stepping
        if (postProcessor.isDenoiseActive()) {
            postProcessor.stepDenoiseFrame(config, storage);
            return;
        }
        if (pendingDenoiseStart) {
            pendingDenoiseStart = false;
            int tid = activeTripodEntityId;
            PhotoMetadata meta = buildCurrentPhotoMeta(mc);
            int targetFrames = Math.max(activeSettings.getDenoiseFrameCount(), activeSettings.captureScaleIndex > 0 ? 4 : 1);
            postProcessor.beginDenoiseCapture(activeSettings, config, meta, targetFrames,
                    (m, jpg, png) -> onClientPhotoCaptured(m, jpg, png, tid));
            return;
        }

        // Long exposure frame stepping
        if (postProcessor.isLongExposureActive()) {
            postProcessor.stepLongExposureFrame(config, storage);
            return;
        }
        if (pendingLongExposureStart) {
            pendingLongExposureStart = false;
            int tid = activeTripodEntityId;
            PhotoMetadata meta = buildCurrentPhotoMeta(mc);
            postProcessor.beginLongExposure(activeSettings, config, meta,
                    (m, jpg, png) -> onClientPhotoCaptured(m, jpg, png, tid));
            return;
        }
        if (pendingInstantCapture) {
            pendingInstantCapture = false;
            int tid = activeTripodEntityId;
            PhotoMetadata meta = buildCurrentPhotoMeta(mc);
            postProcessor.captureInstantFrame(activeSettings, config, storage, meta,
                    (m, jpg, png) -> onClientPhotoCaptured(m, jpg, png, tid));
        }
    }

    @Override
    public void onHudRender(class_332 ctx, float tickDelta) {
        class_310 mc = class_310.method_1551();
        if (mc == null) return;

        if (viewfinderActive) {
            class_1799 cam = getClientHeldCameraStack();
            int count = cam.method_7960() ? 0 : PhotoMetadata.readPhotoList(cam).size();
            boolean hasSd = !cam.method_7960() && !PhotoMetadata.getInsertedSdCard(cam).method_7960();
            float cdSec = countdownEndMs > 0L ? Math.max(0f, (countdownEndMs - System.currentTimeMillis()) / 1000.0f) : 0f;
            boolean dialOpen = (mc.field_1755 instanceof ViewfinderDialScreen);
            boolean eyeAf = isSelfieModeActive() && activeSettings.autoFocus && selfieEyeVisible;
            float afDispX = eyeAf ? selfieEyeScreenX : activeSettings.afPointX;
            float afDispY = eyeAf ? selfieEyeScreenY : activeSettings.afPointY;
            float raiseAnim = (activeTripodEntityId >= 0) ? 1.0f : evfRaiseProgress;
            boolean lowering = (animStage == ANIM_LOWERING);
            boolean leftHand = (mc.field_1724 != null) && isCameraHeldInLeftArm(mc.field_1724);
            String swivelBanner = null;
            if (animStage == ANIM_SWIVEL_TO_SELFIE) {
                swivelBanner = "⟳ 翻转至自拍视角...";
            } else if (animStage == ANIM_SWIVEL_TO_FORWARD || animStage == ANIM_CLOSING_SWIVEL) {
                swivelBanner = "⟳ 翻转回正拍视角...";
            }
            float smoothRollDelta = (smoothRollDeg - activeSettings.cameraRollDeg) + liveShakeRollDeg;
            float evfWake = (activeTripodEntityId >= 0 || viewfinderEnteredMs <= 0L)
                    ? 1.0f
                    : Math.max(0.0f, Math.min(1.0f, (System.currentTimeMillis() - viewfinderEnteredMs) / 260.0f));
            hudRenderer.setEvfWakeProgress(evfWake);
            hudRenderer.renderViewfinder(ctx, mc, activeSettings, config, postProcessor, storage,
                    postProcessor.getEffectiveSmoothFocusDist(), smoothRollDelta, activeTripodEntityId >= 0, count, hasSd,
                    shutterFlashUntilMs, cdSec, lastToastMeta, lastToastUntilMs, dialOpen, eyeAf, afDispX, afDispY,
                    raiseAnim, lowering, leftHand, shellHandTransformSeen, swivelBanner,
                    cleanModeNoticeText, cleanModeNoticeUntilMs);
        } else {
            hudRenderer.renderCapturedToast(ctx, mc, config, storage, lastToastMeta, lastToastUntilMs);
        }
    }

    @Override
    public boolean onViewfinderKey(int key, int action) {
        if (!viewfinderActive) return false;
        if (key != GLFW.GLFW_KEY_LEFT_ALT && key != GLFW.GLFW_KEY_RIGHT_ALT) return false;
        class_310 mc = class_310.method_1551();
        if (mc == null) return true;
        if (action == GLFW.GLFW_PRESS) {
            if (mc.field_1755 == null) {
                mc.method_1507(new ViewfinderDialScreen(this, activeSettings, true));
            }
        } else if (action == GLFW.GLFW_RELEASE) {
            if (mc.field_1755 instanceof ViewfinderDialScreen dial && dial.isHoldAltMode()) {
                mc.method_1507(null);
            }
        }
        suppressAxiomAltWhileInViewfinder(mc);
        return true; // Consume ALT completely so Axiom never sees it while in camera viewfinder!
    }

    private static void suppressAxiomAltWhileInViewfinder(class_310 mc) {
        if (mc == null || !FabricLoader.getInstance().isModLoaded("axiom")) return;
        try {
            if (mc.field_1690 != null && mc.field_1690.field_1839 != null) {
                for (net.minecraft.class_304 kb : mc.field_1690.field_1839) {
                    if (kb == null) continue;
                    String id = kb.method_1431();
                    if (id != null && id.toLowerCase(Locale.ROOT).contains("axiom")) {
                        kb.method_23481(false);
                        while (kb.method_1436()) {}
                    }
                }
            }
        } catch (Throwable ignored) {}
        try {
            Class<?> cm = Class.forName("com.moulberry.axiom.ContextMenuManager");
            Object inst = cm.getMethod("getInstance").invoke(null);
            if (inst != null && Boolean.TRUE.equals(cm.getMethod("isActive").invoke(inst))) {
                cm.getMethod("close").invoke(inst);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public boolean onMouseScroll(double horizontal, double vertical) {
        if (!viewfinderActive) return false;
        if (Math.abs(vertical) < 1e-4) return true;
        class_310 mc = class_310.method_1551();
        boolean sneakDown = (mc != null && mc.field_1690 != null && mc.field_1690.field_1832.method_1434());
        if (sneakDown) {
            // Sneak + Scroll -> smooth clockwise / counter-clockwise camera Roll (-90..+90 deg)!
            activeSettings.cameraRollDeg = clampFloat(activeSettings.cameraRollDeg + (float) (vertical * 3.0f), -90.0f, 90.0f);
            persistActiveCameraSettings();
            playDialTickThrottled(0.32f, vertical > 0 ? 1.08f : 0.94f);
            return true;
        }
        // Normal Scroll -> Symmetric Logarithmic Photographic Focal Stops (6mm .. 200mm)
        int curIdx = CameraSettings.findNearestFocalStopIndex(activeSettings.focalLengthMm);
        int delta = (vertical > 0.0) ? Math.max(1, Math.min(3, (int) Math.round(vertical)))
                : Math.min(-1, Math.max(-3, (int) Math.round(vertical)));
        int nextIdx = Math.max(0, Math.min(CameraSettings.FOCAL_STOPS.length - 1, curIdx + delta));
        activeSettings.focalLengthMm = CameraSettings.FOCAL_STOPS[nextIdx];
        activeSettings.clampAll();
        persistActiveCameraSettings();
        if (nextIdx != curIdx) {
            playZoomSound(nextIdx > curIdx, activeSettings.focalLengthMm);
        }
        return true;
    }

    @Override
    public boolean onMouseButton(int button, int action, int mods) {
        if (!viewfinderActive) return false;
        // NEVER swallow GLFW_RELEASE, otherwise Minecraft's useKey/attackKey stays stuck pressed!
        if (action == GLFW.GLFW_RELEASE) {
            releaseMouseKeys();
            return false;
        }
        if (action != GLFW.GLFW_PRESS) return true;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (evfRaiseProgress < 0.85f || animStage == ANIM_LOWERING || animStage == ANIM_CLOSING_SWIVEL) return true;
            triggerShutterFromClient();
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            if (evfRaiseProgress < 0.85f) return true;
            // Half-press / Middle-click: Lock focus at current exact smooth focus distance (MF-LOCK) or toggle back to AF!
            if (activeSettings.autoFocus) {
                activeSettings.autoFocus = false;
                activeSettings.manualFocusDist = Math.max(0.5f, Math.min(512.0f, postProcessor.getEffectiveSmoothFocusDist()));
                playClientLocalSound(CamBridge.SOUND_FOCUS_BEEP, 0.7f, 1.22f);
            } else {
                activeSettings.autoFocus = true;
                playClientLocalSound(CamBridge.SOUND_FOCUS_BEEP, 0.55f, 0.92f);
            }
            persistActiveCameraSettings();
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            long now = System.currentTimeMillis();
            if (now - lastViewfinderToggleMs < 240L) return true;
            lastViewfinderToggleMs = now;
            if (animStage == ANIM_LOWERING) {
                animStage = ANIM_RAISING;
                lcdPowerBeepPlayed = (evfRaiseProgress >= 0.45f);
            } else if (animStage == ANIM_CLOSING_SWIVEL) {
                animStage = ANIM_SWIVEL_TO_SELFIE;
            } else {
                requestSmoothExitViewfinder();
            }
            return true;
        }
        return false;
    }

    private static boolean isCameraHeldInLeftArm(class_1657 player) {
        if (player == null) return false;
        boolean mainIsLeft = (player.method_6068() == net.minecraft.class_1306.field_6182);
        if (player.method_6047().method_7909() == CamBridge.ITEM_CAMERA) return mainIsLeft;
        if (player.method_6079().method_7909() == CamBridge.ITEM_CAMERA) return !mainIsLeft;
        return false;
    }

    @Override
    public float getModelPartAlpha(Object part) {
        if (part == null || !viewfinderActive || activeTripodEntityId >= 0) return 1.0f;
        if (selfieBlend <= 0.002f || selfieBlend >= 0.998f) return 1.0f;
        Float a = localPartAlphas.get(part);
        return a != null ? a : 1.0f;
    }

    private static void setAllPlayerPartsVisible(class_572<?> model, boolean visible) {
        model.field_3398.field_3665 = visible;
        model.field_3394.field_3665 = visible;
        model.field_3391.field_3665 = visible;
        model.field_3401.field_3665 = visible;
        model.field_27433.field_3665 = visible;
        model.field_3392.field_3665 = visible;
        model.field_3397.field_3665 = visible;
        if (model instanceof net.minecraft.class_591<?> pm) {
            pm.field_3483.field_3665 = visible;
            pm.field_3484.field_3665 = visible;
            pm.field_3486.field_3665 = visible;
            pm.field_3482.field_3665 = visible;
            pm.field_3479.field_3665 = visible;
        }
    }

    @Override
    public void applyBipedCameraPose(class_1657 player, class_572<?> model) {
        if (player == null || model == null) return;
        // NEVER detach/pause parts in EMF! Always keep head & arms 100% welded to body.tx/ty/tz!
        EmfCameraPoseBridge.ensureAllPartsConnected(player);

        int pose = getPlayerPoseMode(player.method_5667());
        class_310 mc = class_310.method_1551();
        boolean isLocal = (mc != null && mc.field_1724 == player);
        if (!isLocal) {
            localPartAlphas.clear();
            setAllPlayerPartsVisible(model, true);
        } else {
            localPartAlphas.clear();
            if (viewfinderActive && activeTripodEntityId < 0) {
                pose = activeSettings.selfieMode ? CamBridge.POSE_SELFIE : CamBridge.POSE_VIEWFINDER;
            }
        }

        boolean fpLowerBodyOnly = (isLocal && isFirstPersonBodyOnlyActive());
        boolean transitioningSelfie = (isLocal && viewfinderActive && activeTripodEntityId < 0
                && selfieBlend > 0.002f && selfieBlend < 0.998f);

        if (transitioningSelfie) {
            setAllPlayerPartsVisible(model, true);
            float u = selfieBlend * selfieBlend * (3.0f - 2.0f * selfieBlend);
            float t = clampFloat((u - 0.04f) / 0.68f, 0.0f, 1.0f);
            float fadeAlpha = t * t * (3.0f - 2.0f * t);
            localPartAlphas.put(model.field_3398, fadeAlpha);
            localPartAlphas.put(model.field_3394, fadeAlpha);
            localPartAlphas.put(model.field_3401, fadeAlpha);
            localPartAlphas.put(model.field_27433, fadeAlpha);
            if (model instanceof net.minecraft.class_591<?> pm) {
                localPartAlphas.put(pm.field_3484, fadeAlpha);
                localPartAlphas.put(pm.field_3486, fadeAlpha);
            }
            if (!activeSettings.showFpBody) {
                localPartAlphas.put(model.field_3391, fadeAlpha);
                localPartAlphas.put(model.field_3392, fadeAlpha);
                localPartAlphas.put(model.field_3397, fadeAlpha);
                if (model instanceof net.minecraft.class_591<?> pm) {
                    localPartAlphas.put(pm.field_3483, fadeAlpha);
                    localPartAlphas.put(pm.field_3482, fadeAlpha);
                    localPartAlphas.put(pm.field_3479, fadeAlpha);
                }
            }
        } else if (fpLowerBodyOnly) {
            // Normal shooting mode with showFpBody ON: hide head, hat, and arms/sleeves; keep torso & legs visible!
            setAllPlayerPartsVisible(model, true);
            model.field_3398.field_3665 = false;
            model.field_3394.field_3665 = false;
            model.field_3401.field_3665 = false;
            model.field_27433.field_3665 = false;
            if (model instanceof net.minecraft.class_591<?> pm) {
                pm.field_3484.field_3665 = false;
                pm.field_3486.field_3665 = false;
            }
        } else if (isLocal) {
            setAllPlayerPartsVisible(model, true);
        }
        if (pose == CamBridge.POSE_NONE) return;

        boolean leftHand = isCameraHeldInLeftArm(player);
        boolean emfAnimated = EmfCameraPoseBridge.isModelAnimatedByEmf(model);

        if (emfAnimated) {
            // Let EMF / FA+Player run its FULL animation pass first (body, head, blinking face, arms, sleeves, legs)
            // so all tx/ty/tz neck & shoulder welds are 100% intact, then apply ONLY additive rotation deltas on top!
            EmfCameraPoseBridge.runEmfAnimationPassNow(model);
            applyEmfAdditiveCameraPose(player, model, pose, leftHand, mc);
        } else {
            applyVanillaCameraPose(player, model, pose, leftHand, mc);
        }
        if (transitioningSelfie) {
            setAllPlayerPartsVisible(model, true);
        } else if (fpLowerBodyOnly) {
            // Re-enforce after EMF animation pass!
            setAllPlayerPartsVisible(model, true);
            model.field_3398.field_3665 = false;
            model.field_3394.field_3665 = false;
            model.field_3401.field_3665 = false;
            model.field_27433.field_3665 = false;
            if (model instanceof net.minecraft.class_591<?> pm) {
                pm.field_3484.field_3665 = false;
                pm.field_3486.field_3665 = false;
            }
        }
    }

    /**
     * Additive post-EMF pose adapter for FA+Player and other EMF action resource packs:
     * NEVER touches pivotX/pivotY/pivotZ (tx/ty/tz) or roll, keeping neck, shoulders & blinking eyes 100% connected!
     */
    private void applyEmfAdditiveCameraPose(class_1657 player, class_572<?> model, int pose, boolean leftHand, class_310 mc) {
        if (pose == CamBridge.POSE_VIEWFINDER || pose == CamBridge.POSE_TRIPOD) {
            float headPitch = model.field_3398.field_3654;
            float headYaw = model.field_3398.field_3675;
            boolean tripodGrip = (pose == CamBridge.POSE_TRIPOD);
            // Tripod grip: both hands reach forward onto the tripod pan handle & camera body!
            float targetRightPitch = tripodGrip ? (-1.12f + headPitch * 0.45f) : (-1.55f + headPitch * 0.85f);
            float targetRightYaw   = tripodGrip ? (-0.22f + headYaw * 0.40f)   : (-0.32f + headYaw * 0.65f);
            float targetLeftPitch  = tripodGrip ? (-1.04f + headPitch * 0.45f) : (-1.48f + headPitch * 0.85f);
            float targetLeftYaw    = tripodGrip ? (0.28f + headYaw * 0.40f)    : (0.42f + headYaw * 0.65f);

            float dRp = (targetRightPitch + clampFloat(model.field_3401.field_3654, -0.18f, 0.18f) * 0.30f) - model.field_3401.field_3654;
            float dRy = (targetRightYaw   + clampFloat(model.field_3401.field_3675, -0.15f, 0.15f) * 0.30f) - model.field_3401.field_3675;
            float dLp = (targetLeftPitch  + clampFloat(model.field_27433.field_3654, -0.18f, 0.18f) * 0.30f) - model.field_27433.field_3654;
            float dLy = (targetLeftYaw    + clampFloat(model.field_27433.field_3675, -0.15f, 0.15f) * 0.30f) - model.field_27433.field_3675;

            model.field_3401.field_3654 += dRp;
            model.field_3401.field_3675 += dRy;
            model.field_27433.field_3654 += dLp;
            model.field_27433.field_3675 += dLy;
            if (model instanceof net.minecraft.class_591<?> pm) {
                pm.field_3484.field_3654 += dRp;
                pm.field_3484.field_3675 += dRy;
                pm.field_3486.field_3654 += dLp;
                pm.field_3486.field_3675 += dLy;
            }
            return;
        }

        if (pose == CamBridge.POSE_SELFIE) {
            boolean isLocal = (mc != null && mc.field_1724 == player && selfieKinematicsValid);
            float targetArmPitch;
            float targetArmYaw;
            if (isLocal) {
                targetArmPitch = selfieArmPitchRad;
                targetArmYaw = selfieArmYawRad;

                // Additive head rotation toward the 3D selfie lens while preserving FA+Player's neck weld, roll & breathing!
                float dHeadPitch = (selfieHeadPitchRad - model.field_3398.field_3654) * 0.88f;
                float dHeadYaw   = (selfieHeadYawRad   - model.field_3398.field_3675) * 0.88f;
                model.field_3398.field_3654 += dHeadPitch;
                model.field_3398.field_3675 += dHeadYaw;
                // Sync headwear rotation deltas only (keep FA+Player's exact pivot weld!)
                model.field_3394.field_3654 += dHeadPitch;
                model.field_3394.field_3675 += dHeadYaw;
            } else {
                float bodyYaw = player.field_6283;
                float relYawDeg = clampFloat(wrapDeg(player.method_36454() - bodyYaw), -68.0f, 68.0f);
                float clampedPitchDeg = clampFloat(player.method_36455(), -78.0f, 68.0f);
                float armPitchDeg = clampFloat(clampedPitchDeg + 10.0f, -76.0f, 72.0f);
                targetArmPitch = (float) (-Math.PI * 0.5 + Math.toRadians(armPitchDeg));
                targetArmYaw = (float) Math.toRadians(relYawDeg);
            }

            // Additive arm rotation on top of FA+Player's live animated arm (keep shoulder tx/ty/tz weld & roll 100% intact!)
            net.minecraft.class_630 activeArm = leftHand ? model.field_27433 : model.field_3401;
            float keepSwayPitch = clampFloat(activeArm.field_3654, -0.22f, 0.22f) * 0.35f;
            float keepSwayYaw   = clampFloat(activeArm.field_3675, -0.18f, 0.18f) * 0.35f;
            float dArmPitch = (targetArmPitch + keepSwayPitch) - activeArm.field_3654;
            float dArmYaw   = (targetArmYaw   + keepSwayYaw)   - activeArm.field_3675;
            activeArm.field_3654 += dArmPitch;
            activeArm.field_3675 += dArmYaw;

            if (model instanceof net.minecraft.class_591<?> pm) {
                net.minecraft.class_630 sleeve = leftHand ? pm.field_3486 : pm.field_3484;
                sleeve.field_3654 += dArmPitch;
                sleeve.field_3675 += dArmYaw;
            }

            // Dynamically track FA+Player's live moving shoulder pivot + final arm angle so the 3D selfie stick stays glued to the fist!
            if (isLocal && selfieShoulderBase != null) {
                float vanillaPx = leftHand ? 5.0f : -5.0f;
                double pxScale = 0.0625 * 0.9375;
                double dmx = (activeArm.field_3657 - vanillaPx) * pxScale;
                double dmy = (activeArm.field_3656 - 2.0f) * pxScale;
                double dmz = (activeArm.field_3655) * pxScale;

                double bodyRad = Math.toRadians(selfieBodyYawDeg);
                double rightX = -Math.cos(bodyRad), rightZ = -Math.sin(bodyRad);
                double fwdX = -Math.sin(bodyRad), fwdZ = Math.cos(bodyRad);

                double sx = selfieShoulderBase.field_1352 - rightX * dmx - fwdX * dmz;
                double sy = selfieShoulderBase.field_1351 - dmy;
                double sz = selfieShoulderBase.field_1350 - rightZ * dmx - fwdZ * dmz;

                double finalYawRad = bodyRad + activeArm.field_3675;
                double finalPitchRad = activeArm.field_3654 + Math.PI * 0.5;
                double ux = -Math.sin(finalYawRad) * Math.cos(finalPitchRad);
                double uy = -Math.sin(finalPitchRad);
                double uz = Math.cos(finalYawRad) * Math.cos(finalPitchRad);
                selfieGripPos = new class_243(sx + ux * 0.56, sy + uy * 0.56, sz + uz * 0.56);
            }
        }
    }

    /**
     * Direct pose for vanilla Minecraft (when no EMF action resource pack is active).
     */
    private void applyVanillaCameraPose(class_1657 player, class_572<?> model, int pose, boolean leftHand, class_310 mc) {
        if (pose == CamBridge.POSE_VIEWFINDER || pose == CamBridge.POSE_TRIPOD) {
            float headPitch = model.field_3398.field_3654;
            float headYaw = model.field_3398.field_3675;
            boolean tripodGrip = (pose == CamBridge.POSE_TRIPOD);
            model.field_3401.field_3654 = tripodGrip ? (-1.12f + headPitch * 0.45f) : (-1.55f + headPitch * 0.85f);
            model.field_3401.field_3675 = tripodGrip ? (-0.22f + headYaw * 0.40f)   : (-0.32f + headYaw * 0.65f);
            model.field_3401.field_3674 = 0.0f;
            model.field_27433.field_3654 = tripodGrip ? (-1.04f + headPitch * 0.45f) : (-1.48f + headPitch * 0.85f);
            model.field_27433.field_3675 = tripodGrip ? (0.28f + headYaw * 0.40f)    : (0.42f + headYaw * 0.65f);
            model.field_27433.field_3674 = 0.0f;
            if (model instanceof net.minecraft.class_591<?> pm) {
                pm.field_3484.method_17138(model.field_3401);
                pm.field_3486.method_17138(model.field_27433);
            }
        } else if (pose == CamBridge.POSE_SELFIE) {
            boolean isLocal = (mc != null && mc.field_1724 == player && selfieKinematicsValid);
            float armPitch;
            float armYaw;
            if (isLocal) {
                armPitch = selfieArmPitchRad;
                armYaw = selfieArmYawRad;
                model.field_3398.field_3654 = selfieHeadPitchRad;
                model.field_3398.field_3675 = selfieHeadYawRad;
                model.field_3398.field_3674 = 0.0f;
                model.field_3394.method_17138(model.field_3398);
            } else {
                float bodyYaw = player.field_6283;
                float relYawDeg = clampFloat(wrapDeg(player.method_36454() - bodyYaw), -68.0f, 68.0f);
                float clampedPitchDeg = clampFloat(player.method_36455(), -78.0f, 68.0f);
                float armPitchDeg = clampFloat(clampedPitchDeg + 10.0f, -76.0f, 72.0f);
                armPitch = (float) (-Math.PI * 0.5 + Math.toRadians(armPitchDeg));
                armYaw = (float) Math.toRadians(relYawDeg);
            }

            net.minecraft.class_630 activeArm = leftHand ? model.field_27433 : model.field_3401;
            activeArm.field_3654 = armPitch;
            activeArm.field_3675 = armYaw;
            activeArm.field_3674 = 0.0f;

            if (model instanceof net.minecraft.class_591<?> pm) {
                if (leftHand) pm.field_3486.method_17138(model.field_27433);
                else pm.field_3484.method_17138(model.field_3401);
            }
        }
    }

    @Override
    public int getPlayerPoseMode(UUID uuid) {
        class_310 mc = class_310.method_1551();
        if (mc != null && mc.field_1724 != null && mc.field_1724.method_5667().equals(uuid) && viewfinderActive) {
            if (activeTripodEntityId >= 0) return CamBridge.POSE_TRIPOD;
            return isSelfieModeActive() ? CamBridge.POSE_SELFIE : CamBridge.POSE_VIEWFINDER;
        }
        return playerPoseModes.getOrDefault(uuid, CamBridge.POSE_NONE);
    }

    // ---- Networking (C2S & S2C) ----

    public void sendActionToServer(String action, String payload) {
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.method_1562() == null) return;
        class_2540 buf = PacketByteBufs.create();
        buf.method_10814(action);
        buf.method_10814(payload == null ? "" : payload);
        ClientPlayNetworking.send(CamBridge.C2S_ACTION, buf);
    }

    private void sendActionToClient(class_3222 target, String action, String payload) {
        if (target == null) return;
        class_2540 buf = PacketByteBufs.create();
        buf.method_10814(action);
        buf.method_10814(payload == null ? "" : payload);
        ServerPlayNetworking.send(target, CamBridge.S2C_ACTION, buf);
    }

    @Override
    public void onServerReceivePhotoChunk(class_3222 player, String photoId, int chunkIndex, int totalChunks, byte[] data, String metaJson) {
        storage.handleServerChunk(player.method_5682(), player, photoId, chunkIndex, totalChunks, data, metaJson, null);
    }

    @Override
    public void onClientReceivePhotoChunk(String photoId, int chunkIndex, int totalChunks, byte[] data) {
        storage.handleClientChunk(photoId, chunkIndex, totalChunks, data);
    }

    @Override
    public void onServerReceiveAction(class_3222 player, String action, String payload) {
        if (player == null) return;
        MinecraftServer server = player.method_5682();

        switch (action) {
            case "pose" -> {
                String[] parts = payload.split(",");
                int mode = 0;
                float sDist = 1.05f, focal = 35.0f;
                int bStyle = 0;
                try {
                    mode = Integer.parseInt(parts[0].trim());
                    if (parts.length >= 2) sDist = Float.parseFloat(parts[1].trim());
                    if (parts.length >= 3) focal = Float.parseFloat(parts[2].trim());
                    if (parts.length >= 4) bStyle = Integer.parseInt(parts[3].trim());
                } catch (Throwable ignored) {}
                if (mode == CamBridge.POSE_NONE) {
                    playerPoseModes.remove(player.method_5667());
                    remoteCamStates.remove(player.method_5667());
                } else {
                    playerPoseModes.put(player.method_5667(), mode);
                    RemoteCamState st = remoteCamStates.computeIfAbsent(player.method_5667(), k -> new RemoteCamState());
                    st.pose = mode; st.selfieDist = sDist; st.focalMm = focal; st.bodyStyle = bStyle;
                }
                if (server != null) {
                    String msg = String.format(Locale.US, "%s:%d,%.2f,%.1f,%d", player.method_5667(), mode, sDist, focal, bStyle);
                    for (class_3222 other : server.method_3760().method_14571()) {
                        sendActionToClient(other, "pose_sync", msg);
                    }
                }
            }
            case "photo_snap" -> notifyTouchBoomCameraPhoto(player, payload);
            case "req_photo" -> storage.sendPhotoToClient(server, player, payload);
            case "flash" -> {
                String[] p = payload.split(",");
                if (p.length >= 5) {
                    try {
                        int lvl = (p.length >= 6) ? Integer.parseInt(p[5]) : 15;
                        spawnVoxelFlashLight(player,
                                Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]),
                                Float.parseFloat(p[3]), Float.parseFloat(p[4]), lvl);
                    } catch (Throwable ignored) {}
                }
            }
            case "record_photo_meta" -> {
                int sep = payload.indexOf('|');
                if (sep > 0) {
                    int tid = -1;
                    try { tid = Integer.parseInt(payload.substring(0, sep)); } catch (Throwable ignored) {}
                    PhotoMetadata meta = PhotoMetadata.fromJson(payload.substring(sep + 1));
                    if (tid >= 0) {
                        class_1297 ent = player.method_37908().method_8469(tid);
                        if (ent instanceof TripodEntity t && !t.getCameraStack().method_7960()) {
                            class_1799 cam = t.getCameraStack().method_7972();
                            PhotoMetadata.appendPhoto(cam, meta, config.sdCardCapacity);
                            t.setCameraStack(cam);
                        }
                    } else {
                        class_1799 cam = findServerHeldCamera(player);
                        if (!cam.method_7960()) {
                            PhotoMetadata.appendPhoto(cam, meta, config.sdCardCapacity);
                        }
                    }
                }
            }
            case "print_photo" -> {
                PhotoMetadata meta = PhotoMetadata.fromJson(payload);
                if (meta.photoId == null || meta.photoId.isBlank()) return;
                giveOrDrop(player, meta.createPhotographStack());
                player.method_7353(class_2561.method_43470("§a[实体照片] 已冲印并放入背包！"), true);
            }
            case "delete_photo" -> {
                class_1799 cam = findServerHeldCamera(player);
                if (!cam.method_7960()) {
                    PhotoMetadata.deletePhoto(cam, payload);
                }
            }
            case "insert_sd" -> {
                class_1799 cam = findServerHeldCamera(player);
                if (cam.method_7960()) return;
                if (!PhotoMetadata.getInsertedSdCard(cam).method_7960()) return;
                class_1661 inv = player.method_31548();
                for (int i = 0; i < inv.method_5439(); i++) {
                    class_1799 s = inv.method_5438(i);
                    if (s.method_7909() == CamBridge.ITEM_SD_CARD) {
                        PhotoMetadata.setInsertedSdCard(cam, s.method_7972());
                        inv.method_5447(i, class_1799.field_8037);
                        player.method_7353(class_2561.method_43470("§a[SD卡] 已插入微单相机存储卡槽！"), true);
                        return;
                    }
                }
                player.method_7353(class_2561.method_43470("§e[SD卡] 背包里没有找到 SD 存储卡。"), true);
            }
            case "eject_sd" -> {
                class_1799 cam = findServerHeldCamera(player);
                if (cam.method_7960()) return;
                class_1799 sd = PhotoMetadata.getInsertedSdCard(cam);
                if (!sd.method_7960()) {
                    PhotoMetadata.setInsertedSdCard(cam, class_1799.field_8037);
                    giveOrDrop(player, sd);
                    player.method_7353(class_2561.method_43470("§e[SD卡] 已弹出存储卡并放回背包！"), true);
                }
            }
            case "album_add" -> {
                PhotoAlbumBlockEntity placedBe = null;
                PhotoAlbumEntity placedEnt = null;
                class_1799 album = class_1799.field_8037;
                if (payload != null && payload.startsWith("block:")) {
                    class_2338 bp = parseBlockPos(payload.substring(6));
                    if (bp != null && player.method_37908().method_8321(bp) instanceof PhotoAlbumBlockEntity be) {
                        placedBe = be;
                        album = be.getAlbumStack().method_7972();
                    }
                } else if (payload != null && !payload.isBlank()) {
                    try {
                        int eid = Integer.parseInt(payload.trim());
                        if (eid >= 0 && player.method_37908().method_8469(eid) instanceof PhotoAlbumEntity ae) {
                            placedEnt = ae;
                            album = ae.getAlbumStack().method_7972();
                        }
                    } catch (Throwable ignored) {}
                }
                if (placedBe == null && placedEnt == null) album = findServerHeldAlbum(player);
                if (album.method_7960()) return;
                List<PhotoMetadata> pages = PhotoMetadata.readPhotoListDirect(album);
                if (pages.size() >= 32) {
                    player.method_7353(class_2561.method_43470("§c[相册] 本册已满 32 张照片！"), true);
                    return;
                }
                class_1661 inv = player.method_31548();
                for (int i = 0; i < inv.method_5439(); i++) {
                    class_1799 s = inv.method_5438(i);
                    if (s.method_7909() == CamBridge.ITEM_PHOTOGRAPH) {
                        PhotoMetadata m = PhotoMetadata.readFromPhotograph(s);
                        if (m != null) {
                            pages.add(m);
                            PhotoMetadata.writePhotoListDirect(album, pages);
                            if (placedBe != null) placedBe.setAlbumStack(album);
                            else if (placedEnt != null) placedEnt.setAlbumStack(album);
                            s.method_7934(1);
                            player.method_7353(class_2561.method_43470("§a[相册] 已收纳 1 张照片！"), true);
                            return;
                        }
                    }
                }
                player.method_7353(class_2561.method_43470("§e[相册] 背包里没有找到已冲印的实体照片。"), true);
            }
            case "album_remove" -> {
                PhotoAlbumBlockEntity placedBe = null;
                PhotoAlbumEntity placedEnt = null;
                class_1799 album = class_1799.field_8037;
                String targetPhotoId = payload == null ? "" : payload;
                int sep = targetPhotoId.indexOf('|');
                if (sep > 0) {
                    String prefix = targetPhotoId.substring(0, sep);
                    targetPhotoId = targetPhotoId.substring(sep + 1);
                    if (prefix.startsWith("block:")) {
                        class_2338 bp = parseBlockPos(prefix.substring(6));
                        if (bp != null && player.method_37908().method_8321(bp) instanceof PhotoAlbumBlockEntity be) {
                            placedBe = be;
                            album = be.getAlbumStack().method_7972();
                        }
                    } else {
                        try {
                            int eid = Integer.parseInt(prefix);
                            if (eid >= 0 && player.method_37908().method_8469(eid) instanceof PhotoAlbumEntity ae) {
                                placedEnt = ae;
                                album = ae.getAlbumStack().method_7972();
                            }
                        } catch (Throwable ignored) {}
                    }
                }
                if (placedBe == null && placedEnt == null) album = findServerHeldAlbum(player);
                if (album.method_7960()) return;
                List<PhotoMetadata> pages = PhotoMetadata.readPhotoListDirect(album);
                for (int i = 0; i < pages.size(); i++) {
                    if (pages.get(i).photoId.equals(targetPhotoId)) {
                        PhotoMetadata removed = pages.remove(i);
                        PhotoMetadata.writePhotoListDirect(album, pages);
                        if (placedBe != null) placedBe.setAlbumStack(album);
                        else if (placedEnt != null) placedEnt.setAlbumStack(album);
                        giveOrDrop(player, removed.createPhotographStack());
                        return;
                    }
                }
            }
            case "tripod_aim" -> {
                String[] p = payload.split(",");
                if (p.length >= 3) {
                    try {
                        int tid = Integer.parseInt(p[0]);
                        class_1297 ent = player.method_37908().method_8469(tid);
                        if (ent instanceof TripodEntity t) {
                            t.setCamYaw(Float.parseFloat(p[1]));
                            t.setCamPitch(Float.parseFloat(p[2]));
                        }
                    } catch (Throwable ignored) {}
                }
            }
            case "tripod_remote_req" -> {
                Integer tid = playerBoundTripodEntityId.get(player.method_5667());
                if (tid == null) {
                    player.method_7353(class_2561.method_43470("§e[遥控快门] 请先架设三脚架并装上微单相机。"), true);
                    return;
                }
                class_1297 ent = player.method_37908().method_8469(tid);
                if (ent instanceof TripodEntity t && !t.getCameraStack().method_7960() && t.method_5739(player) <= 64.0f) {
                    sendActionToClient(player, "tripod_remote_shoot", String.valueOf(tid));
                } else {
                    player.method_7353(class_2561.method_43470("§c[遥控快门] 未在 64 格内找到已装相机的三脚架。"), true);
                }
            }
            case "save_settings" -> {
                try {
                    JsonObject obj = JsonParser.parseString(payload).getAsJsonObject();
                    int tid = obj.has("tripodId") ? obj.get("tripodId").getAsInt() : -1;
                    String nbtStr = obj.has("nbt") ? obj.get("nbt").getAsString() : "";
                    if (!nbtStr.isBlank()) {
                        net.minecraft.class_2487 tag = net.minecraft.class_2522.method_10718(nbtStr);
                        CameraSettings parsed = CameraSettings.fromNbt(tag);
                        if (tid >= 0) {
                            class_1297 ent = player.method_37908().method_8469(tid);
                            if (ent instanceof TripodEntity t && !t.getCameraStack().method_7960()) {
                                class_1799 cam = t.getCameraStack().method_7972();
                                PhotoMetadata.writeCameraSettings(cam, parsed);
                                t.setCameraStack(cam);
                            }
                        } else {
                            class_1799 cam = findServerHeldCamera(player);
                            if (!cam.method_7960()) {
                                PhotoMetadata.writeCameraSettings(cam, parsed);
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }
            case "give_kit" -> giveFullKit(player);
        }
    }

    @Override
    public void onClientReceiveAction(String action, String payload) {
        class_310 mc = class_310.method_1551();
        if (mc == null) return;
        switch (action) {
            case "pose_sync" -> {
                int idx = payload.indexOf(':');
                if (idx > 0) {
                    try {
                        UUID id = UUID.fromString(payload.substring(0, idx));
                        String[] parts = payload.substring(idx + 1).split(",");
                        int mode = Integer.parseInt(parts[0].trim());
                        if (mode == CamBridge.POSE_NONE) {
                            playerPoseModes.remove(id);
                            remoteCamStates.remove(id);
                        } else {
                            playerPoseModes.put(id, mode);
                            RemoteCamState st = remoteCamStates.computeIfAbsent(id, k -> new RemoteCamState());
                            st.pose = mode;
                            if (parts.length >= 2) st.selfieDist = Float.parseFloat(parts[1].trim());
                            if (parts.length >= 3) st.focalMm = Float.parseFloat(parts[2].trim());
                            if (parts.length >= 4) st.bodyStyle = Integer.parseInt(parts[3].trim());
                        }
                    } catch (Throwable ignored) {}
                }
            }
            case "enter_tripod_view" -> {
                try {
                    int tid = Integer.parseInt(payload);
                    if (mc.field_1687 != null && mc.field_1687.method_8469(tid) instanceof TripodEntity t) {
                        if (mc.field_1690 != null) {
                            savedPerspective = mc.field_1690.method_31044();
                            mc.field_1690.method_31043(class_5498.field_26664);
                        }
                        activeTripodEntityId = tid;
                        activeSettings = PhotoMetadata.readCameraSettings(t.getCameraStack());
                        activeSettings.selfieMode = false;
                        viewfinderActive = true;
                        animStage = ANIM_ACTIVE;
                        evfRaiseProgress = 1.0f;
                        selfieBlend = 0.0f;
                        smoothFocalMm = activeSettings.focalLengthMm;
                        smoothRollDeg = activeSettings.cameraRollDeg;
                        smoothLookInitialized = false;
                        lastTransitionNs = System.nanoTime();
                        if (mc.field_1724 != null) {
                            mc.field_1724.method_36456(t.getCamYaw());
                            mc.field_1724.method_36457(t.getCamPitch());
                            mc.field_1724.field_6283 = t.getCamYaw();
                            mc.field_1724.field_6241 = t.getCamYaw();
                        }
                        setVanillaRenderHand(false);
                        syncLocalPoseToServer();
                        playClientLocalSound(CamBridge.SOUND_FOCUS_BEEP, 0.6f, 1.15f);
                    }
                } catch (Throwable ignored) {}
            }
            case "tripod_remote_shoot" -> {
                try {
                    int tid = Integer.parseInt(payload);
                    if (mc.field_1687 != null && mc.field_1687.method_8469(tid) instanceof TripodEntity t && !t.getCameraStack().method_7960()) {
                        pendingRemoteShootTripodId = tid;
                    }
                } catch (Throwable ignored) {}
            }
            case "open_placed_album_block" -> {
                class_2338 bp = parseBlockPos(payload);
                if (bp != null) mc.method_1507(new PhotoAlbumScreen(this, storage, bp));
            }
            case "open_placed_album" -> {
                try {
                    int eid = Integer.parseInt(payload.trim());
                    mc.method_1507(new PhotoAlbumScreen(this, storage, eid));
                } catch (Throwable ignored) {}
            }
            case "open_config" -> mc.method_1507(createConfigScreen(mc.field_1755));
            case "open_gallery" -> openInCameraGallery();
        }
    }

    private static class_2338 parseBlockPos(String s) {
        if (s == null || s.isBlank()) return null;
        String[] parts = s.trim().split(",");
        if (parts.length < 3) return null;
        try {
            return new class_2338(Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()), Integer.parseInt(parts[2].trim()));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static class_1799 findServerHeldCamera(class_1657 player) {
        class_1799 main = player.method_6047();
        if (main.method_7909() == CamBridge.ITEM_CAMERA) return main;
        class_1799 off = player.method_6079();
        if (off.method_7909() == CamBridge.ITEM_CAMERA) return off;
        return class_1799.field_8037;
    }

    private static class_1799 findServerHeldAlbum(class_1657 player) {
        class_1799 main = player.method_6047();
        if (main.method_7909() == CamBridge.ITEM_PHOTO_ALBUM) return main;
        class_1799 off = player.method_6079();
        if (off.method_7909() == CamBridge.ITEM_PHOTO_ALBUM) return off;
        return class_1799.field_8037;
    }

    private static boolean consumeOnePaper(class_1657 player) {
        class_1792 paper = class_7923.field_41178.method_10223(new class_2960("minecraft", "paper"));
        class_1661 inv = player.method_31548();
        for (int i = 0; i < inv.method_5439(); i++) {
            class_1799 s = inv.method_5438(i);
            if (s.method_7909() == paper && !s.method_7960()) {
                s.method_7934(1);
                return true;
            }
        }
        return false;
    }

    public static void playClientLocalSound(net.minecraft.class_3414 sound, float vol, float pitch) {
        if (sound != null && sound.method_14833() != null
                && CamBridge.MOD_ID.equals(sound.method_14833().method_12836())) {
            if (HotCameraSoundPlayer.play(sound.method_14833().method_12832(), vol, pitch)) {
                return;
            }
        }
        class_310 mc = class_310.method_1551();
        if (mc != null && mc.field_1724 != null && sound != null) {
            mc.field_1724.method_5783(sound, vol, pitch);
        }
    }

    public static void playNamedSound(String name, net.minecraft.class_3414 fallback,
                                      float vol, float pitch, float fallbackVol) {
        if (HotCameraSoundPlayer.play(name, vol, pitch)) {
            return;
        }
        net.minecraft.class_3414 resolved = null;
        try {
            resolved = class_7923.field_41172.method_17966(new class_2960(CamBridge.MOD_ID, name)).orElse(null);
        } catch (Throwable ignored) {}
        if (resolved != null) {
            playClientLocalSound(resolved, vol, pitch);
        } else if (fallback != null) {
            playClientLocalSound(fallback, fallbackVol, pitch);
        }
    }

    public void playDialTickThrottled(float vol, float pitch) {
        long now = System.currentTimeMillis();
        if (now - lastDialSoundMs < 45L) return;
        lastDialSoundMs = now;
        float boosted = Math.min(1.0f, vol * 1.9f);
        playNamedSound("dial_tick", CamBridge.SOUND_TIMER_TICK, boosted, pitch, vol * 0.45f);
    }

    public void playApertureClickThrottled(float norm) {
        long now = System.currentTimeMillis();
        if (now - lastDialSoundMs < 45L) return;
        lastDialSoundMs = now;
        float pitch = 0.90f + 0.28f * Math.max(0f, Math.min(1f, norm));
        playNamedSound("aperture_click", CamBridge.SOUND_TIMER_TICK, 0.72f, pitch, 0.18f);
    }

    public void playZoomSound(boolean zoomIn, float focalMm) {
        long now = System.currentTimeMillis();
        if (now - lastZoomSoundMs < 50L) return;
        lastZoomSoundMs = now;
        float norm = Math.max(0f, Math.min(1f, (focalMm - 6.0f) / 194.0f));
        float pitch = 0.86f + 0.24f * norm + (zoomIn ? 0.05f : -0.05f);
        playNamedSound("zoom_motor", CamBridge.SOUND_TIMER_TICK, 0.95f, pitch, 0.16f);
    }

    @Override
    public class_437 createConfigScreen(class_437 parent) {
        return new CamConfigScreen(parent, this, config);
    }
}
