package com.cncamera.shell;

import net.minecraft.class_1268;
import net.minecraft.class_1269;
import net.minecraft.class_1271;
import net.minecraft.class_1282;
import net.minecraft.class_1306;
import net.minecraft.class_1309;
import net.minecraft.class_1657;
import net.minecraft.class_1799;
import net.minecraft.class_1836;
import net.minecraft.class_1838;
import net.minecraft.class_1937;
import net.minecraft.class_2338;
import net.minecraft.class_2561;
import net.minecraft.class_2680;
import net.minecraft.class_3222;
import net.minecraft.class_332;
import net.minecraft.class_4184;
import net.minecraft.class_437;
import net.minecraft.class_4587;
import net.minecraft.class_4597;
import net.minecraft.class_572;
import net.minecraft.class_811;
import net.minecraft.server.MinecraftServer;

import java.util.List;
import java.util.UUID;

/**
 * Hot-reloadable engine interface for mc-cn-camera.
 */
public interface CamHotEngine {
    void onHotLoaded(String reason);
    void onHotUnloading();
    void reloadTexturesFromDisk();

    void onServerTick(MinecraftServer server);
    void onClientTick();
    void onPlayerJoin(class_3222 player);
    void onPlayerDisconnect(class_3222 player);
    void forceCleanupOnDisable(MinecraftServer server);
    void onHubEnabledChanged(boolean enabled, MinecraftServer server);

    int executeCommand(class_3222 sender, MinecraftServer server, String sub, String arg);

    // Item hooks
    class_1271<class_1799> onItemUse(String itemKind, class_1937 world, class_1657 player, class_1268 hand);
    class_1269 onItemUseOnBlock(String itemKind, class_1838 ctx);
    void appendItemTooltip(String itemKind, class_1799 stack, class_1937 world, List<class_2561> tooltip, class_1836 ctx);

    // Entity hooks
    class_1269 onTripodInteract(TripodEntity entity, class_1657 player, class_1268 hand);
    boolean onTripodDamage(TripodEntity entity, class_1282 source, float amount);
    class_1269 onPhotoFrameInteract(PhotoFrameEntity entity, class_1657 player, class_1268 hand);
    boolean onPhotoFrameDamage(PhotoFrameEntity entity, class_1282 source, float amount);
    default class_1269 onPhotoAlbumInteract(PhotoAlbumEntity entity, class_1657 player, class_1268 hand) { return class_1269.field_5811; }
    default boolean onPhotoAlbumDamage(PhotoAlbumEntity entity, class_1282 source, float amount) { return false; }
    default class_1269 onPhotoAlbumBlockUse(class_2680 state, class_1937 world, class_2338 pos, class_1657 player, class_1268 hand) { return class_1269.field_5811; }
    default void onPhotoAlbumBlockBreak(class_1937 world, class_2338 pos, class_2680 state, class_1657 player) {}

    // Entity & BlockEntity rendering hooks (Client)
    void renderTripodEntity(TripodEntity entity, float yaw, float tickDelta, class_4587 matrices, class_4597 consumers, int light);
    void renderPhotoFrameEntity(PhotoFrameEntity entity, float yaw, float tickDelta, class_4587 matrices, class_4597 consumers, int light);
    default void renderPhotoAlbumEntity(PhotoAlbumEntity entity, float yaw, float tickDelta, class_4587 matrices, class_4597 consumers, int light) {}
    default void renderPhotoAlbumBlock(PhotoAlbumBlockEntity entity, float tickDelta, class_4587 matrices, class_4597 consumers, int light, int overlay) {}
    default boolean renderHeldCamera3D(class_1309 entity, class_1799 stack, class_811 mode, class_1306 arm, class_4587 matrices, class_4597 consumers, int light) { return false; }
    default boolean renderHeldCameraInHand3D(class_1309 entity, class_1799 stack, class_811 mode, class_1306 arm, class_4587 matrices, class_4597 consumers, int light) { return false; }
    default boolean renderCameraItem3D(class_1799 stack, class_811 mode, boolean leftHanded, class_4587 matrices, class_4597 consumers, int light) { return false; }

    // Networking hooks
    void onServerReceiveAction(class_3222 player, String action, String payload);
    void onServerReceivePhotoChunk(class_3222 player, String photoId, int chunkIndex, int totalChunks, byte[] data, String metaJson);
    void onClientReceiveAction(String action, String payload);
    void onClientReceivePhotoChunk(String photoId, int chunkIndex, int totalChunks, byte[] data);

    // Client Camera / Render / Mixin hooks
    boolean isViewfinderActive();
    boolean isSelfieModeActive();
    default boolean isTripodViewActive() { return false; }
    default float getSelfieInputYawDeltaRad() { return (float) Math.PI; }
    boolean shouldHideVanillaHud();
    boolean shouldHideFirstPersonHand();
    default void transformFirstPersonHand(class_4587 matrices, float tickDelta) {}
    double modifyCameraFov(double originalFov, float tickDelta);
    default float getActiveCameraRollDeg() { return 0.0f; }
    void onCameraUpdateTail(class_4184 camera, float tickDelta);
    void onAfterWorldRender(float tickDelta);
    void onHudRender(class_332 ctx, float tickDelta);
    boolean onMouseScroll(double horizontal, double vertical);
    boolean onMouseButton(int button, int action, int mods);
    default boolean onViewfinderKey(int key, int action) { return false; }
    void applyBipedCameraPose(class_1657 player, class_572<?> model);
    default float getModelPartAlpha(Object modelPart) { return 1.0f; }
    int getPlayerPoseMode(UUID uuid);

    // Screens
    class_437 createConfigScreen(class_437 parent);
}
