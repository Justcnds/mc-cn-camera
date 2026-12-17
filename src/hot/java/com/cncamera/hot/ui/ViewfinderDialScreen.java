package com.cncamera.hot.ui;

import com.cncamera.hot.CamConfig;
import com.cncamera.hot.CamHotEngineImpl;
import com.cncamera.hot.CameraPostProcessor;
import com.cncamera.hot.CameraSettings;
import com.cncamera.shell.CamBridge;
import net.minecraft.class_2561;
import net.minecraft.class_310;
import net.minecraft.class_327;
import net.minecraft.class_332;
import net.minecraft.class_437;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Sony α / Fujifilm X Bottom Translucent Fn Quick-Tile Menu + Horizontal Optical Ruler.
 * - Hold ALT inside Viewfinder: pops open cleanly at bottom, leaving upper ~70% live view unobstructed.
 * - Hover any tile & scroll mouse wheel: acts like a physical camera command dial (instant step adjustment).
 * - Click a tile: opens a horizontal physical optical ruler / option strip directly above the Fn grid.
 * - Click anywhere in open viewfinder above: Touch-to-Focus AF!
 */
public final class ViewfinderDialScreen extends class_437 {
    private static final String[] TAB_NAMES = {"拍摄", "光影", "色彩", "机身"};
    private static final String[] SHORT_ASPECTS = {"3:2", "16:9", "4:3", "1:1", "2.35", "3:4", "9:16"};
    private static final String[] SHORT_PRESETS = {"原片", "富士", "日系", "暖调", "黑白", "森系", "赛博", "暗夜"};
    private static final String[] SHORT_GRIDS = {"关", "九宫", "对角", "黄金"};
    private static final String[] SHORT_TIMERS = {"关", "3s", "5s", "10s"};
    private static final String[] SHORT_FLASH = {"关", "自动", "强闪"};
    private static final String[] SHORT_LONG_EXP = {"丝绸", "星轨"};

    // Authentic Monochrome Mirrorless Palette
    private static final int COL_DOCK_BG = 0xD606080B;
    private static final int COL_STRIP_BG = 0xE207090D;
    private static final int COL_GRID_LINE = 0xFF232833;
    private static final int COL_TILE_HOVER = 0xCC161B24;
    private static final int COL_TILE_SEL = 0xDD1A1410;
    private static final int COL_AMBER = 0xFFEB8A2F;
    private static final int COL_AMBER_TEXT = 0xFFFFB266;
    private static final int COL_LABEL = 0xFF8D97A8;
    private static final int COL_VALUE = 0xFFF2F5FA;
    private static final int COL_VALUE_DIM = 0xFFBAC4D4;

    private enum TileKind {
        TOGGLE, RULER, CHOICE, FLASH, FOCUS, SELFIE, RECIPES
    }

    private static final class FnTile {
        final String label;
        final TileKind kind;
        final Supplier<String> valueText;
        final BooleanSupplier activeHighlight;
        final Runnable onToggle;
        final Supplier<Float> getter;
        final Consumer<Float> setter;
        final float min, max, step;
        final Function<Float, String> rulerFormatter;
        final String[] choices;
        final IntSupplier choiceGetter;
        final IntConsumer choiceSetter;

        private FnTile(String label, TileKind kind, Supplier<String> valueText,
                       BooleanSupplier activeHighlight, Runnable onToggle,
                       Supplier<Float> getter, Consumer<Float> setter,
                       float min, float max, float step, Function<Float, String> rulerFormatter,
                       String[] choices, IntSupplier choiceGetter, IntConsumer choiceSetter) {
            this.label = label;
            this.kind = kind;
            this.valueText = valueText;
            this.activeHighlight = activeHighlight;
            this.onToggle = onToggle;
            this.getter = getter;
            this.setter = setter;
            this.min = min;
            this.max = max;
            this.step = step;
            this.rulerFormatter = rulerFormatter;
            this.choices = choices;
            this.choiceGetter = choiceGetter;
            this.choiceSetter = choiceSetter;
        }

        static FnTile toggle(String label, Supplier<String> val, BooleanSupplier hi, Runnable act) {
            return new FnTile(label, TileKind.TOGGLE, val, hi, act, null, null, 0, 1, 1, null, null, null, null);
        }

        static FnTile ruler(String label, Supplier<String> tileVal, BooleanSupplier hi,
                            Supplier<Float> getter, Consumer<Float> setter,
                            float min, float max, float step, Function<Float, String> fmt) {
            return new FnTile(label, TileKind.RULER, tileVal, hi, null, getter, setter, min, max, step, fmt, null, null, null);
        }

        static FnTile choice(String label, Supplier<String> tileVal, BooleanSupplier hi,
                             String[] choices, IntSupplier getter, IntConsumer setter) {
            return new FnTile(label, TileKind.CHOICE, tileVal, hi, null, null, null, 0, Math.max(1, choices.length - 1), 1, null, choices, getter, setter);
        }

        static FnTile flash(String label, Supplier<String> tileVal, BooleanSupplier hi,
                            Supplier<Float> getter, Consumer<Float> setter,
                            IntSupplier modeGetter, IntConsumer modeSetter) {
            return new FnTile(label, TileKind.FLASH, tileVal, hi, null, getter, setter, 1f, 15f, 1f,
                    v -> Math.round(v) + " 级", SHORT_FLASH, modeGetter, modeSetter);
        }

        static FnTile focus(String label, Supplier<String> tileVal, BooleanSupplier hi,
                            Runnable toggleAf, Supplier<Float> getter, Consumer<Float> setter) {
            return new FnTile(label, TileKind.FOCUS, tileVal, hi, toggleAf, getter, setter, 0.5f, 512f, 1.0f,
                    v -> v >= 450f ? "∞ 无穷远" : String.format(Locale.US, "%.1fm", v), null, null, null);
        }

        static FnTile selfie(String label, Supplier<String> tileVal, BooleanSupplier hi,
                             Runnable toggleSelfie, Supplier<Float> getter, Consumer<Float> setter) {
            return new FnTile(label, TileKind.SELFIE, tileVal, hi, toggleSelfie, getter, setter, 0.85f, 2.80f, 0.05f,
                    v -> String.format(Locale.US, "%.2fm", v), null, null, null);
        }

        static FnTile recipes(String label, Supplier<String> tileVal, BooleanSupplier hi) {
            return new FnTile(label, TileKind.RECIPES, tileVal, hi, null, null, null, 0, 4, 1, null, null, null, null);
        }

        float snapValue(float raw) {
            float c = Math.max(min, Math.min(max, raw));
            return Math.max(min, Math.min(max, min + Math.round((c - min) / step) * step));
        }

        void stepValue(int dir) {
            if (kind == TileKind.TOGGLE && onToggle != null) {
                onToggle.run();
            } else if ((kind == TileKind.RULER || kind == TileKind.FLASH || kind == TileKind.FOCUS || kind == TileKind.SELFIE) && getter != null && setter != null) {
                float next = snapValue(getter.get() + dir * step);
                setter.accept(next);
            } else if (kind == TileKind.CHOICE && choices != null && choiceGetter != null && choiceSetter != null) {
                int len = choices.length;
                int next = (choiceGetter.getAsInt() + dir + len) % len;
                choiceSetter.accept(next);
            }
        }
    }

