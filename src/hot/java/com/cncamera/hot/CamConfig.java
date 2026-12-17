package com.cncamera.hot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Global mod configuration persisted in config/cncamera/config.json.
 */
public final class CamConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public boolean saveLocalHdPng = true;          // Auto export lossless full-res PNG to screenshots/cn_camera
    public boolean exportExifWatermark = true;     // Add white-border EXIF watermark to exported & printed photos
    public int watermarkBorderStyle = 1;           // 0 = 极简窄边, 1 = 标准白边, 2 = 画廊宽边
    public boolean watermarkShowBrand = true;      // Show "CIEN R1 ● FULL FRAME" on watermark
    public boolean watermarkShowExif = true;       // Show focal/aperture/shutter & aspect/preset on watermark
    public boolean watermarkShowAuthor = true;     // Show photographer & date on watermark
    public int syncMaxEdgePx = 640;                // 256 .. 1024 px for multiplayer photo/frame sync
    public int syncJpegQuality = 82;               // 55 .. 95 %
    public boolean survivalPrintNeedsPaper = false; // Printing photos is always free in survival & creative
    public boolean enableVoxelFlashBlock = true;   // Place temporary light[level=15] block for Rethinking Voxels flash
    public boolean liveDofPreview = true;          // Real-time GPU DoF preview in viewfinder
    public boolean irisDepthCompat = true;         // Read Iris RenderTargets depth buffer when shaders active
    public float dofStrengthMult = 1.0f;           // 0.0 .. 2.5x optical bokeh strength multiplier
    public int maxLongExposureFrames = 180;        // 15 .. 360 frames cap for slow shutter accumulation
    public int sdCardCapacity = 64;                // 16 .. 256 photos per SD card / built-in gallery
    public boolean showShutterPreviewToast = true; // Bottom-right captured thumbnail slide-in
    public CustomRecipe[] customRecipes = defaultRecipes();

    public static final class CustomRecipe {
        public boolean saved = false;
        public int colorPreset = 0;
        public float colorTemp = 0.0f;
        public float saturation = 1.0f;
        public float contrast = 1.0f;
        public float vignette = 0.18f;
        public float filmGrain = 0.0f;
        public float chromaticAberration = 0.22f;
        public float lensDistortion = 0.0f;
        public float blackMist = 0.22f;
        public float halation = 0.15f;
        public float sunstar = 0.35f;
        public float lensFlare = 0.25f;
        public float godRays = 0.12f;
        public float lensDirt = 0.02f;
        public float tiltShift = 0.0f;
        public int bokehShape = 0;
        public int rtMode = 3;
        public int rsmResIndex = 1;
        public int voxelRangeIndex = 0;
        public float rtGiStrength = 0.65f;
        public float rtAoStrength = 0.55f;
        public float exposureEv = 0.0f;
        public float apertureFStop = 2.0f;
        public int isoIndex = 0;

        public void captureFrom(CameraSettings s) {
            this.saved = true;
            this.colorPreset = s.colorPreset;
            this.colorTemp = s.colorTemp;
            this.saturation = s.saturation;
            this.contrast = s.contrast;
            this.vignette = s.vignette;
            this.filmGrain = s.filmGrain;
            this.chromaticAberration = s.chromaticAberration;
            this.lensDistortion = s.lensDistortion;
            this.blackMist = s.blackMist;
            this.halation = s.halation;
            this.sunstar = s.sunstar;
            this.lensFlare = s.lensFlare;
            this.godRays = s.godRays;
            this.lensDirt = s.lensDirt;
            this.tiltShift = s.tiltShift;
            this.bokehShape = s.bokehShape;
            this.rtMode = s.rtMode;
            this.rsmResIndex = s.rsmResIndex;
            this.voxelRangeIndex = s.voxelRangeIndex;
            this.rtGiStrength = s.rtGiStrength;
            this.rtAoStrength = s.rtAoStrength;
            this.exposureEv = s.exposureEv;
            this.apertureFStop = s.apertureFStop;
            this.isoIndex = s.isoIndex;
        }

        public void clear() {
            this.saved = false;
        }

        public void applyTo(CameraSettings s) {
            if (!saved) return;
            s.colorPreset = this.colorPreset;
            s.colorTemp = this.colorTemp;
            s.saturation = this.saturation;
            s.contrast = this.contrast;
            s.vignette = this.vignette;
            s.filmGrain = this.filmGrain;
            s.chromaticAberration = this.chromaticAberration;
            s.lensDistortion = this.lensDistortion;
            s.blackMist = this.blackMist;
            s.halation = this.halation;
            s.sunstar = this.sunstar;
            s.lensFlare = this.lensFlare;
            s.godRays = this.godRays;
            s.lensDirt = this.lensDirt;
            s.tiltShift = this.tiltShift;
            s.bokehShape = this.bokehShape;
            s.rtMode = this.rtMode;
            s.rsmResIndex = this.rsmResIndex;
            s.voxelRangeIndex = this.voxelRangeIndex;
            s.rtGiStrength = this.rtGiStrength;
            s.rtAoStrength = this.rtAoStrength;
            s.exposureEv = this.exposureEv;
            s.apertureFStop = this.apertureFStop;
            s.isoIndex = this.isoIndex;
            s.clampAll();
        }
    }

    private static CustomRecipe[] defaultRecipes() {
        CustomRecipe[] arr = new CustomRecipe[5];
        for (int i = 0; i < 5; i++) arr[i] = new CustomRecipe();
        return arr;
    }

    public void clampAll() {
        watermarkBorderStyle = Math.max(0, Math.min(2, watermarkBorderStyle));
        syncMaxEdgePx = Math.max(256, Math.min(1024, syncMaxEdgePx));
        syncJpegQuality = Math.max(55, Math.min(95, syncJpegQuality));
        dofStrengthMult = Math.max(0.0f, Math.min(2.5f, dofStrengthMult));
        maxLongExposureFrames = Math.max(15, Math.min(360, maxLongExposureFrames));
        sdCardCapacity = Math.max(16, Math.min(256, sdCardCapacity));
        if (customRecipes == null || customRecipes.length != 5) {
            CustomRecipe[] fixed = defaultRecipes();
            if (customRecipes != null) {
                for (int i = 0; i < Math.min(5, customRecipes.length); i++) {
                    if (customRecipes[i] != null) fixed[i] = customRecipes[i];
                }
            }
            customRecipes = fixed;
        } else {
            for (int i = 0; i < 5; i++) {
                if (customRecipes[i] == null) customRecipes[i] = new CustomRecipe();
            }
        }
    }

    public static Path getFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("cncamera").resolve("config.json");
    }

    public static CamConfig load() {
        Path p = getFile();
        if (Files.isRegularFile(p)) {
            try {
                String raw = Files.readString(p, StandardCharsets.UTF_8);
                CamConfig c = GSON.fromJson(raw, CamConfig.class);
                if (c != null) {
                    c.clampAll();
                    return c;
                }
            } catch (Throwable t) {
                System.err.println("[CnCamera] Failed loading config.json: " + t.getMessage());
            }
        }
        CamConfig def = new CamConfig();
        def.save();
        return def;
    }

    public void save() {
        clampAll();
        try {
            Path p = getFile();
            Files.createDirectories(p.getParent());
            Files.writeString(p, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            System.err.println("[CnCamera] Failed saving config.json: " + t.getMessage());
        }
    }
}
