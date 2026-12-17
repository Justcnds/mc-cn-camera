package com.cncamera.hot.ui;

import com.cncamera.hot.CamConfig;
import com.cncamera.hot.CamHotEngineImpl;
import com.cncamera.hot.IrisDepthBridge;
import com.cncamera.shell.CamBridge;
import com.cncamera.shell.CnHubCompat;
import net.minecraft.class_2561;
import net.minecraft.class_332;
import net.minecraft.class_437;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Main Mod Configuration Console (opened via F6 outside viewfinder or ModMenu "配置").
 * Strictly obeys CN Fabric Mod Standard:
 *  - Clean main page + secondary sub-page ("⚙ 高级光学与光影兼容设置 >")
 *  - Bidirectional master toggle synchronized with F9 CnHubApi
 *  - Bidirectional draggable sliders + independent checkboxes + dynamic keybind hints.
 */
public final class CamConfigScreen extends class_437 {
    private final class_437 parent;
    private final CamHotEngineImpl engine;
    private final CamConfig cfg;
    private final long openMs = System.currentTimeMillis();

    private boolean inAdvancedSubPage = false;
    private final List<CamUiKit.Slider> mainSliders = new ArrayList<>();
    private final List<CamUiKit.Slider> advSliders = new ArrayList<>();
    private CamUiKit.Slider dragging = null;

    public CamConfigScreen(class_437 parent, CamHotEngineImpl engine, CamConfig cfg) {
        super(class_2561.method_43470("CIEN 相机 · 配置台"));
        this.parent = parent;
        this.engine = engine;
        this.cfg = cfg;
        buildSliders();
    }

    private void buildSliders() {
        mainSliders.clear();
        advSliders.clear();

        mainSliders.add(new CamUiKit.Slider("联机/相框照片最大分辨率", 256f, 1024f, 64f, cfg.syncMaxEdgePx,
                v -> Math.round(v) + " px", v -> { cfg.syncMaxEdgePx = Math.round(v); cfg.save(); }));
        mainSliders.add(new CamUiKit.Slider("联机同步 JPEG 画质", 55f, 95f, 1f, cfg.syncJpegQuality,
                v -> Math.round(v) + "%", v -> { cfg.syncJpegQuality = Math.round(v); cfg.save(); }));
        mainSliders.add(new CamUiKit.Slider("SD卡 / 机身存储容量", 16f, 256f, 8f, cfg.sdCardCapacity,
                v -> Math.round(v) + " 张", v -> { cfg.sdCardCapacity = Math.round(v); cfg.save(); }));

        advSliders.add(new CamUiKit.Slider("光圈景深虚化倍率", 0.0f, 2.5f, 0.1f, cfg.dofStrengthMult,
                v -> String.format(Locale.US, "%.1fx", v), v -> { cfg.dofStrengthMult = v; cfg.save(); }));
        advSliders.add(new CamUiKit.Slider("慢门长曝光最大累积帧数", 15f, 360f, 15f, cfg.maxLongExposureFrames,
                v -> Math.round(v) + " 帧", v -> { cfg.maxLongExposureFrames = Math.round(v); cfg.save(); }));
    }

    @Override
    public boolean method_25421() {
        return false;
    }

    private int pw() { return 360; }
    private int ph() { return 296; }
    private int px() { return (this.field_22789 - pw()) / 2; }
    private int py() { return (this.field_22790 - ph()) / 2; }

