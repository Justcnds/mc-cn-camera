package com.cncamera.hot;

import net.minecraft.class_2487;

/**
 * Per-camera photography parameters persisted in the camera ItemStack NBT.
 */
public final class CameraSettings {
    public static final String[] ASPECT_LABELS = {"3:2", "16:9", "4:3", "1:1", "2.35:1", "3:4", "9:16"};
    public static final float[] ASPECT_VALUES = {1.5f, 16f / 9f, 4f / 3f, 1.0f, 2.35f, 3f / 4f, 9f / 16f};

    public static final float[] FOCAL_STOPS = {
            6f, 7f, 8f, 9f, 10f, 11f, 12f, 14f, 16f, 18f, 20f, 22f, 24f, 28f,
            32f, 35f, 40f, 45f, 50f, 58f, 65f, 70f, 85f, 95f,
            105f, 120f, 135f, 150f, 165f, 180f, 200f
    };

    public static int findNearestFocalStopIndex(float focalMm) {
        int best = 0;
        float bestDiff = Math.abs(FOCAL_STOPS[0] - focalMm);
        for (int i = 1; i < FOCAL_STOPS.length; i++) {
            float d = Math.abs(FOCAL_STOPS[i] - focalMm);
            if (d < bestDiff) {
                bestDiff = d;
                best = i;
            }
        }
        return best;
    }

    public static final float[] APERTURE_STOPS = {
            0.95f, 1.1f, 1.2f, 1.4f, 1.6f, 1.8f, 2.0f, 2.2f, 2.5f, 2.8f,
            3.2f, 3.5f, 4.0f, 4.5f, 5.0f, 5.6f, 6.3f, 7.1f, 8.0f, 9.0f,
            10.0f, 11.0f, 13.0f, 14.0f, 16.0f
    };

    public static String formatAperture(float ap) {
        return (ap < 1.0f) ? "0.95" : String.format(java.util.Locale.US, "%.1f", ap);
    }

    public static int findNearestApertureStopIndex(float ap) {
        int best = 0;
        float bestDiff = Math.abs(APERTURE_STOPS[0] - ap);
        for (int i = 1; i < APERTURE_STOPS.length; i++) {
            float d = Math.abs(APERTURE_STOPS[i] - ap);
            if (d < bestDiff) {
                bestDiff = d;
                best = i;
            }
        }
        return best;
    }
    public static final int[] ISO_STOPS = {100, 200, 400, 800, 1600, 3200, 6400, 12800, 25600};
    public static final String[] PEAKING_NAMES = {"关", "红", "青", "黄"};
    public static final String[] BODY_STYLE_NAMES = {"黑银", "复古银", "白钛"};
    public static final String[] CAPTURE_SCALE_LABELS = {"1x", "1.5x", "2x4K"};
    public static final float[] CAPTURE_SCALES = {1.0f, 1.5f, 2.0f};
    public static final String[] EXPOSURE_MODE_NAMES = {"M手动", "A自动"};
    public static final String[] BOKEH_SHAPE_NAMES = {"圆形", "六边形", "八边形", "漩涡"};
    public static final String[] RT_MODE_NAMES = {"关闭", "辐射级联", "彩色光场", "阴影贴图"};
    public static final int[] RSM_RES_VALUES = {256, 512, 1024, 2048};
    public static final String[] RSM_RES_LABELS = {"256", "512", "1024", "2048"};
    public static final int[] VOXEL_RANGE_XZ = {64, 96, 128};
    public static final int[] VOXEL_RANGE_Y = {48, 64, 64};
    public static final String[] VOXEL_RANGE_LABELS = {"64格", "96格", "128格"};

    // Shutter speeds in seconds: <= 0.05s = instant, >= 0.5s = real multi-frame long exposure (up to 30s star trails!)
    public static final String[] SHUTTER_LABELS = {
            "1/1000", "1/500", "1/250", "1/125", "1/60", "1/30",
            "0.5s", "1s", "2s", "4s", "8s", "10s", "15s", "20s", "30s"
    };
    public static final float[] SHUTTER_SECONDS = {
            0.001f, 0.002f, 0.004f, 0.008f, 0.016f, 0.033f,
            0.5f, 1.0f, 2.0f, 4.0f, 8.0f, 10.0f, 15.0f, 20.0f, 30.0f
    };