    private final CamHotEngineImpl engine;
    private final CameraSettings settings;
    private boolean holdAltMode;
    private final long openMs = System.currentTimeMillis();

    private int activeTab = 0; // 0=拍摄, 1=光影, 2=色彩, 3=机身
    private FnTile selectedTile = null;
    private boolean draggingRuler = false;

    @SuppressWarnings("unchecked")
    private final List<FnTile>[] tabs = new List[]{
            new ArrayList<FnTile>(),
            new ArrayList<FnTile>(),
            new ArrayList<FnTile>(),
            new ArrayList<FnTile>()
    };

    public ViewfinderDialScreen(CamHotEngineImpl engine, CameraSettings settings) {
        this(engine, settings, false);
    }

    public ViewfinderDialScreen(CamHotEngineImpl engine, CameraSettings settings, boolean holdAltMode) {
        super(class_2561.method_43470("CIEN 相机 Fn 菜单"));
        this.engine = engine;
        this.settings = settings;
        this.holdAltMode = holdAltMode;
        buildTiles();
    }

    public boolean isHoldAltMode() {
        return holdAltMode;
    }

    private void sync() {
        settings.clampAll();
        engine.persistActiveCameraSettings();
    }

    private String pctLabel(float v) {
        return v <= 0.01f ? "关" : (Math.round(v * 100) + "%");
    }

    private String fmtPresetShort() {
        int i = Math.max(0, Math.min(SHORT_PRESETS.length - 1, settings.colorPreset));
        return SHORT_PRESETS[i];
    }