    @Override
    public void method_25394(class_332 ctx, int mx, int my, float delta) {
        ctx.method_25294(0, 0, this.field_22789, this.field_22790, 0x9906080C);
        int x = px(), y = py(), w = pw(), h = ph();

        float sc = CamUiKit.easeOutOpenScale(openMs);
        ctx.method_51448().method_22903();
        if (sc < 0.999f) {
            float cx = x + w * 0.5f, cy = y + h * 0.5f;
            ctx.method_51448().method_46416(cx, cy, 0f);
            ctx.method_51448().method_22905(sc, sc, 1f);
            ctx.method_51448().method_46416(-cx, -cy, 0f);
        }

        CamUiKit.drawPanel(ctx, x, y, w, h, CamUiKit.COL_BG_DARK, CamUiKit.COL_BORDER, true);

        // Header with 16x16 mod icon
        ctx.method_25290(CamUiKit.MOD_ICON, x + 12, y + 9, 0, 0, 16, 16, 16, 16);
        String headerTitle = inAdvancedSubPage ? "§6§l高级光学与光影兼容设置" : "§6§lCIEN 相机 §7· 主控配置台";
        ctx.method_25303(this.field_22793, headerTitle, x + 34, y + 13, CamUiKit.COL_TEXT);

        String shaderTag = "光影: " + IrisDepthBridge.getActiveShaderName();
        ctx.method_25303(this.field_22793, shaderTag, x + w - this.field_22793.method_1727(shaderTag) - 12, y + 13, 0xFF7BE8B0);

        if (!inAdvancedSubPage) {
            // Master Toggle Button (strictly bidirectional with F9 CnHubApi!)
            boolean enabled = CnHubCompat.isEnabled(CamBridge.MOD_ID);
            String toggleTxt = enabled
                    ? (CnHubCompat.isHubLoaded() ? "● 模组总开关：已开启（与 F9 总控双向同步）" : "● 模组总开关：已开启（独立运行模式）")
                    : (CnHubCompat.isHubLoaded() ? "○ 模组总开关：已关闭（点击启用并同步 F9）" : "○ 模组总开关：已关闭（点击启用）");
            CamUiKit.drawButton(ctx, this.field_22793, x + 14, y + 34, w - 28, 22, toggleTxt,
                    enabled ? 2 : 3, CamUiKit.hit(mx, my, x + 14, y + 34, w - 28, 22), false, enabled);

            int cy = y + 66;
            for (CamUiKit.Slider s : mainSliders) {
                s.setBounds(x + 16, cy, w - 32, 26);
                s.render(ctx, this.field_22793, mx, my);
                cy += 32;
            }

            // Core Independent Checkboxes
            CamUiKit.drawCheckbox(ctx, this.field_22793, x + 16, cy, w - 32, "自动导出本地无损高清 PNG",
                    cfg.saveLocalHdPng, CamUiKit.hit(mx, my, x + 16, cy, w - 32, 15));
            cy += 20;
            CamUiKit.drawCheckbox(ctx, this.field_22793, x + 16, cy, w - 32, "导出高清图附带摄影 EXIF 白边水印",
                    cfg.exportExifWatermark, CamUiKit.hit(mx, my, x + 16, cy, w - 32, 15));
            cy += 21;

            // Secondary Sub-Page Entry + Dynamic Keybinds Summary
            CamUiKit.drawButton(ctx, this.field_22793, x + 14, cy, w - 28, 20, "⚙ 高级光学、景深与光影兼容开关...  >", 0,
                    CamUiKit.hit(mx, my, x + 14, cy, w - 28, 20), false, false);
            cy += 26;

            String kDial = CamBridge.getBoundKeyName(CamBridge.KEY_DIAL_CONFIG);
            String kGal = CamBridge.getBoundKeyName(CamBridge.KEY_GALLERY);
            String kSelfie = CamBridge.getBoundKeyName(CamBridge.KEY_SELFIE);
            String kRem = CamBridge.getBoundKeyName(CamBridge.KEY_REMOTE_SHUTTER);
            ctx.method_25303(this.field_22793,
                    "§7按键: [" + kDial + "]拨盘/配置  [" + kGal + "]相册  [" + kSelfie + "]自拍  [" + kRem + "]遥控三脚架",
                    x + 16, cy, CamUiKit.COL_MUTED);
        } else {
            // Secondary Sub-Page
            int cy = y + 40;
            for (CamUiKit.Slider s : advSliders) {
                s.setBounds(x + 16, cy, w - 32, 26);
                s.render(ctx, this.field_22793, mx, my);
                cy += 34;
            }
            cy += 4;
            CamUiKit.drawCheckbox(ctx, this.field_22793, x + 16, cy, w - 32, "启用取景器实时 GPU 景深虚化预览 (Bokeh DoF)",
                    cfg.liveDofPreview, CamUiKit.hit(mx, my, x + 16, cy, w - 32, 15));
            cy += 22;
            CamUiKit.drawCheckbox(ctx, this.field_22793, x + 16, cy, w - 32, "Iris / Rethinking Voxels 深度缓冲兼容模式",
                    cfg.irisDepthCompat, CamUiKit.hit(mx, my, x + 16, cy, w - 32, 15));
            cy += 22;
            CamUiKit.drawCheckbox(ctx, this.field_22793, x + 16, cy, w - 32, "闪光灯放置短暂真实光源块（触发体素光追补光）",
                    cfg.enableVoxelFlashBlock, CamUiKit.hit(mx, my, x + 16, cy, w - 32, 15));
            cy += 22;
            CamUiKit.drawCheckbox(ctx, this.field_22793, x + 16, cy, w - 32, "拍完照片右下角滑入缩略图预览提示",
                    cfg.showShutterPreviewToast, CamUiKit.hit(mx, my, x + 16, cy, w - 32, 15));
            cy += 28;
            CamUiKit.drawButton(ctx, this.field_22793, x + 16, cy, 128, 19, "◀ 返回主配置页", 0,
                    CamUiKit.hit(mx, my, x + 16, cy, 128, 19), false, false);
            CamUiKit.drawButton(ctx, this.field_22793, x + 152, cy, 110, 19, "恢复默认参数", 4,
                    CamUiKit.hit(mx, my, x + 152, cy, 110, 19), false, false);
        }

        // Bottom Bar
        int by = y + h - 28;
        CamUiKit.drawButton(ctx, this.field_22793, x + 14, by, 130, 19, "一键领取全套摄影器材", 1,
                CamUiKit.hit(mx, my, x + 14, by, 130, 19), false, false);
        CamUiKit.drawButton(ctx, this.field_22793, x + w - 92, by, 78, 19, "保存并关闭", 2,
                CamUiKit.hit(mx, my, x + w - 92, by, 78, 19), false, false);

        ctx.method_51448().method_22909();
    }