    public static final String[] PRESET_NAMES = {
            "原片直出", "富士清透", "日系胶片", "暖调复古",
            "高反差黑白", "森系电影", "赛博冷蓝", "暗夜褪色"
    };

    public static final String[] GRID_NAMES = {"关闭", "九宫格", "对角线", "黄金比例"};
    public static final String[] FLASH_NAMES = {"关闭", "自动", "强制开启"};
    public static final String[] LONG_EXP_MODES = {"丝绸平滑(均值)", "星轨光绘(高光)"};
    public static final int[] TIMER_OPTIONS = {0, 3, 5, 10};
    public static final int[] DENOISE_FRAMES = {1, 8, 16, 32};
    public static final String[] DENOISE_LABELS = {"关闭", "8帧", "16帧", "32帧"};

    public float focalLengthMm = 35.0f;     // 10 .. 200
    public int aspectIndex = 0;             // 0..4 (default 3:2)
    public float apertureFStop = 2.0f;      // 0.95 .. 16.0 (f/0.95 Noct night bokeh!)
    public int isoIndex = 0;                // 0..8 (ISO 100 .. 25600)
    public int exposureMode = 1;            // 0 = M手动(真实光圈×快门×ISO曝光三角), 1 = A自动(默认，仅EV调明暗)
    public boolean autoFocus = true;
    public float manualFocusDist = 12.0f;   // 0.5 .. 512.0 blocks
    public float afPointX = 0.5f;           // 0.08 .. 0.92 (Touch-to-Focus AF X)
    public float afPointY = 0.5f;           // 0.08 .. 0.92 (Touch-to-Focus AF Y)
    public int focusPeakingMode = 0;        // 0=off, 1=red, 2=cyan, 3=yellow
    public boolean showZebra = false;       // Highlight overexposure zebra stripes
    public int bodyStyle = 0;               // 0=黑银, 1=复古银, 2=白钛
    public int captureScaleIndex = 0;       // 0=1x, 1=1.5x, 2=2x (Pixel-Shift 4K High-Res!)
    public int shutterIndex = 2;            // default 1/250
    public int longExposureMode = 1;        // 0=Average, 1=Peak-Lighten hybrid
    public float exposureEv = 0.0f;         // -3.0 .. +3.0
    public float colorTemp = 0.0f;          // -1.0 (cool) .. +1.0 (warm)
    public float saturation = 1.0f;         // 0.0 .. 2.0
    public float contrast = 1.0f;           // 0.5 .. 1.8
    public int colorPreset = 0;             // 0..7
    public float vignette = 0.18f;          // 0.0 .. 1.0
    public float filmGrain = 0.0f;          // 0.0 .. 1.0
    public float chromaticAberration = 0.22f; // 0.0 .. 1.0 (subtle lateral RGB edge dispersion)
    public float lensDistortion = 0.0f;     // -0.35 (barrel) .. +0.35 (pincushion)
    public float blackMist = 0.22f;         // 0.0 .. 1.0 (Black Pro-Mist highlight diffusion glow)
    public float halation = 0.15f;          // 0.0 .. 1.0 (Kodak/CineStill crimson-orange film halation)
    public float sunstar = 0.35f;           // 0.0 .. 1.0 (Aperture diffraction 8-point spectral sunstars)
    public float lensFlare = 0.25f;         // 0.0 .. 1.0 (Multi-coated diagonal ghosting & chromatic halo)
    public float godRays = 0.12f;           // 0.0 .. 1.0 (360-degree hybrid volumetric Tyndall god rays)
    public float lensDirt = 0.02f;          // 0.0 .. 1.0 (Subtle backlit optical lens micro-dust bloom)
    public float tiltShift = 0.0f;          // 0.0 .. 1.0 (Scheimpflug tilt-shift miniature diorama blur)
    public int bokehShape = 0;              // 0=圆形, 1=六边形, 2=八边形, 3=漩涡(Helios)
    public int rtMode = 3;                  // 0=关闭, 1=辐射级联, 2=彩色光场, 3=阴影贴图(RSM), 4=电影高光(GGX)
    public int rsmResIndex = 1;             // 0=256, 1=512, 2=1024, 3=2048 (Shadow Map Atlas Resolution!)
    public int voxelRangeIndex = 0;         // 0=64格(默认流畅), 1=96格, 2=128格 (L0 Fine Voxel Box Size!)
    public float rtGiStrength = 0.65f;      // 0.0 .. 1.0 (Realistic lighting / specular / GI intensity)
    public float rtAoStrength = 0.55f;      // 0.0 .. 1.0 (Contact shadow & dark-tone depth)
    public int gridMode = 1;                // 0..3 (default Rule of Thirds)
    public boolean showLevel = true;
    public boolean showParamBar = true;
    public boolean showHistogram = true;    // Real-time luminance histogram widget in viewfinder
    public boolean cleanViewfinder = false; // Pure immersion mode: hides ALL HUD/grids/bars/reticles!
    public int denoiseFramesIndex = 0;      // 0=off(1f), 1=8f, 2=16f, 3=32f multi-frame shader denoise!
    public boolean saveRawDng = false;      // Optional 16-bit LinearRaw DNG export for Lightroom/ACR
    public int flashMode = 1;               // 0=off, 1=auto, 2=on
    public int flashBrightness = 15;        // 1..15 (voxel light level & optical flash intensity!)
    public int timerIndex = 0;              // index into TIMER_OPTIONS
    public boolean selfieMode = false;
    public float selfieDistance = 1.05f;    // 0.85 .. 2.8 blocks (telescopic selfie stick!)
    public float selfieOffsetYawDeg = 0.0f; // -32 .. +32 deg (arrow-key horizontal composition swivel)
    public float selfieOffsetPitchDeg = 0.0f; // -24 .. +24 deg (arrow-key vertical composition tilt)
    public boolean showFpBody = false;      // First-person lower-body visibility in normal shooting mode (default OFF)
    public float cameraRollDeg = 0.0f;      // -90 .. +90 deg (CCW / CW Dutch angle & vertical portrait!)
    public float handheldShake = 1.0f;      // 0.0 (IBIS locked) .. 2.0 (intense handheld run/vlog)