    private void buildTiles() {
        for (List<FnTile> t : tabs) t.clear();

        // ==================== TAB 0: 拍摄 (12 Core Shooting Tiles) ====================
        tabs[0].add(FnTile.toggle("曝光模式",
                () -> settings.exposureMode == 0 ? "M 手动" : "A 自动",
                () -> settings.exposureMode == 0,
                () -> { settings.exposureMode = (settings.exposureMode + 1) % 2; sync(); }));

        tabs[0].add(FnTile.ruler("焦距",
                () -> Math.round(settings.focalLengthMm) + "mm",
                () -> false,
                () -> (float) CameraSettings.findNearestFocalStopIndex(settings.focalLengthMm),
                v -> {
                    int idx = Math.max(0, Math.min(CameraSettings.FOCAL_STOPS.length - 1, Math.round(v)));
                    settings.focalLengthMm = CameraSettings.FOCAL_STOPS[idx];
                    sync();
                },
                0f, CameraSettings.FOCAL_STOPS.length - 1, 1f,
                v -> Math.round(CameraSettings.FOCAL_STOPS[Math.max(0, Math.min(CameraSettings.FOCAL_STOPS.length - 1, Math.round(v)))]) + " mm"));

        tabs[0].add(FnTile.ruler("光圈",
                () -> "F" + CameraSettings.formatAperture(settings.apertureFStop),
                () -> settings.apertureFStop < 1.0f,
                () -> (float) CameraSettings.findNearestApertureStopIndex(settings.apertureFStop),
                v -> {
                    int idx = Math.max(0, Math.min(CameraSettings.APERTURE_STOPS.length - 1, Math.round(v)));
                    settings.apertureFStop = CameraSettings.APERTURE_STOPS[idx];
                    sync();
                },
                0f, CameraSettings.APERTURE_STOPS.length - 1, 1f,
                v -> {
                    float ap = CameraSettings.APERTURE_STOPS[Math.max(0, Math.min(CameraSettings.APERTURE_STOPS.length - 1, Math.round(v)))];
                    return ap < 1.0f ? "F0.95 夜神" : "F" + CameraSettings.formatAperture(ap);
                }));

        tabs[0].add(FnTile.ruler("快门",
                settings::getShutterLabel,
                settings::isLongExposure,
                () -> (float) settings.shutterIndex,
                v -> { settings.shutterIndex = Math.round(v); sync(); },
                0f, CameraSettings.SHUTTER_LABELS.length - 1, 1f,
                v -> CameraSettings.SHUTTER_LABELS[Math.max(0, Math.min(CameraSettings.SHUTTER_LABELS.length - 1, Math.round(v)))]));

        tabs[0].add(FnTile.ruler("ISO",
                () -> String.valueOf(settings.getIsoValue()),
                () -> settings.isoIndex > 0,
                () -> (float) settings.isoIndex,
                v -> { settings.isoIndex = Math.round(v); sync(); },
                0f, CameraSettings.ISO_STOPS.length - 1, 1f,
                v -> "ISO " + CameraSettings.ISO_STOPS[Math.max(0, Math.min(CameraSettings.ISO_STOPS.length - 1, Math.round(v)))]));

        tabs[0].add(FnTile.ruler("曝光补偿",
                () -> Math.abs(settings.exposureEv) < 0.05f ? "±0.0" : String.format(Locale.US, "%+.1f", settings.exposureEv),
                () -> Math.abs(settings.exposureEv) >= 0.05f,
                () -> settings.exposureEv,
                v -> { settings.exposureEv = v; sync(); },
                -3.0f, 3.0f, 0.1f,
                v -> String.format(Locale.US, "%+.1f EV", v)));

        tabs[0].add(FnTile.focus("对焦",
                () -> settings.autoFocus ? "AF-C" : ("MF " + (settings.manualFocusDist >= 450f ? "∞" : String.format(Locale.US, "%.0fm", settings.manualFocusDist))),
                () -> !settings.autoFocus,
                () -> { settings.autoFocus = !settings.autoFocus; sync(); },
                () -> settings.manualFocusDist,
                v -> { settings.manualFocusDist = v; settings.autoFocus = false; sync(); }));

        tabs[0].add(FnTile.flash("闪光灯",
                () -> settings.flashMode == 0 ? "关" : (SHORT_FLASH[settings.flashMode] + " " + settings.flashBrightness),
                () -> settings.flashMode == 2,
                () -> (float) settings.flashBrightness,
                v -> { settings.flashBrightness = Math.round(v); sync(); },
                () -> settings.flashMode,
                m -> { settings.flashMode = m; sync(); }));

        tabs[0].add(FnTile.choice("画幅",
                settings::getAspectLabel,
                () -> settings.aspectIndex != 0,
                SHORT_ASPECTS,
                () -> settings.aspectIndex,
                v -> { settings.aspectIndex = v; sync(); }));

        tabs[0].add(FnTile.choice("胶片",
                this::fmtPresetShort,
                () -> settings.colorPreset != 0,
                SHORT_PRESETS,
                () -> settings.colorPreset,
                v -> { settings.colorPreset = v; sync(); }));

        tabs[0].add(FnTile.choice("定时",
                () -> SHORT_TIMERS[Math.max(0, Math.min(SHORT_TIMERS.length - 1, settings.timerIndex))],
                () -> settings.timerIndex > 0,
                SHORT_TIMERS,
                () -> settings.timerIndex,
                v -> { settings.timerIndex = v; sync(); }));

        tabs[0].add(FnTile.selfie("自拍",
                () -> settings.selfieMode ? String.format(Locale.US, "开 %.1fm", settings.selfieDistance) : "关",
                () -> settings.selfieMode,
                engine::toggleSelfieMode,
                () -> settings.selfieDistance,
                v -> { settings.selfieDistance = v; sync(); }));

        // ==================== TAB 1: 光影 (12 Lighting & Optics Tiles) ====================
        tabs[1].add(FnTile.choice("真实光影",
                () -> CameraSettings.RT_MODE_NAMES[Math.max(0, Math.min(CameraSettings.RT_MODE_NAMES.length - 1, settings.rtMode))],
                () -> settings.rtMode > 0,
                CameraSettings.RT_MODE_NAMES,
                () -> settings.rtMode,
                v -> { settings.rtMode = v; sync(); }));

        tabs[1].add(FnTile.choice("阴影精度",
                () -> CameraSettings.RSM_RES_LABELS[Math.max(0, Math.min(CameraSettings.RSM_RES_LABELS.length - 1, settings.rsmResIndex))],
                () -> settings.rsmResIndex >= 2,
                CameraSettings.RSM_RES_LABELS,
                () -> settings.rsmResIndex,
                v -> { settings.rsmResIndex = v; sync(); }));

        tabs[1].add(FnTile.choice("阴影范围",
                () -> CameraSettings.VOXEL_RANGE_LABELS[Math.max(0, Math.min(CameraSettings.VOXEL_RANGE_LABELS.length - 1, settings.voxelRangeIndex))],
                () -> settings.voxelRangeIndex > 0,
                CameraSettings.VOXEL_RANGE_LABELS,
                () -> settings.voxelRangeIndex,
                v -> { settings.voxelRangeIndex = v; sync(); }));

        tabs[1].add(FnTile.ruler("光影强度",
                () -> pctLabel(settings.rtGiStrength),
                () -> settings.rtGiStrength > 0.01f,
                () -> settings.rtGiStrength,
                v -> { settings.rtGiStrength = v; sync(); },
                0f, 1f, 0.02f, this::pctLabel));

        tabs[1].add(FnTile.ruler("暗部层次",
                () -> pctLabel(settings.rtAoStrength),
                () -> settings.rtAoStrength > 0.01f,
                () -> settings.rtAoStrength,
                v -> { settings.rtAoStrength = v; sync(); },
                0f, 1f, 0.02f, this::pctLabel));

        tabs[1].add(FnTile.ruler("丁达尔光",
                () -> pctLabel(settings.godRays),
                () -> settings.godRays > 0.01f,
                () -> settings.godRays,
                v -> { settings.godRays = v; sync(); },
                0f, 1f, 0.02f, this::pctLabel));

        tabs[1].add(FnTile.ruler("黑柔辉光",
                () -> pctLabel(settings.blackMist),
                () -> settings.blackMist > 0.01f,
                () -> settings.blackMist,
                v -> { settings.blackMist = v; sync(); },
                0f, 1f, 0.02f, this::pctLabel));

        tabs[1].add(FnTile.ruler("胶片红晕",
                () -> pctLabel(settings.halation),
                () -> settings.halation > 0.01f,
                () -> settings.halation,
                v -> { settings.halation = v; sync(); },
                0f, 1f, 0.02f, this::pctLabel));

        tabs[1].add(FnTile.ruler("光圈星芒",
                () -> pctLabel(settings.sunstar),
                () -> settings.sunstar > 0.01f,
                () -> settings.sunstar,
                v -> { settings.sunstar = v; sync(); },
                0f, 1f, 0.02f, this::pctLabel));

        tabs[1].add(FnTile.ruler("镜头炫光",
                () -> pctLabel(settings.lensFlare),
                () -> settings.lensFlare > 0.01f,
                () -> settings.lensFlare,
                v -> { settings.lensFlare = v; sync(); },
                0f, 1f, 0.02f, this::pctLabel));

        tabs[1].add(FnTile.ruler("镜头微尘",
                () -> pctLabel(settings.lensDirt),
                () -> settings.lensDirt > 0.01f,
                () -> settings.lensDirt,
                v -> { settings.lensDirt = v; sync(); },
                0f, 1f, 0.02f, this::pctLabel));

        tabs[1].add(FnTile.choice("散景形状",
                () -> CameraSettings.BOKEH_SHAPE_NAMES[Math.max(0, Math.min(CameraSettings.BOKEH_SHAPE_NAMES.length - 1, settings.bokehShape))],
                () -> settings.bokehShape > 0,
                CameraSettings.BOKEH_SHAPE_NAMES,
                () -> settings.bokehShape,
                v -> { settings.bokehShape = v; sync(); }));

        // ==================== TAB 2: 色彩 (12 Color, Recipe & Lens Tiles) ====================
        tabs[2].add(FnTile.choice("胶片模拟",
                this::fmtPresetShort,
                () -> settings.colorPreset != 0,
                SHORT_PRESETS,
                () -> settings.colorPreset,
                v -> { settings.colorPreset = v; sync(); }));

        tabs[2].add(FnTile.recipes("胶片配方",
                () -> {
                    CamConfig.CustomRecipe[] recs = engine.getConfig().customRecipes;
                    int savedCount = 0;
                    if (recs != null) {
                        for (CamConfig.CustomRecipe r : recs) if (r != null && r.saved) savedCount++;
                    }
                    return savedCount > 0 ? ("已存 " + savedCount + "/5") : "C1-C5";
                },
                () -> false));

        tabs[2].add(FnTile.ruler("色温冷暖",
                () -> Math.abs(settings.colorTemp) < 0.01f ? "标准" : String.format(Locale.US, "%+.2f", settings.colorTemp),
                () -> Math.abs(settings.colorTemp) >= 0.01f,
                () -> settings.colorTemp,
                v -> { settings.colorTemp = v; sync(); },
                -1.0f, 1.0f, 0.05f,
                v -> String.format(Locale.US, "%+.2f", v)));

        tabs[2].add(FnTile.ruler("饱和度",
                () -> Math.round(settings.saturation * 100) + "%",
                () -> Math.abs(settings.saturation - 1.0f) > 0.03f,
                () -> settings.saturation,
                v -> { settings.saturation = v; sync(); },
                0.0f, 2.0f, 0.05f,
                v -> Math.round(v * 100) + "%"));

        tabs[2].add(FnTile.ruler("对比度",
                () -> Math.round(settings.contrast * 100) + "%",
                () -> Math.abs(settings.contrast - 1.0f) > 0.03f,
                () -> settings.contrast,
                v -> { settings.contrast = v; sync(); },
                0.5f, 1.8f, 0.05f,
                v -> Math.round(v * 100) + "%"));

        tabs[2].add(FnTile.ruler("暗角强度",
                () -> Math.round(settings.vignette * 100) + "%",
                () -> settings.vignette > 0.01f,
                () -> settings.vignette,
                v -> { settings.vignette = v; sync(); },
                0f, 1f, 0.02f,
                v -> Math.round(v * 100) + "%"));

        tabs[2].add(FnTile.ruler("胶片颗粒",
                () -> Math.round(settings.filmGrain * 100) + "%",
                () -> settings.filmGrain > 0.01f,
                () -> settings.filmGrain,
                v -> { settings.filmGrain = v; sync(); },
                0f, 1f, 0.02f,
                v -> Math.round(v * 100) + "%"));

        tabs[2].add(FnTile.ruler("边缘色散",
                () -> Math.round(settings.chromaticAberration * 100) + "%",
                () -> settings.chromaticAberration > 0.01f,
                () -> settings.chromaticAberration,
                v -> { settings.chromaticAberration = v; sync(); },
                0f, 1f, 0.02f,
                v -> Math.round(v * 100) + "%"));

        tabs[2].add(FnTile.ruler("镜头畸变",
                () -> Math.abs(settings.lensDistortion) < 0.01f ? "平直"
                        : (settings.lensDistortion < 0 ? String.format(Locale.US, "桶%.0f%%", -settings.lensDistortion * 100)
                        : String.format(Locale.US, "枕%.0f%%", settings.lensDistortion * 100)),
                () -> Math.abs(settings.lensDistortion) >= 0.01f,
                () -> settings.lensDistortion,
                v -> { settings.lensDistortion = v; sync(); },
                -0.35f, 0.35f, 0.02f,
                v -> Math.abs(v) < 0.01f ? "平直" : (v < 0 ? String.format(Locale.US, "桶形%.0f%%", -v * 100) : String.format(Locale.US, "枕形%.0f%%", v * 100))));

        tabs[2].add(FnTile.ruler("移轴微缩",
                () -> pctLabel(settings.tiltShift),
                () -> settings.tiltShift > 0.01f,
                () -> settings.tiltShift,
                v -> { settings.tiltShift = v; sync(); },
                0f, 1f, 0.02f, this::pctLabel));

        tabs[2].add(FnTile.choice("慢门模式",
                () -> SHORT_LONG_EXP[Math.max(0, Math.min(1, settings.longExposureMode))],
                settings::isLongExposure,
                SHORT_LONG_EXP,
                () -> settings.longExposureMode,
                v -> { settings.longExposureMode = v; sync(); }));

        // ==================== TAB 3: 机身 (12 Body, Assists & Output Tiles) ====================
        tabs[3].add(FnTile.toggle("纯净取景",
                () -> settings.cleanViewfinder ? "开" : "关",
                () -> settings.cleanViewfinder,
                engine::toggleCleanViewfinder));

        tabs[3].add(FnTile.choice("峰值对焦",
                settings::getPeakingName,
                () -> settings.focusPeakingMode > 0,
                CameraSettings.PEAKING_NAMES,
                () -> settings.focusPeakingMode,
                v -> { settings.focusPeakingMode = v; sync(); }));

        tabs[3].add(FnTile.toggle("斑马纹",
                () -> settings.showZebra ? "开" : "关",
                () -> settings.showZebra,
                () -> { settings.showZebra = !settings.showZebra; sync(); }));

        tabs[3].add(FnTile.choice("构图辅助",
                () -> SHORT_GRIDS[Math.max(0, Math.min(SHORT_GRIDS.length - 1, settings.gridMode))],
                () -> settings.gridMode > 0,
                SHORT_GRIDS,
                () -> settings.gridMode,
                v -> { settings.gridMode = v; sync(); }));

        tabs[3].add(FnTile.toggle("水平仪",
                () -> settings.showLevel ? "开" : "关",
                () -> settings.showLevel,
                () -> { settings.showLevel = !settings.showLevel; sync(); }));

        tabs[3].add(FnTile.toggle("直方图",
                () -> settings.showHistogram ? "开" : "关",
                () -> settings.showHistogram,
                () -> { settings.showHistogram = !settings.showHistogram; sync(); }));

        tabs[3].add(FnTile.choice("静帧降噪",
                settings::getDenoiseLabel,
                () -> settings.denoiseFramesIndex > 0,
                CameraSettings.DENOISE_LABELS,
                () -> settings.denoiseFramesIndex,
                v -> { settings.denoiseFramesIndex = v; sync(); }));

        tabs[3].add(FnTile.toggle("RAW输出",
                () -> settings.saveRawDng ? "DNG" : "关",
                () -> settings.saveRawDng,
                () -> { settings.saveRawDng = !settings.saveRawDng; sync(); }));

        tabs[3].add(FnTile.choice("超分输出",
                settings::getCaptureScaleLabel,
                () -> settings.captureScaleIndex > 0,
                CameraSettings.CAPTURE_SCALE_LABELS,
                () -> settings.captureScaleIndex,
                v -> { settings.captureScaleIndex = v; sync(); }));

        tabs[3].add(FnTile.toggle("自身身躯",
                () -> settings.showFpBody ? "开" : "关",
                () -> settings.showFpBody,
                () -> { settings.showFpBody = !settings.showFpBody; sync(); }));

        tabs[3].add(FnTile.ruler("镜头倾角",
                () -> Math.abs(settings.cameraRollDeg) < 0.5f ? "0°" : String.format(Locale.US, "%+.0f°", settings.cameraRollDeg),
                () -> Math.abs(settings.cameraRollDeg) >= 0.5f,
                () -> settings.cameraRollDeg,
                v -> { settings.cameraRollDeg = v; sync(); },
                -90f, 90f, 1f,
                v -> String.format(Locale.US, "%+.0f°", v)));

        tabs[3].add(FnTile.ruler("手持防抖",
                () -> settings.handheldShake <= 0.02f ? "防抖锁" : (Math.round(settings.handheldShake * 100) + "%"),
                () -> settings.handheldShake <= 0.02f,
                () -> settings.handheldShake,
                v -> { settings.handheldShake = v; sync(); },
                0f, 2f, 0.1f,
                v -> v <= 0.02f ? "防抖锁" : (Math.round(v * 100) + "%")));
    }

