package com.cncamera.shell;

import net.minecraft.class_1299;
import net.minecraft.class_1792;
import net.minecraft.class_2248;
import net.minecraft.class_2591;
import net.minecraft.class_2960;
import net.minecraft.class_304;
import net.minecraft.class_3414;

/**
 * Static bridge residing permanently in KnotClassLoader for mc-cn-camera.
 */
public final class CamBridge {
    public static final String MOD_ID = "cncamera";
    public static final String DISPLAY_NAME = "CIEN 相机";

    // Network channels
    public static final class_2960 C2S_ACTION = new class_2960(MOD_ID, "c2s_action");
    public static final class_2960 S2C_ACTION = new class_2960(MOD_ID, "s2c_action");
    public static final class_2960 C2S_PHOTO_CHUNK = new class_2960(MOD_ID, "c2s_photo_chunk");
    public static final class_2960 S2C_PHOTO_CHUNK = new class_2960(MOD_ID, "s2c_photo_chunk");
    public static final class_2960 S2C_HOT_RELOAD = new class_2960(MOD_ID, "s2c_hot_reload");

    // Items
    public static class_1792 ITEM_CAMERA;
    public static class_1792 ITEM_SD_CARD;
    public static class_1792 ITEM_PHOTOGRAPH;
    public static class_1792 ITEM_PHOTO_ALBUM;
    public static class_1792 ITEM_TRIPOD;
    public static class_1792 ITEM_PHOTO_FRAME;

    // Entities & Blocks
    public static class_1299<TripodEntity> ENTITY_TRIPOD;
    public static class_1299<PhotoFrameEntity> ENTITY_PHOTO_FRAME;
    public static class_1299<PhotoAlbumEntity> ENTITY_PHOTO_ALBUM;
    public static class_2248 BLOCK_PHOTO_ALBUM;
    public static class_2591<PhotoAlbumBlockEntity> BE_PHOTO_ALBUM;

    // Sounds
    public static class_3414 SOUND_SHUTTER;
    public static class_3414 SOUND_FOCUS_BEEP;
    public static class_3414 SOUND_TIMER_TICK;
    public static class_3414 SOUND_FLASH_POP;
    public static class_3414 SOUND_ZOOM;
    public static class_3414 SOUND_DIAL_TICK;
    public static class_3414 SOUND_CAMERA_POWER;
    public static class_3414 SOUND_SELFIE_SWIVEL;
    public static class_3414 SOUND_APERTURE_CLICK;
    public static class_3414 SOUND_PHOTO_PRINT;

    // Client KeyBindings (default non-conflicting keys; always read dynamically)
    public static class_304 KEY_DIAL_CONFIG;
    public static class_304 KEY_GALLERY;
    public static class_304 KEY_SELFIE;
    public static class_304 KEY_REMOTE_SHUTTER;

    // Pose enum constants
    public static final int POSE_NONE = 0;
    public static final int POSE_VIEWFINDER = 1;
    public static final int POSE_SELFIE = 2;
    public static final int POSE_TRIPOD = 3;

    private static volatile CamHotEngine engine;

    private CamBridge() {}

    public static CamHotEngine getEngine() {
        return engine;
    }

    public static void setEngine(CamHotEngine next) {
        engine = next;
    }

    public static String getBoundKeyName(class_304 key) {
        if (key == null) return "?";
        try {
            return key.method_16007().getString();
        } catch (Throwable t) {
            return "?";
        }
    }
}