    public float getAspectRatio() {
        return ASPECT_VALUES[Math.max(0, Math.min(ASPECT_VALUES.length - 1, aspectIndex))];
    }

    public String getAspectLabel() {
        return ASPECT_LABELS[Math.max(0, Math.min(ASPECT_LABELS.length - 1, aspectIndex))];
    }

    public float getShutterSeconds() {
        return SHUTTER_SECONDS[Math.max(0, Math.min(SHUTTER_SECONDS.length - 1, shutterIndex))];
    }

    public String getShutterLabel() {
        return SHUTTER_LABELS[Math.max(0, Math.min(SHUTTER_LABELS.length - 1, shutterIndex))];
    }

    public boolean isLongExposure() {
        return getShutterSeconds() >= 0.45f;
    }

    public int getTimerSeconds() {
        return TIMER_OPTIONS[Math.max(0, Math.min(TIMER_OPTIONS.length - 1, timerIndex))];
    }

    public String getPresetName() {
        return PRESET_NAMES[Math.max(0, Math.min(PRESET_NAMES.length - 1, colorPreset))];
    }

    public String getGridName() {
        return GRID_NAMES[Math.max(0, Math.min(GRID_NAMES.length - 1, gridMode))];
    }

    public String getFlashName() {
        return FLASH_NAMES[Math.max(0, Math.min(FLASH_NAMES.length - 1, flashMode))];
    }

    public String getLongExpModeName() {
        return LONG_EXP_MODES[Math.max(0, Math.min(LONG_EXP_MODES.length - 1, longExposureMode))];
    }

    public int getDenoiseFrameCount() {
        return DENOISE_FRAMES[Math.max(0, Math.min(DENOISE_FRAMES.length - 1, denoiseFramesIndex))];
    }

    public String getDenoiseLabel() {
        return DENOISE_LABELS[Math.max(0, Math.min(DENOISE_LABELS.length - 1, denoiseFramesIndex))];
    }

    public int getIsoValue() {
        return ISO_STOPS[Math.max(0, Math.min(ISO_STOPS.length - 1, isoIndex))];
    }

    public String getPeakingName() {
        return PEAKING_NAMES[Math.max(0, Math.min(PEAKING_NAMES.length - 1, focusPeakingMode))];
    }

    public String getBodyStyleName() {
        return BODY_STYLE_NAMES[Math.max(0, Math.min(BODY_STYLE_NAMES.length - 1, bodyStyle))];
    }