    @Override
    public boolean method_25421() {
        return false; // Keep world live so shaders, DoF & lighting preview in real time!
    }

    // ---- Responsive Bottom Dock Layout Metrics ----
    private int dockW() { return Math.min(this.field_22789 - 16, 468); }
    private int dockX() { return (this.field_22789 - dockW()) / 2; }
    private int headerH() { return 18; }
    private int tileH() { return 33; }
    private int dockH() { return headerH() + tileH() * 2; } // 84px compact dock
    private int dockY() { return Math.max(40, this.field_22790 - dockH() - 22); }

    private int stripH() { return 28; }
    private int stripY() { return dockY() - stripH() - 4; }
    private boolean isStripVisible() { return selectedTile != null && selectedTile.kind != TileKind.TOGGLE; }

    private void checkHoldAltRelease() {
        if (!holdAltMode) return;
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.method_22683() == null) return;
        long win = mc.method_22683().method_4490();
        if (win == 0L) return;
        boolean altDown = GLFW.glfwGetKey(win, GLFW.GLFW_KEY_LEFT_ALT) == GLFW.GLFW_PRESS
                || GLFW.glfwGetKey(win, GLFW.GLFW_KEY_RIGHT_ALT) == GLFW.GLFW_PRESS;
        if (!altDown) {
            draggingRuler = false;
            this.method_25419();
        }
    }

    private FnTile tileAt(double mx, double my) {
        int dx = dockX(), dy = dockY() + headerH(), dw = dockW(), th = tileH();
        if (mx < dx || mx >= dx + dw || my < dy || my >= dy + th * 2) return null;
        int col = Math.max(0, Math.min(5, (int) (((mx - dx) * 6.0) / dw)));
        int row = (my - dy) >= th ? 1 : 0;
        int idx = row * 6 + col;
        List<FnTile> list = tabs[activeTab];
        return (idx >= 0 && idx < list.size()) ? list.get(idx) : null;
    }

    // Compute horizontal track bounds inside the pop-up strip for ruler-bearing tiles
    private int[] computeRulerTrackBounds(FnTile t) {
        int sx = dockX(), sw = dockW();
        int leftReserve = switch (t.kind) {
            case FLASH -> 108;
            case FOCUS -> 72;
            case SELFIE -> 72;
            default -> 62;
        };
        int rightReserve = 82; // value text + [-] [+] buttons
        int tx = sx + leftReserve;
        int tw = Math.max(60, sw - leftReserve - rightReserve);
        return new int[]{tx, tw};
    }

    @Override
    public void method_25394(class_332 ctx, int mx, int my, float delta) {
        checkHoldAltRelease();
        if (class_310.method_1551().field_1755 != this) return;

        class_327 font = this.field_22793;
        int dx = dockX(), dy = dockY(), dw = dockW(), dh = dockH(), hh = headerH(), th = tileH();

        float alphaScale = CamUiKit.easeOutOpenScale(openMs);
        ctx.method_51448().method_22903();
        if (alphaScale < 0.999f) {
            ctx.method_51448().method_46416(0f, (1f - alphaScale) * 8f, 0f);
        }

        // 1. Optional Pop-Up Horizontal Optical Ruler / Option Strip (directly above Fn Grid)
        if (isStripVisible()) {
            renderPopUpStrip(ctx, font, selectedTile, mx, my);
        }

        // 2. Main Translucent Matte Fn Dock
        ctx.method_25294(dx, dy, dx + dw, dy + dh, COL_DOCK_BG);
        drawHairlineBox(ctx, dx, dy, dw, dh, COL_GRID_LINE);

        // Header Bar: 4 Tabs (Left) + 4 Minimal Action Buttons (Right)
        ctx.method_25294(dx, dy + hh - 1, dx + dw, dy + hh, COL_GRID_LINE);
        int tabW = 38;
        for (int i = 0; i < TAB_NAMES.length; i++) {
            int tx = dx + 6 + i * tabW;
            boolean active = (i == activeTab);
            boolean hov = CamUiKit.hit(mx, my, tx, dy, tabW, hh);
            int col = active ? COL_VALUE : (hov ? 0xFFD2DAE6 : COL_LABEL);
            int nw = font.method_1727(TAB_NAMES[i]);
            ctx.method_25303(font, TAB_NAMES[i], tx + (tabW - nw) / 2, dy + 5, col);
            if (active) {
                ctx.method_25294(tx + 4, dy + hh - 2, tx + tabW - 4, dy + hh, COL_AMBER);
            }
        }

        // Top-right borderless action controls: [固定] [回正] [相册] [设置] [重置]
        String pinLabel = holdAltMode ? "固定" : "已固定";
        String[] actions = {pinLabel, "回正", "相册", "设置", "重置"};
        int ax = dx + dw - 6;
        for (int i = actions.length - 1; i >= 0; i--) {
            String lbl = actions[i];
            int aw = font.method_1727(lbl) + 8;
            ax -= aw;
            boolean hov = CamUiKit.hit(mx, my, ax, dy + 1, aw, hh - 2);
            int col = (i == 0 && !holdAltMode) ? COL_AMBER_TEXT : (hov ? COL_VALUE : COL_LABEL);
            if (hov) {
                ctx.method_25294(ax, dy + 2, ax + aw, dy + hh - 2, 0x44FFFFFF);
            }
            ctx.method_25303(font, lbl, ax + 4, dy + 5, col);
            ax -= 2;
        }

        // 3. 2x6 Fn Quick-Tile Matrix
        List<FnTile> list = tabs[activeTab];
        int gy = dy + hh;
        // Horizontal center divider
        ctx.method_25294(dx + 1, gy + th, dx + dw - 1, gy + th + 1, COL_GRID_LINE);
        for (int c = 1; c < 6; c++) {
            int gx = dx + (dw * c) / 6;
            ctx.method_25294(gx, gy + 1, gx + 1, gy + th * 2 - 1, COL_GRID_LINE);
        }

        for (int i = 0; i < Math.min(12, list.size()); i++) {
            FnTile tile = list.get(i);
            int colIdx = i % 6;
            int rowIdx = i / 6;
            int x0 = dx + (dw * colIdx) / 6;
            int x1 = dx + (dw * (colIdx + 1)) / 6;
            int y0 = gy + rowIdx * th;
            int y1 = y0 + th;
            int tw = x1 - x0;

            boolean sel = (tile == selectedTile);
            boolean hov = CamUiKit.hit(mx, my, x0, y0, tw, th);
            if (sel) {
                ctx.method_25294(x0 + 1, y0 + 1, x1, y1, COL_TILE_SEL);
                drawHairlineBox(ctx, x0 + 1, y0 + 1, tw - 1, th - 1, COL_AMBER);
            } else if (hov) {
                ctx.method_25294(x0 + 1, y0 + 1, x1, y1, COL_TILE_HOVER);
            }

            // Small muted parameter title
            String lStr = trimToWidth(font, tile.label, tw - 6);
            ctx.method_25303(font, lStr, x0 + (tw - font.method_1727(lStr)) / 2, y0 + 5, COL_LABEL);

            // Crisp bright parameter value
            String vStr = trimToWidth(font, tile.valueText.get(), tw - 6);
            boolean hi = tile.activeHighlight != null && tile.activeHighlight.getAsBoolean();
            int vCol = sel ? COL_AMBER_TEXT : (hi ? COL_AMBER_TEXT : COL_VALUE);
            ctx.method_25303(font, vStr, x0 + (tw - font.method_1727(vStr)) / 2, y0 + 18, vCol);
        }

        ctx.method_51448().method_22909();
    }

    private void renderPopUpStrip(class_332 ctx, class_327 font, FnTile t, int mx, int my) {
        int sx = dockX(), sy = stripY(), sw = dockW(), sh = stripH();
        ctx.method_25294(sx, sy, sx + sw, sy + sh, COL_STRIP_BG);
        drawHairlineBox(ctx, sx, sy, sw, sh, 0xFF2F3746);

        if (t.kind == TileKind.CHOICE && t.choices != null) {
            // Left title + horizontal borderless option chips
            ctx.method_25303(font, t.label, sx + 8, sy + 10, COL_LABEL);
            int cur = t.choiceGetter.getAsInt();
            int listX = sx + 56;
            int availW = sw - 64;
            int n = t.choices.length;
            int cw = Math.max(24, availW / n);
            for (int i = 0; i < n; i++) {
                int cx = listX + i * cw;
                boolean active = (i == cur);
                boolean hov = CamUiKit.hit(mx, my, cx, sy + 2, cw - 2, sh - 4);
                if (active || hov) {
                    ctx.method_25294(cx, sy + 3, cx + cw - 2, sy + sh - 3, active ? 0x55EB8A2F : 0x28FFFFFF);
                }
                if (active) {
                    ctx.method_25294(cx + 2, sy + sh - 4, cx + cw - 4, sy + sh - 2, COL_AMBER);
                }
                String opt = trimToWidth(font, t.choices[i], cw - 4);
                int ow = font.method_1727(opt);
                ctx.method_25303(font, opt, cx + (cw - 2 - ow) / 2, sy + 10, active ? COL_AMBER_TEXT : COL_VALUE);
            }
            return;
        }

        if (t.kind == TileKind.RECIPES) {
            ctx.method_25303(font, "配方", sx + 8, sy + 10, COL_LABEL);
            CamConfig.CustomRecipe[] recs = engine.getConfig().customRecipes;
            int rx0 = sx + 38;
            int slotW = 48;
            int delW = 12;
            for (int i = 0; i < 5; i++) {
                int bx = rx0 + i * (slotW + 4);
                boolean has = recs != null && i < recs.length && recs[i] != null && recs[i].saved;
                boolean hovSlot = CamUiKit.hit(mx, my, bx, sy + 4, slotW, sh - 8);
                boolean hovDel = has && CamUiKit.hit(mx, my, bx + slotW - delW, sy + 4, delW, sh - 8);
                ctx.method_25294(bx, sy + 4, bx + slotW, sy + sh - 4,
                        (hovSlot && !hovDel) ? 0x44FFFFFF : (has ? 0x332FA86E : 0x22FFFFFF));
                if (has) {
                    ctx.method_25294(bx + slotW - delW, sy + 4, bx + slotW, sy + sh - 4,
                            hovDel ? 0x88D94646 : 0x22D94646);
                    ctx.method_25294(bx + slotW - delW, sy + 5, bx + slotW - delW + 1, sy + sh - 5, 0x44FFFFFF);
                }
                drawHairlineBox(ctx, bx, sy + 4, slotW, sh - 8, hovDel ? 0xFFE85D5D : (has ? 0xFF3E9C6A : COL_GRID_LINE));
                if (has) {
                    String lbl = "C" + (i + 1) + "●";
                    int mainW = slotW - delW;
                    ctx.method_25303(font, lbl, bx + (mainW - font.method_1727(lbl)) / 2, sy + 10, 0xFF8BE8B4);
                    ctx.method_25303(font, "×", bx + slotW - delW + (delW - font.method_1727("×")) / 2, sy + 10,
                            hovDel ? 0xFFFFFFFF : 0xCCFF8A8A);
                } else {
                    String lbl = "C" + (i + 1);
                    ctx.method_25303(font, lbl, bx + (slotW - font.method_1727(lbl)) / 2, sy + 10, COL_VALUE_DIM);
                }
            }
            int hintX = rx0 + 5 * (slotW + 4) + 4;
            String hint = trimToWidth(font, "左载 · 右存 · ×/中键删", Math.max(24, sx + sw - hintX - 6));
            ctx.method_25303(font, hint, hintX, sy + 10, COL_LABEL);
            return;
        }

        // Ruler-bearing kinds: RULER, FLASH, FOCUS, SELFIE
        if (t.kind == TileKind.FLASH) {
            int fm = settings.flashMode;
            for (int i = 0; i < 3; i++) {
                int bx = sx + 6 + i * 32;
                boolean active = (i == fm);
                boolean hov = CamUiKit.hit(mx, my, bx, sy + 5, 30, 18);
                if (active || hov) {
                    ctx.method_25294(bx, sy + 5, bx + 30, sy + 23, active ? 0x55EB8A2F : 0x28FFFFFF);
                }
                if (active) ctx.method_25294(bx + 2, sy + 21, bx + 28, sy + 23, COL_AMBER);
                int tw = font.method_1727(SHORT_FLASH[i]);
                ctx.method_25303(font, SHORT_FLASH[i], bx + (30 - tw) / 2, sy + 10, active ? COL_AMBER_TEXT : COL_VALUE_DIM);
            }
        } else if (t.kind == TileKind.FOCUS) {
            boolean af = settings.autoFocus;
            int bx = sx + 6;
            boolean hov = CamUiKit.hit(mx, my, bx, sy + 5, 58, 18);
            ctx.method_25294(bx, sy + 5, bx + 58, sy + 23, hov ? 0x38FFFFFF : 0x22FFFFFF);
            drawHairlineBox(ctx, bx, sy + 5, 58, 18, af ? 0xFF42B87A : COL_AMBER);
            String fl = af ? "AF 自动" : "MF 手动";
            ctx.method_25303(font, fl, bx + (58 - font.method_1727(fl)) / 2, sy + 10, af ? 0xFF7BE8B0 : COL_AMBER_TEXT);
        } else if (t.kind == TileKind.SELFIE) {
            boolean on = settings.selfieMode;
            int bx = sx + 6;
            boolean hov = CamUiKit.hit(mx, my, bx, sy + 5, 58, 18);
            ctx.method_25294(bx, sy + 5, bx + 58, sy + 23, hov ? 0x38FFFFFF : 0x22FFFFFF);
            drawHairlineBox(ctx, bx, sy + 5, 58, 18, on ? COL_AMBER : COL_GRID_LINE);
            String sl = on ? "自拍:开" : "自拍:关";
            ctx.method_25303(font, sl, bx + (58 - font.method_1727(sl)) / 2, sy + 10, on ? COL_AMBER_TEXT : COL_VALUE_DIM);
        } else {
            ctx.method_25303(font, t.label, sx + 8, sy + 10, COL_LABEL);
        }

        // Physical Optical Ruler Track
        int[] tb = computeRulerTrackBounds(t);
        int tx = tb[0], tw = tb[1];
        int midLineY = sy + 15;
        ctx.method_25294(tx, midLineY, tx + tw, midLineY + 1, 0x33FFFFFF);
        int ticks = 36;
        for (int i = 0; i <= ticks; i++) {
            int px = tx + Math.round((i / (float) ticks) * tw);
            boolean major = (i % 4 == 0);
            int tickH = major ? 7 : 3;
            ctx.method_25294(px, midLineY - tickH, px + 1, midLineY, major ? 0x99FFFFFF : 0x44FFFFFF);
        }
        float val = t.getter.get();
        float norm = Math.max(0f, Math.min(1f, (val - t.min) / Math.max(1e-5f, t.max - t.min)));
        int nx = tx + Math.round(norm * tw);
        ctx.method_25294(nx - 1, sy + 5, nx + 1, sy + 21, COL_AMBER);
        ctx.method_25294(nx - 2, sy + 5, nx + 2, sy + 7, COL_AMBER_TEXT);

        // Right Value Readout + [-] [+] Micro-Nudge Buttons
        String vStr = t.rulerFormatter.apply(val);
        int rxEnd = sx + sw - 6;
        int btnS = 14;
        int plusX = rxEnd - btnS;
        int minusX = plusX - btnS - 2;
        int btnY = sy + 7;
        boolean hMinus = CamUiKit.hit(mx, my, minusX, btnY, btnS, btnS);
        boolean hPlus = CamUiKit.hit(mx, my, plusX, btnY, btnS, btnS);
        ctx.method_25294(minusX, btnY, minusX + btnS, btnY + btnS, hMinus ? 0x44FFFFFF : 0x22FFFFFF);
        ctx.method_25294(plusX, btnY, plusX + btnS, btnY + btnS, hPlus ? 0x44FFFFFF : 0x22FFFFFF);
        ctx.method_25303(font, "-", minusX + 5, btnY + 3, COL_VALUE);
        ctx.method_25303(font, "+", plusX + 4, btnY + 3, COL_VALUE);

        String trimmedV = trimToWidth(font, vStr, Math.max(30, minusX - (tx + tw) - 8));
        ctx.method_25303(font, trimmedV, minusX - font.method_1727(trimmedV) - 6, sy + 10, COL_VALUE);
    }

    private void drawHairlineBox(class_332 ctx, int x, int y, int w, int h, int col) {
        ctx.method_25294(x, y, x + w, y + 1, col);
        ctx.method_25294(x, y + h - 1, x + w, y + h, col);
        ctx.method_25294(x, y, x + 1, y + h, col);
        ctx.method_25294(x + w - 1, y, x + w, y + h, col);
    }

    private String trimToWidth(class_327 font, String s, int maxW) {
        if (font.method_1727(s) <= maxW) return s;
        String out = s;
        while (out.length() > 1 && font.method_1727(out) > maxW) {
            out = out.substring(0, out.length() - 1);
        }
        return out;
    }

    private void playTileFeedback(FnTile t, int dir, float norm) {
        if (t == null) {
            engine.playDialTickThrottled(0.35f, 1.0f);
            return;
        }
        if ("焦距".equals(t.label)) {
            engine.playZoomSound(dir >= 0, settings.focalLengthMm);
        } else if ("光圈".equals(t.label)) {
            engine.playApertureClickThrottled(norm);
        } else {
            engine.playDialTickThrottled(0.35f, dir >= 0 ? 1.04f : 0.96f);
        }
    }

    private void applyRulerMouseX(FnTile t, double mx) {
        if (t == null || t.getter == null || t.setter == null) return;
        float prev = t.getter.get();
        int[] tb = computeRulerTrackBounds(t);
        float norm = (float) Math.max(0.0, Math.min(1.0, (mx - tb[0]) / Math.max(1.0, tb[1])));
        float next = t.snapValue(t.min + norm * (t.max - t.min));
        if (Math.abs(next - prev) > 1e-5f) {
            t.setter.accept(next);
            playTileFeedback(t, next >= prev ? 1 : -1, norm);
        }
    }

    @Override
    public boolean method_25402(double mx, double my, int button) {
        int dx = dockX(), dy = dockY(), dw = dockW(), dh = dockH(), hh = headerH();

        // 1. Check Pop-Up Optical Strip Clicks FIRST
        if (isStripVisible() && selectedTile != null) {
            int sx = dx, sy = stripY(), sw = dw, sh = stripH();
            if (CamUiKit.hit(mx, my, sx, sy, sw, sh)) {
                FnTile t = selectedTile;
                if (t.kind == TileKind.CHOICE && t.choices != null && button == 0) {
                    int listX = sx + 56;
                    int availW = sw - 64;
                    int n = t.choices.length;
                    int cw = Math.max(24, availW / n);
                    for (int i = 0; i < n; i++) {
                        int cx = listX + i * cw;
                        if (CamUiKit.hit(mx, my, cx, sy + 2, cw - 2, sh - 4)) {
                            t.choiceSetter.accept(i);
                            playTileFeedback(t, 1, 0.5f);
                            return true;
                        }
                    }
                    return true;
                }
                if (t.kind == TileKind.RECIPES) {
                    CamConfig cfg = engine.getConfig();
                    int rx0 = sx + 38, slotW = 48, delW = 12;
                    for (int i = 0; i < 5; i++) {
                        int bx = rx0 + i * (slotW + 4);
                        if (CamUiKit.hit(mx, my, bx, sy + 4, slotW, sh - 8)) {
                            boolean has = cfg.customRecipes[i].saved;
                            boolean hitDel = has && CamUiKit.hit(mx, my, bx + slotW - delW, sy + 4, delW, sh - 8);
                            if ((button == 0 && hitDel) || (button == 2 && has) || (button == 1 && has && class_437.method_25442())) {
                                cfg.customRecipes[i].clear();
                                cfg.save();
                                engine.playDialTickThrottled(0.45f, 0.78f);
                                class_310 mc = class_310.method_1551();
                                if (mc != null && mc.field_1724 != null) {
                                    mc.field_1724.method_7353(class_2561.method_43470("§c[胶片配方] 已删除配方 C" + (i + 1)), true);
                                }
                            } else if (button == 1) {
                                cfg.customRecipes[i].captureFrom(settings);
                                cfg.save();
                                engine.playClientLocalSound(CamBridge.SOUND_FOCUS_BEEP, 0.65f, 1.35f);
                                class_310 mc = class_310.method_1551();
                                if (mc != null && mc.field_1724 != null) {
                                    mc.field_1724.method_7353(class_2561.method_43470("§a[胶片配方] 已保存当前调色参数至 C" + (i + 1)), true);
                                }
                            } else if (button == 0) {
                                if (has) {
                                    cfg.customRecipes[i].applyTo(settings);
                                    sync();
                                    engine.playClientLocalSound(CamBridge.SOUND_FOCUS_BEEP, 0.55f, 1.05f);
                                } else {
                                    class_310 mc = class_310.method_1551();
                                    if (mc != null && mc.field_1724 != null) {
                                        mc.field_1724.method_7353(class_2561.method_43470("§7[胶片配方] C" + (i + 1) + " 为空，右键点击可保存当前参数"), true);
                                    }
                                }
                            }
                            return true;
                        }
                    }
                    return true;
                }
                if (button != 0) return true;

                // Mode sub-buttons on composite strip
                if (t.kind == TileKind.FLASH) {
                    for (int i = 0; i < 3; i++) {
                        int bx = sx + 6 + i * 32;
                        if (CamUiKit.hit(mx, my, bx, sy + 5, 30, 18)) {
                            settings.flashMode = i;
                            sync();
                            return true;
                        }
                    }
                } else if (t.kind == TileKind.FOCUS && CamUiKit.hit(mx, my, sx + 6, sy + 5, 58, 18)) {
                    settings.autoFocus = !settings.autoFocus;
                    sync();
                    return true;
                } else if (t.kind == TileKind.SELFIE && CamUiKit.hit(mx, my, sx + 6, sy + 5, 58, 18)) {
                    engine.toggleSelfieMode();
                    return true;
                }

                // [-] [+] micro-nudge buttons
                int btnS = 14;
                int plusX = sx + sw - 6 - btnS;
                int minusX = plusX - btnS - 2;
                int btnY = sy + 7;
                if (CamUiKit.hit(mx, my, minusX, btnY, btnS, btnS)) {
                    t.stepValue(-1);
                    float n = (t.getter != null) ? (t.getter.get() - t.min) / Math.max(1e-5f, t.max - t.min) : 0.5f;
                    playTileFeedback(t, -1, n);
                    return true;
                }
                if (CamUiKit.hit(mx, my, plusX, btnY, btnS, btnS)) {
                    t.stepValue(1);
                    float n = (t.getter != null) ? (t.getter.get() - t.min) / Math.max(1e-5f, t.max - t.min) : 0.5f;
                    playTileFeedback(t, 1, n);
                    return true;
                }

                // Track click & start drag
                int[] tb = computeRulerTrackBounds(t);
                if (mx >= tb[0] - 6 && mx <= tb[0] + tb[1] + 6) {
                    draggingRuler = true;
                    applyRulerMouseX(t, mx);
                    return true;
                }
                return true;
            }
        }

        if (button != 0) return super.method_25402(mx, my, button);

        // 2. Header Bar Tabs & Actions
        if (CamUiKit.hit(mx, my, dx, dy, dw, hh)) {
            int tabW = 38;
            for (int i = 0; i < TAB_NAMES.length; i++) {
                int tx = dx + 6 + i * tabW;
                if (CamUiKit.hit(mx, my, tx, dy, tabW, hh)) {
                    if (activeTab != i) {
                        activeTab = i;
                        selectedTile = null;
                        draggingRuler = false;
                        engine.playDialTickThrottled(0.32f, 1.06f);
                    }
                    return true;
                }
            }

            class_327 font = this.field_22793;
            String pinLabel = holdAltMode ? "固定" : "已固定";
            String[] actions = {pinLabel, "回正", "相册", "设置", "重置"};
            int ax = dx + dw - 6;
            for (int i = actions.length - 1; i >= 0; i--) {
                int aw = font.method_1727(actions[i]) + 8;
                ax -= aw;
                if (CamUiKit.hit(mx, my, ax, dy + 1, aw, hh - 2)) {
                    engine.playDialTickThrottled(0.35f, 1.08f);
                    switch (i) {
                        case 0 -> holdAltMode = !holdAltMode;
                        case 1 -> {
                            settings.cameraRollDeg = 0f;
                            settings.selfieOffsetYawDeg = 0f;
                            settings.selfieOffsetPitchDeg = 0f;
                            settings.afPointX = 0.5f;
                            settings.afPointY = 0.5f;
                            sync();
                        }
                        case 2 -> engine.openInCameraGallery();
                        case 3 -> {
                            class_310 mc = class_310.method_1551();
                            if (mc != null) mc.method_1507(engine.createConfigScreen(this));
                        }
                        case 4 -> {
                            settings.resetDefaults();
                            sync();
                        }
                    }
                    return true;
                }
                ax -= 2;
            }
            return true;
        }

        // 3. 2x6 Fn Tile Grid
        FnTile clicked = tileAt(mx, my);
        if (clicked != null) {
            if (clicked.kind == TileKind.TOGGLE && clicked.onToggle != null) {
                selectedTile = null;
                clicked.onToggle.run();
                engine.playDialTickThrottled(0.38f, 1.10f);
            } else {
                selectedTile = (selectedTile == clicked) ? null : clicked;
                draggingRuler = false;
                engine.playDialTickThrottled(0.30f, 1.02f);
            }
            return true;
        }

        // 4. Touch-to-Focus AF: Clicking open upper viewfinder sets custom AF point!
        boolean inDock = CamUiKit.hit(mx, my, dx, dy, dw, dh);
        boolean inStrip = isStripVisible() && CamUiKit.hit(mx, my, dx, stripY(), dw, stripH());
        if (!inDock && !inStrip) {
            int[] crop = CameraPostProcessor.computeCropRect(this.field_22789, this.field_22790, settings.getAspectRatio());
            int cx = crop[0], cy = crop[1], cw = crop[2], ch = crop[3];
            if (mx >= cx && mx <= cx + cw && my >= cy && my <= cy + ch) {
                settings.afPointX = (float) ((mx - cx) / Math.max(1.0, cw));
                settings.afPointY = (float) ((my - cy) / Math.max(1.0, ch));
                settings.autoFocus = true;
                sync();
                engine.playClientLocalSound(CamBridge.SOUND_FOCUS_BEEP, 0.65f, 1.25f);
                return true;
            }
        }

        return super.method_25402(mx, my, button);
    }

    @Override
    public boolean method_25403(double mx, double my, int button, double dx, double dy) {
        if (draggingRuler && selectedTile != null) {
            applyRulerMouseX(selectedTile, mx);
            return true;
        }
        return super.method_25403(mx, my, button, dx, dy);
    }

    @Override
    public boolean method_25406(double mx, double my, int button) {
        draggingRuler = false;
        return super.method_25406(mx, my, button);
    }

    @Override
    public boolean method_25401(double mx, double my, double horiz, double vert) {
        if (Math.abs(vert) < 1e-4) return super.method_25401(mx, my, horiz, vert);
        int dir = vert > 0 ? 1 : -1;

        // Scroll on active pop-up ruler / choice strip
        if (isStripVisible() && selectedTile != null && CamUiKit.hit(mx, my, dockX(), stripY(), dockW(), stripH())) {
            selectedTile.stepValue(dir);
            float n = (selectedTile.getter != null) ? (selectedTile.getter.get() - selectedTile.min) / Math.max(1e-5f, selectedTile.max - selectedTile.min) : 0.5f;
            playTileFeedback(selectedTile, dir, n);
            return true;
        }

        // Hover-Scroll Command Dial over any Fn Tile
        FnTile hov = tileAt(mx, my);
        if (hov != null) {
            hov.stepValue(dir);
            float n = (hov.getter != null) ? (hov.getter.get() - hov.min) / Math.max(1e-5f, hov.max - hov.min) : 0.5f;
            playTileFeedback(hov, dir, n);
            return true;
        }

        return super.method_25401(mx, my, horiz, vert);
    }

    @Override
    public boolean method_25404(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.method_25419();
            return true;
        }
        if (CamBridge.KEY_SELFIE != null && CamBridge.KEY_SELFIE.method_1417(keyCode, scanCode)) {
            engine.toggleSelfieMode();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_H) {
            engine.toggleCleanViewfinder();
            return true;
        }
        if (CamBridge.KEY_GALLERY != null && CamBridge.KEY_GALLERY.method_1417(keyCode, scanCode)) {
            engine.openInCameraGallery();
            return true;
        }
        return super.method_25404(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean method_16803(int keyCode, int scanCode, int modifiers) {
        if (holdAltMode && (keyCode == GLFW.GLFW_KEY_LEFT_ALT || keyCode == GLFW.GLFW_KEY_RIGHT_ALT)) {
            draggingRuler = false;
            this.method_25419();
            return true;
        }
        return super.method_16803(keyCode, scanCode, modifiers);
    }
}