    @Override
    public boolean method_25402(double mx, double my, int button) {
        if (button != 0) return super.method_25402(mx, my, button);
        int x = px(), y = py(), w = pw(), h = ph();

        // Bottom bar
        int by = y + h - 28;
        if (CamUiKit.hit(mx, my, x + 14, by, 130, 19)) {
            engine.sendActionToServer("give_kit", "");
            return true;
        }
        if (CamUiKit.hit(mx, my, x + w - 92, by, 78, 19)) {
            cfg.save();
            closeToParent();
            return true;
        }

        if (!inAdvancedSubPage) {
            if (CamUiKit.hit(mx, my, x + 14, y + 34, w - 28, 22)) {
                boolean next = !CnHubCompat.isEnabled(CamBridge.MOD_ID);
                engine.toggleModBidirectionalFromUi(next);
                return true;
            }
            for (CamUiKit.Slider s : mainSliders) {
                if (s.mouseClicked(mx, my)) { dragging = s; return true; }
            }
            int cy = y + 66 + mainSliders.size() * 32;
            if (CamUiKit.hit(mx, my, x + 16, cy, w - 32, 15)) { cfg.saveLocalHdPng = !cfg.saveLocalHdPng; cfg.save(); return true; }
            cy += 20;
            if (CamUiKit.hit(mx, my, x + 16, cy, w - 32, 15)) { cfg.exportExifWatermark = !cfg.exportExifWatermark; cfg.save(); return true; }
            cy += 21;
            if (CamUiKit.hit(mx, my, x + 14, cy, w - 28, 20)) { inAdvancedSubPage = true; return true; }
        } else {
            for (CamUiKit.Slider s : advSliders) {
                if (s.mouseClicked(mx, my)) { dragging = s; return true; }
            }
            int cy = y + 40 + advSliders.size() * 34 + 4;
            if (CamUiKit.hit(mx, my, x + 16, cy, w - 32, 15)) { cfg.liveDofPreview = !cfg.liveDofPreview; cfg.save(); return true; }
            cy += 22;
            if (CamUiKit.hit(mx, my, x + 16, cy, w - 32, 15)) { cfg.irisDepthCompat = !cfg.irisDepthCompat; cfg.save(); return true; }
            cy += 22;
            if (CamUiKit.hit(mx, my, x + 16, cy, w - 32, 15)) { cfg.enableVoxelFlashBlock = !cfg.enableVoxelFlashBlock; cfg.save(); return true; }
            cy += 22;
            if (CamUiKit.hit(mx, my, x + 16, cy, w - 32, 15)) { cfg.showShutterPreviewToast = !cfg.showShutterPreviewToast; cfg.save(); return true; }
            cy += 28;
            if (CamUiKit.hit(mx, my, x + 16, cy, 128, 19)) { inAdvancedSubPage = false; return true; }
            if (CamUiKit.hit(mx, my, x + 152, cy, 110, 19)) {
                CamConfig def = new CamConfig();
                cfg.saveLocalHdPng = def.saveLocalHdPng;
                cfg.exportExifWatermark = def.exportExifWatermark;
                cfg.syncMaxEdgePx = def.syncMaxEdgePx;
                cfg.syncJpegQuality = def.syncJpegQuality;
                cfg.survivalPrintNeedsPaper = def.survivalPrintNeedsPaper;
                cfg.enableVoxelFlashBlock = def.enableVoxelFlashBlock;
                cfg.liveDofPreview = def.liveDofPreview;
                cfg.irisDepthCompat = def.irisDepthCompat;
                cfg.dofStrengthMult = def.dofStrengthMult;
                cfg.maxLongExposureFrames = def.maxLongExposureFrames;
                cfg.sdCardCapacity = def.sdCardCapacity;
                cfg.showShutterPreviewToast = def.showShutterPreviewToast;
                cfg.save();
                buildSliders();
                return true;
            }
        }
        return super.method_25402(mx, my, button);
    }

    @Override
    public boolean method_25403(double mx, double my, int button, double dx, double dy) {
        if (dragging != null) return dragging.mouseDragged(mx);
        return super.method_25403(mx, my, button, dx, dy);
    }

    @Override
    public boolean method_25406(double mx, double my, int button) {
        dragging = null;
        return super.method_25406(mx, my, button);
    }

    private void closeToParent() {
        if (this.field_22787 != null) {
            this.field_22787.method_1507(parent);
        } else {
            this.method_25419();
        }
    }

    @Override
    public void method_25419() {
        cfg.save();
        closeToParent();
    }
}