    public float getCaptureScale() {
        return CAPTURE_SCALES[Math.max(0, Math.min(CAPTURE_SCALES.length - 1, captureScaleIndex))];
    }

    public String getCaptureScaleLabel() {
        return CAPTURE_SCALE_LABELS[Math.max(0, Math.min(CAPTURE_SCALE_LABELS.length - 1, captureScaleIndex))];
    }

    public String getExposureModeName() {
        return EXPOSURE_MODE_NAMES[Math.max(0, Math.min(EXPOSURE_MODE_NAMES.length - 1, exposureMode))];
    }

    /**
     * Computes exact physical Exposure Triangle EV shift (relative to neutral baseline f/2.0, 1/250s, ISO 100 = 0 EV).
     * - M mode (0): Aperture, Shutter Speed, ISO, and EV compensation all reciprocally control real linear light exposure!
     * - A mode (1): Auto-exposure holds scene brightness steady as you adjust Aperture/Shutter/ISO; only EV shifts brightness.
     */
    public float computeEffectiveExposureEv() {
        if (exposureMode == 1) {
            return exposureEv;
        }
        double apEv = -2.0 * (Math.log(Math.max(0.95, apertureFStop) / 2.0) / Math.log(2.0));
        double shSec = Math.max(0.001, getShutterSeconds());
        // Cap extreme long-exposure shutter brightness boost (+4.0 EV) as built-in ND filter so slow-shutter trails remain usable!
        double shEv = Math.min(4.0, Math.log(shSec / 0.004) / Math.log(2.0));
        double isoEv = Math.log(Math.max(100, getIsoValue()) / 100.0) / Math.log(2.0);
        return (float) Math.max(-5.5, Math.min(5.5, apEv + shEv + isoEv + exposureEv));
    }

    /**
     * Full-frame 35mm sensor vertical height = 24mm => vertical FOV = 2 * atan(24 / (2 * focal))
     */
    public double computeVerticalFovDeg() {
        return computeVerticalFovDeg(focalLengthMm);
    }

    public static double computeVerticalFovDeg(float focalMm) {
        double f = Math.max(6.0, Math.min(200.0, focalMm));
        double fov = Math.toDegrees(2.0 * Math.atan(12.0 / f));
        return Math.max(6.5, Math.min(130.0, fov));
    }

    public void clampAll() {
        focalLengthMm = Math.max(6.0f, Math.min(200.0f, focalLengthMm));
        aspectIndex = Math.max(0, Math.min(ASPECT_VALUES.length - 1, aspectIndex));
        apertureFStop = Math.max(0.95f, Math.min(16.0f, apertureFStop));
        isoIndex = Math.max(0, Math.min(ISO_STOPS.length - 1, isoIndex));
        exposureMode = Math.max(0, Math.min(EXPOSURE_MODE_NAMES.length - 1, exposureMode));
        manualFocusDist = Math.max(0.5f, Math.min(512.0f, manualFocusDist));
        afPointX = Math.max(0.08f, Math.min(0.92f, afPointX));
        afPointY = Math.max(0.08f, Math.min(0.92f, afPointY));
        focusPeakingMode = Math.max(0, Math.min(PEAKING_NAMES.length - 1, focusPeakingMode));
        bodyStyle = Math.max(0, Math.min(BODY_STYLE_NAMES.length - 1, bodyStyle));
        captureScaleIndex = Math.max(0, Math.min(CAPTURE_SCALES.length - 1, captureScaleIndex));
        shutterIndex = Math.max(0, Math.min(SHUTTER_SECONDS.length - 1, shutterIndex));
        longExposureMode = Math.max(0, Math.min(1, longExposureMode));
        exposureEv = Math.max(-3.0f, Math.min(3.0f, exposureEv));
        colorTemp = Math.max(-1.0f, Math.min(1.0f, colorTemp));
        saturation = Math.max(0.0f, Math.min(2.0f, saturation));
        contrast = Math.max(0.5f, Math.min(1.8f, contrast));
        colorPreset = Math.max(0, Math.min(PRESET_NAMES.length - 1, colorPreset));
        vignette = Math.max(0.0f, Math.min(1.0f, vignette));
        filmGrain = Math.max(0.0f, Math.min(1.0f, filmGrain));
        chromaticAberration = Math.max(0.0f, Math.min(1.0f, chromaticAberration));
        lensDistortion = Math.max(-0.35f, Math.min(0.35f, lensDistortion));
        blackMist = Math.max(0.0f, Math.min(1.0f, blackMist));
        halation = Math.max(0.0f, Math.min(1.0f, halation));
        sunstar = Math.max(0.0f, Math.min(1.0f, sunstar));
        lensFlare = Math.max(0.0f, Math.min(1.0f, lensFlare));
        godRays = Math.max(0.0f, Math.min(1.0f, godRays));
        lensDirt = Math.max(0.0f, Math.min(1.0f, lensDirt));
        tiltShift = Math.max(0.0f, Math.min(1.0f, tiltShift));
        bokehShape = Math.max(0, Math.min(BOKEH_SHAPE_NAMES.length - 1, bokehShape));
        rtMode = Math.max(0, Math.min(RT_MODE_NAMES.length - 1, rtMode));
        rsmResIndex = Math.max(0, Math.min(RSM_RES_VALUES.length - 1, rsmResIndex));
        voxelRangeIndex = Math.max(0, Math.min(VOXEL_RANGE_XZ.length - 1, voxelRangeIndex));
        rtGiStrength = Math.max(0.0f, Math.min(1.0f, rtGiStrength));
        rtAoStrength = Math.max(0.0f, Math.min(1.0f, rtAoStrength));
        gridMode = Math.max(0, Math.min(GRID_NAMES.length - 1, gridMode));
        denoiseFramesIndex = Math.max(0, Math.min(DENOISE_FRAMES.length - 1, denoiseFramesIndex));
        flashMode = Math.max(0, Math.min(2, flashMode));
        flashBrightness = Math.max(1, Math.min(15, flashBrightness));
        timerIndex = Math.max(0, Math.min(TIMER_OPTIONS.length - 1, timerIndex));
        selfieDistance = Math.max(0.85f, Math.min(2.8f, selfieDistance));
        selfieOffsetYawDeg = Math.max(-32.0f, Math.min(32.0f, selfieOffsetYawDeg));
        selfieOffsetPitchDeg = Math.max(-24.0f, Math.min(24.0f, selfieOffsetPitchDeg));
        cameraRollDeg = Math.max(-90.0f, Math.min(90.0f, cameraRollDeg));
        handheldShake = Math.max(0.0f, Math.min(2.0f, handheldShake));
    }

    public void resetDefaults() {
        CameraSettings def = new CameraSettings();
        copyFrom(def);
    }

    public void copyFrom(CameraSettings o) {
        this.focalLengthMm = o.focalLengthMm;
        this.aspectIndex = o.aspectIndex;
        this.apertureFStop = o.apertureFStop;
        this.isoIndex = o.isoIndex;
        this.exposureMode = o.exposureMode;
        this.autoFocus = o.autoFocus;
        this.manualFocusDist = o.manualFocusDist;
        this.afPointX = o.afPointX;
        this.afPointY = o.afPointY;
        this.focusPeakingMode = o.focusPeakingMode;
        this.showZebra = o.showZebra;
        this.bodyStyle = o.bodyStyle;
        this.captureScaleIndex = o.captureScaleIndex;
        this.shutterIndex = o.shutterIndex;
        this.longExposureMode = o.longExposureMode;
        this.exposureEv = o.exposureEv;
        this.colorTemp = o.colorTemp;
        this.saturation = o.saturation;
        this.contrast = o.contrast;
        this.colorPreset = o.colorPreset;
        this.vignette = o.vignette;
        this.filmGrain = o.filmGrain;
        this.chromaticAberration = o.chromaticAberration;
        this.lensDistortion = o.lensDistortion;
        this.blackMist = o.blackMist;
        this.halation = o.halation;
        this.sunstar = o.sunstar;
        this.lensFlare = o.lensFlare;
        this.godRays = o.godRays;
        this.lensDirt = o.lensDirt;
        this.tiltShift = o.tiltShift;
        this.bokehShape = o.bokehShape;
        this.rtMode = o.rtMode;
        this.rsmResIndex = o.rsmResIndex;
        this.voxelRangeIndex = o.voxelRangeIndex;
        this.rtGiStrength = o.rtGiStrength;
        this.rtAoStrength = o.rtAoStrength;
        this.gridMode = o.gridMode;
        this.showLevel = o.showLevel;
        this.showParamBar = o.showParamBar;
        this.showHistogram = o.showHistogram;
        this.cleanViewfinder = o.cleanViewfinder;
        this.denoiseFramesIndex = o.denoiseFramesIndex;
        this.saveRawDng = o.saveRawDng;
        this.flashMode = o.flashMode;
        this.flashBrightness = o.flashBrightness;
        this.timerIndex = o.timerIndex;
        this.selfieMode = o.selfieMode;
        this.selfieDistance = o.selfieDistance;
        this.selfieOffsetYawDeg = o.selfieOffsetYawDeg;
        this.selfieOffsetPitchDeg = o.selfieOffsetPitchDeg;
        this.showFpBody = o.showFpBody;
        this.cameraRollDeg = o.cameraRollDeg;
        this.handheldShake = o.handheldShake;
        clampAll();
    }

    public class_2487 toNbt() {
        class_2487 t = new class_2487();
        t.method_10548("focal", focalLengthMm);
        t.method_10569("aspect", aspectIndex);
        t.method_10548("aperture", apertureFStop);
        t.method_10569("iso", isoIndex);
        t.method_10569("expMode", exposureMode);
        t.method_10556("af", autoFocus);
        t.method_10548("mfDist", manualFocusDist);
        t.method_10548("afX", afPointX);
        t.method_10548("afY", afPointY);
        t.method_10569("peaking", focusPeakingMode);
        t.method_10556("zebra", showZebra);
        t.method_10569("bodyStyle", bodyStyle);
        t.method_10569("capScale", captureScaleIndex);
        t.method_10569("shutter", shutterIndex);
        t.method_10569("longMode", longExposureMode);
        t.method_10548("ev", exposureEv);
        t.method_10548("temp", colorTemp);
        t.method_10548("sat", saturation);
        t.method_10548("con", contrast);
        t.method_10569("preset", colorPreset);
        t.method_10548("vig", vignette);
        t.method_10548("grain", filmGrain);
        t.method_10548("ca", chromaticAberration);
        t.method_10548("distort", lensDistortion);
        t.method_10548("mist", blackMist);
        t.method_10548("halation", halation);
        t.method_10548("sunstar", sunstar);
        t.method_10548("flare", lensFlare);
        t.method_10548("godRays", godRays);
        t.method_10548("lensDirt", lensDirt);
        t.method_10548("tiltShift", tiltShift);
        t.method_10569("bokehShape", bokehShape);
        t.method_10569("rtMode", rtMode);
        t.method_10569("rsmRes", rsmResIndex);
        t.method_10569("voxRange", voxelRangeIndex);
        t.method_10548("rtGi", rtGiStrength);
        t.method_10548("rtAo", rtAoStrength);
        t.method_10569("grid", gridMode);
        t.method_10556("level", showLevel);
        t.method_10556("bar", showParamBar);
        t.method_10556("hist", showHistogram);
        t.method_10556("cleanUi", cleanViewfinder);
        t.method_10569("denoise", denoiseFramesIndex);
        t.method_10556("rawDng", saveRawDng);
        t.method_10569("flash", flashMode);
        t.method_10569("flashLvl", flashBrightness);
        t.method_10569("timer", timerIndex);
        t.method_10556("selfie", selfieMode);
        t.method_10548("selfieDist", selfieDistance);
        t.method_10548("selfieOffY", selfieOffsetYawDeg);
        t.method_10548("selfieOffP", selfieOffsetPitchDeg);
        t.method_10556("fpBody", showFpBody);
        t.method_10548("roll", cameraRollDeg);
        t.method_10548("shake", handheldShake);
        return t;
    }

    public static CameraSettings fromNbt(class_2487 t) {
        CameraSettings s = new CameraSettings();
        if (t == null) return s;
        if (t.method_10545("focal")) s.focalLengthMm = t.method_10583("focal");
        if (t.method_10545("aspect")) s.aspectIndex = t.method_10550("aspect");
        if (t.method_10545("aperture")) s.apertureFStop = t.method_10583("aperture");
        if (t.method_10545("iso")) s.isoIndex = t.method_10550("iso");
        if (t.method_10545("expMode")) s.exposureMode = t.method_10550("expMode");
        if (t.method_10545("af")) s.autoFocus = t.method_10577("af");
        if (t.method_10545("mfDist")) s.manualFocusDist = t.method_10583("mfDist");
        if (t.method_10545("afX")) s.afPointX = t.method_10583("afX");
        if (t.method_10545("afY")) s.afPointY = t.method_10583("afY");
        if (t.method_10545("peaking")) s.focusPeakingMode = t.method_10550("peaking");
        if (t.method_10545("zebra")) s.showZebra = t.method_10577("zebra");
        if (t.method_10545("bodyStyle")) s.bodyStyle = t.method_10550("bodyStyle");
        if (t.method_10545("capScale")) s.captureScaleIndex = t.method_10550("capScale");
        if (t.method_10545("shutter")) s.shutterIndex = t.method_10550("shutter");
        if (t.method_10545("longMode")) s.longExposureMode = t.method_10550("longMode");
        if (t.method_10545("ev")) s.exposureEv = t.method_10583("ev");
        if (t.method_10545("temp")) s.colorTemp = t.method_10583("temp");
        if (t.method_10545("sat")) s.saturation = t.method_10583("sat");
        if (t.method_10545("con")) s.contrast = t.method_10583("con");
        if (t.method_10545("preset")) s.colorPreset = t.method_10550("preset");
        if (t.method_10545("vig")) s.vignette = t.method_10583("vig");
        if (t.method_10545("grain")) s.filmGrain = t.method_10583("grain");
        if (t.method_10545("ca")) s.chromaticAberration = t.method_10583("ca");
        if (t.method_10545("distort")) s.lensDistortion = t.method_10583("distort");
        if (t.method_10545("mist")) s.blackMist = t.method_10583("mist");
        if (t.method_10545("halation")) s.halation = t.method_10583("halation");
        if (t.method_10545("sunstar")) s.sunstar = t.method_10583("sunstar");
        if (t.method_10545("flare")) s.lensFlare = t.method_10583("flare");
        if (t.method_10545("godRays")) s.godRays = t.method_10583("godRays");
        if (t.method_10545("lensDirt")) s.lensDirt = t.method_10583("lensDirt");
        if (t.method_10545("tiltShift")) s.tiltShift = t.method_10583("tiltShift");
        if (t.method_10545("bokehShape")) s.bokehShape = t.method_10550("bokehShape");
        if (t.method_10545("rtMode")) s.rtMode = t.method_10550("rtMode");
        if (t.method_10545("rsmRes")) s.rsmResIndex = t.method_10550("rsmRes");
        if (t.method_10545("voxRange")) s.voxelRangeIndex = t.method_10550("voxRange");
        if (t.method_10545("rtGi")) s.rtGiStrength = t.method_10583("rtGi");
        if (t.method_10545("rtAo")) s.rtAoStrength = t.method_10583("rtAo");
        if (t.method_10545("grid")) s.gridMode = t.method_10550("grid");
        if (t.method_10545("level")) s.showLevel = t.method_10577("level");
        if (t.method_10545("bar")) s.showParamBar = t.method_10577("bar");
        if (t.method_10545("hist")) s.showHistogram = t.method_10577("hist");
        if (t.method_10545("cleanUi")) s.cleanViewfinder = t.method_10577("cleanUi");
        if (t.method_10545("denoise")) s.denoiseFramesIndex = t.method_10550("denoise");
        if (t.method_10545("rawDng")) s.saveRawDng = t.method_10577("rawDng");
        if (t.method_10545("flash")) s.flashMode = t.method_10550("flash");
        if (t.method_10545("flashLvl")) s.flashBrightness = t.method_10550("flashLvl");
        if (t.method_10545("timer")) s.timerIndex = t.method_10550("timer");
        if (t.method_10545("selfie")) s.selfieMode = t.method_10577("selfie");
        if (t.method_10545("selfieDist")) s.selfieDistance = t.method_10583("selfieDist");
        if (t.method_10545("selfieOffY")) s.selfieOffsetYawDeg = t.method_10583("selfieOffY");
        if (t.method_10545("selfieOffP")) s.selfieOffsetPitchDeg = t.method_10583("selfieOffP");
        if (t.method_10545("fpBody")) s.showFpBody = t.method_10577("fpBody");
        if (t.method_10545("roll")) s.cameraRollDeg = t.method_10583("roll");
        if (t.method_10545("shake")) s.handheldShake = t.method_10583("shake");
        s.clampAll();
        return s;
    }
}
