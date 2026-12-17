package com.cncamera.hot.ui;

import com.cncamera.hot.CamConfig;
import com.cncamera.hot.CamHotEngineImpl;
import com.cncamera.hot.CameraPostProcessor;
import com.cncamera.hot.CameraSettings;
import com.cncamera.hot.PhotoMetadata;
import com.cncamera.hot.PhotoStorageManager;
import com.cncamera.hot.PhotoWatermarkRenderer;
import com.cncamera.shell.CamBridge;
import net.minecraft.class_1799;
import net.minecraft.class_2561;
import net.minecraft.class_310;
import net.minecraft.class_332;
import net.minecraft.class_437;
import org.lwjgl.glfw.GLFW;

import javax.imageio.ImageIO;
import java.awt.Desktop;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Redesigned Minimalist Gallery & Print Studio for CIEN R1.
 *  - Obsidian matte darkroom aesthetic with hairline 1px borders and restrained typography
 *  - Real-time WYSIWYG white-border EXIF watermark preview right on the main stage
 *  - Inline Watermark Studio controls (ON/OFF, Border Width, Brand, EXIF, Author)
 *  - Unified Print & Export pipeline: printed physical photographs and exported PNGs share
 *    the exact same watermarked image!
 */
public final class InCameraGalleryScreen extends class_437 {
    private static final int COL_BG = 0xF00B0D11;
    private static final int COL_SIDEBAR = 0xFF0E1117;
    private static final int COL_STAGE = 0xFF07090C;
    private static final int COL_SURFACE = 0xFF151922;
    private static final int COL_SURFACE_HOV = 0xFF1F2533;
    private static final int COL_LINE = 0xFF232834;
    private static final int COL_LINE_BRIGHT = 0xFF3A4356;
    private static final int COL_INK_1 = 0xFFF2F4F8;
    private static final int COL_INK_2 = 0xFF939CAE;
    private static final int COL_INK_3 = 0xFF5D6575;
    private static final int COL_CRIMSON = 0xFFD4352B;
    private static final String[] BORDER_NAMES = {"极简", "标准", "宽边"};

    private final CamHotEngineImpl engine;
    private final PhotoStorageManager storage;
    private final long openMs = System.currentTimeMillis();
    private final CamUiKit.VerticalScrollbar scrollbar = new CamUiKit.VerticalScrollbar();

    private List<PhotoMetadata> photos = new ArrayList<>();
    private boolean hasSdCard = false;
    private int selectedIdx = 0;
    private String statusMsg = "";
    private long statusUntilMs = 0L;
    private long lastNbtCheckMs = 0L;
    private int lastCameraNbtHash = 0;
    private final java.util.Set<String> pendingPreviewKeys = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public InCameraGalleryScreen(CamHotEngineImpl engine, PhotoStorageManager storage) {
        super(class_2561.method_43470("CIEN R1 相册与冲印"));
        this.engine = engine;
        this.storage = storage;
        refreshFromHeldCamera();
    }

    public void refreshFromHeldCamera() {
        class_1799 cam = engine.getClientHeldCameraStack();
        if (cam == null || cam.method_7960()) {
            photos = new ArrayList<>();
            hasSdCard = false;
            lastCameraNbtHash = 0;
        } else {
            hasSdCard = !PhotoMetadata.getInsertedSdCard(cam).method_7960();
            photos = PhotoMetadata.readPhotoList(cam);
            lastCameraNbtHash = (cam.method_7969() != null) ? cam.method_7969().hashCode() : 0;
        }
        lastNbtCheckMs = System.currentTimeMillis();
        if (selectedIdx >= photos.size()) selectedIdx = Math.max(0, photos.size() - 1);
    }

    private void refreshIfCameraChanged() {
        long now = System.currentTimeMillis();
        if (now - lastNbtCheckMs < 250L) return;
        lastNbtCheckMs = now;
        class_1799 cam = engine.getClientHeldCameraStack();
        int h = (cam != null && !cam.method_7960() && cam.method_7969() != null) ? cam.method_7969().hashCode() : 0;
        if (h != lastCameraNbtHash) {
            refreshFromHeldCamera();
        }
    }

    private void toast(String msg) {
        statusMsg = msg;
        statusUntilMs = System.currentTimeMillis() + 3200L;
    }

    @Override
    public boolean method_25421() {
        return false;
    }

    private int pw() { return Math.min(this.field_22789 - 24, 548); }
    private int ph() { return Math.min(this.field_22790 - 24, 330); }
    private int px() { return (this.field_22789 - pw()) / 2; }
    private int py() { return (this.field_22790 - ph()) / 2; }

    private void drawHairlineBox(class_332 ctx, int x, int y, int w, int h, int bg, int border) {
        ctx.method_25294(x, y, x + w, y + h, bg);
        ctx.method_25294(x, y, x + w, y + 1, border);
        ctx.method_25294(x, y + h - 1, x + w, y + h, border);
        ctx.method_25294(x, y, x + 1, y + h, border);
        ctx.method_25294(x + w - 1, y, x + w, y + h, border);
    }

    private void drawPill(class_332 ctx, int x, int y, int w, int h, String label,
                          boolean active, boolean hovered, boolean danger, boolean primary) {
        int bg, bd, txtCol;
        if (primary) {
            bg = hovered ? 0xFFFFFFFF : 0xFFEAECEF;
            bd = 0xFFFFFFFF;
            txtCol = 0xFF101319;
        } else if (danger) {
            bg = hovered ? 0xFF6E2121 : 0xFF181418;
            bd = hovered ? 0xFFB83A3A : 0xFF332227;
            txtCol = hovered ? 0xFFFFEAEA : 0xFFC77777;
        } else if (active) {
            bg = hovered ? 0xFF283142 : 0xFF1E2533;
            bd = 0xFF7B8CA8;
            txtCol = COL_INK_1;
        } else {
            bg = hovered ? COL_SURFACE_HOV : COL_SURFACE;
            bd = hovered ? COL_LINE_BRIGHT : COL_LINE;
            txtCol = hovered ? COL_INK_1 : COL_INK_2;
        }
        drawHairlineBox(ctx, x, y, w, h, bg, bd);
        int tw = this.field_22793.method_1727(label);
        ctx.method_25303(this.field_22793, label, x + (w - tw) / 2, y + (h - 8) / 2, txtCol);
    }

    @Override
    public void method_25394(class_332 ctx, int mx, int my, float delta) {
        refreshIfCameraChanged();
        CamConfig cfg = engine.getConfig();
        ctx.method_25294(0, 0, this.field_22789, this.field_22790, 0xB804060A);

        int x = px(), y = py(), w = pw(), h = ph();
        float sc = CamUiKit.easeOutOpenScale(openMs);
        ctx.method_51448().method_22903();
        if (sc < 0.999f) {
            float cx = x + w * 0.5f, cy = y + h * 0.5f;
            ctx.method_51448().method_46416(cx, cy, 0f);
            ctx.method_51448().method_22905(sc, sc, 1f);
            ctx.method_51448().method_46416(-cx, -cy, 0f);
        }

        // Main darkroom shell
        drawHairlineBox(ctx, x, y, w, h, COL_BG, COL_LINE);

        // Minimalist Header (30px)
        int headerH = 30;
        ctx.method_25294(x + 1, y + headerH, x + w - 1, y + headerH + 1, COL_LINE);
        // Crimson Leica-style indicator dot + brand
        ctx.method_25294(x + 13, y + 13, x + 17, y + 17, COL_CRIMSON);
        ctx.method_25303(this.field_22793, "CIEN R1", x + 23, y + 11, COL_INK_1);
        String storageBadge = (hasSdCard ? "SD 存储卡" : "机身内存") + "  ·  " + photos.size() + "/" + cfg.sdCardCapacity;
        ctx.method_25303(this.field_22793, storageBadge, x + 76, y + 11, COL_INK_3);

        // Header right utility pills
        int closeW = 24, dirW = 58, sdW = 68;
        int closeX = x + w - closeW - 8;
        int dirX = closeX - dirW - 5;
        int sdX = dirX - sdW - 5;
        drawPill(ctx, sdX, y + 7, sdW, 17, hasSdCard ? "弹出 SD" : "插入 SD", hasSdCard,
                CamUiKit.hit(mx, my, sdX, y + 7, sdW, 17), false, false);
        drawPill(ctx, dirX, y + 7, dirW, 17, "原图目录", false,
                CamUiKit.hit(mx, my, dirX, y + 7, dirW, 17), false, false);
        drawPill(ctx, closeX, y + 7, closeW, 17, "×", false,
                CamUiKit.hit(mx, my, closeX, y + 7, closeW, 17), false, false);

        // Left Filmstrip Sidebar
        int listX = x + 1, listY = y + headerH + 1, listW = 162, listH = h - headerH - 2;
        ctx.method_25294(listX, listY, listX + listW, listY + listH, COL_SIDEBAR);
        ctx.method_25294(listX + listW, listY, listX + listW + 1, listY + listH, COL_LINE);

        int cols = 2, gap = 6;
        int cellW = 70, cellH = 52;
        int rows = (photos.size() + cols - 1) / cols;
        int contentH = Math.max(listH, rows * (cellH + gap) + gap + 4);
        scrollbar.updateSmooth(contentH, listH - 8);

        ctx.method_44379(listX + 2, listY + 2, listX + listW - 8, listY + listH - 2);
        if (photos.isEmpty()) {
            String emp1 = "暂无照片";
            String emp2 = "举机左键快门拍摄";
            ctx.method_25303(this.field_22793, emp1, listX + (listW - this.field_22793.method_1727(emp1)) / 2, listY + listH / 2 - 10, COL_INK_2);
            ctx.method_25303(this.field_22793, emp2, listX + (listW - this.field_22793.method_1727(emp2)) / 2, listY + listH / 2 + 4, COL_INK_3);
        } else {
            int scrollOff = (int) Math.round(scrollbar.scrollY);
            for (int i = 0; i < photos.size(); i++) {
                int c = i % cols, r = i / cols;
                int tx = listX + 7 + c * (cellW + gap);
                int ty = listY + 7 + r * (cellH + gap) - scrollOff;
                if (ty + cellH < listY || ty > listY + listH) continue;

                boolean sel = (i == selectedIdx);
                boolean hov = CamUiKit.hit(mx, my, tx, ty, cellW, cellH)
                        && my >= listY + 2 && my <= listY + listH - 2;
                int bd = sel ? 0xFFF2F4F8 : (hov ? 0xFF5A657A : 0xFF1D222D);
                drawHairlineBox(ctx, tx, ty, cellW, cellH, COL_STAGE, bd);

                PhotoMetadata m = photos.get(i);
                PhotoStorageManager.ClientPhotoTex tex = storage.getOrRequestClientTexture(m.photoId);
                if (tex != null) {
                    CamUiKit.drawPhotoAspectFit(ctx, tex.id, tex.width, tex.height, tx + 2, ty + 2, cellW - 4, cellH - 4);
                } else {
                    ctx.method_25303(this.field_22793, "...", tx + cellW / 2 - 5, ty + cellH / 2 - 4, COL_INK_3);
                }
                // Subtle translucent bottom focal tag
                ctx.method_25294(tx + 1, ty + cellH - 12, tx + cellW - 1, ty + cellH - 1, 0xA807090C);
                String tag = Math.round(m.focalMm) + "mm";
                ctx.method_25303(this.field_22793, tag, tx + 4, ty + cellH - 10, sel ? COL_INK_1 : COL_INK_2);
            }
        }
        ctx.method_44380();
        scrollbar.render(ctx, listX + listW - 5, listY + 4, 3, listH - 8, contentH, mx, my);

        // Right Main Preview + Watermark Studio + Action Bar
        int rx = listX + listW + 12;
        int rw = x + w - rx - 12;
        int stageY = listY + 10;
        int bottomAreaH = 82; // metadata (14) + watermark pills (24) + action bar (28) + padding
        int stageH = listH - bottomAreaH - 16;

        drawHairlineBox(ctx, rx, stageY, rw, stageH, COL_STAGE, 0xFF1A1E28);

        PhotoMetadata selMeta = (selectedIdx >= 0 && selectedIdx < photos.size()) ? photos.get(selectedIdx) : null;
        if (selMeta != null) {
            PhotoStorageManager.ClientPhotoTex tex = storage.getOrRequestClientTexture(selMeta.photoId);
            if (tex != null) {
                renderLivePreviewWithWatermark(ctx, tex, selMeta, cfg, rx + 8, stageY + 8, rw - 16, stageH - 16);
            } else {
                String loadTxt = "正在同步照片纹理...";
                ctx.method_25303(this.field_22793, loadTxt, rx + (rw - this.field_22793.method_1727(loadTxt)) / 2, stageY + stageH / 2 - 4, COL_INK_3);
            }

            // Clean Single-Line Metadata Strip (no .zip clutter!)
            int metaY = stageY + stageH + 7;
            String leftMeta = String.format(Locale.US, "%dmm · f/%s · %s · %s",
                    Math.round(selMeta.focalMm), CameraSettings.formatAperture(selMeta.aperture),
                    selMeta.shutter, selMeta.preset);
            String rightMeta = selMeta.photographer + "  " + trimDate(selMeta.dateText);
            ctx.method_25303(this.field_22793, leftMeta, rx + 2, metaY, COL_INK_1);
            int rmw = this.field_22793.method_1727(rightMeta);
            ctx.method_25303(this.field_22793, rightMeta, rx + rw - rmw - 2, metaY, COL_INK_3);

            // Watermark Studio Settings Strip (5 crisp interactive pills)
            int wmY = metaY + 14;
            int wmGap = 4;
            int wmW = (rw - wmGap * 4) / 5;
            String[] wmLabels = {
                    "水印: " + (cfg.exportExifWatermark ? "开" : "关"),
                    "白边: " + BORDER_NAMES[Math.max(0, Math.min(2, cfg.watermarkBorderStyle))],
                    "机型: " + (cfg.watermarkShowBrand ? "显" : "隐"),
                    "参数: " + (cfg.watermarkShowExif ? "显" : "隐"),
                    "署名: " + (cfg.watermarkShowAuthor ? "显" : "隐")
            };
            boolean[] wmActives = {
                    cfg.exportExifWatermark,
                    cfg.exportExifWatermark,
                    cfg.exportExifWatermark && cfg.watermarkShowBrand,
                    cfg.exportExifWatermark && cfg.watermarkShowExif,
                    cfg.exportExifWatermark && cfg.watermarkShowAuthor
            };
            for (int i = 0; i < 5; i++) {
                int bx = rx + i * (wmW + wmGap);
                int bw = (i == 4) ? (rx + rw - bx) : wmW;
                drawPill(ctx, bx, wmY, bw, 18, wmLabels[i], wmActives[i],
                        CamUiKit.hit(mx, my, bx, wmY, bw, 18), false, false);
            }

            // Bottom Action Bar (3 refined buttons: Print, Export HD, Delete)
            int actY = wmY + 24;
            int delW = 54;
            int mainGap = 6;
            int expW = 104;
            int printW = rw - delW - expW - mainGap * 2;
            drawPill(ctx, rx, actY, printW, 22,
                    cfg.exportExifWatermark ? "打印水印照片" : "打印原片照片",
                    false, CamUiKit.hit(mx, my, rx, actY, printW, 22), false, true);
            drawPill(ctx, rx + printW + mainGap, actY, expW, 22,
                    cfg.exportExifWatermark ? "导出水印图" : "导出高清原图",
                    false, CamUiKit.hit(mx, my, rx + printW + mainGap, actY, expW, 22), false, false);
            drawPill(ctx, rx + rw - delW, actY, delW, 22, "删除",
                    false, CamUiKit.hit(mx, my, rx + rw - delW, actY, delW, 22), true, false);
        } else {
            String hint = "选择左侧照片预览、调整水印与冲印";
            ctx.method_25303(this.field_22793, hint, rx + (rw - this.field_22793.method_1727(hint)) / 2, stageY + stageH / 2 - 4, COL_INK_3);
        }

        // Subtle status toast in header center if active
        if (System.currentTimeMillis() < statusUntilMs && !statusMsg.isEmpty()) {
            int stW = this.field_22793.method_1727(statusMsg);
            ctx.method_25294(rx, stageY + stageH - 18, rx + stW + 14, stageY + stageH - 2, 0xD00B0D11);
            ctx.method_25303(this.field_22793, statusMsg, rx + 7, stageY + stageH - 14, COL_INK_1);
        }

        ctx.method_51448().method_22909();
    }

    private static String computeWatermarkTag(CamConfig cfg) {
        return "w" + (cfg.exportExifWatermark ? 1 : 0)
                + Math.max(0, Math.min(2, cfg.watermarkBorderStyle))
                + (cfg.watermarkShowBrand ? 1 : 0)
                + (cfg.watermarkShowExif ? 1 : 0)
                + (cfg.watermarkShowAuthor ? 1 : 0);
    }

    /**
     * Renders the ACTUAL HD PhotoWatermarkRenderer image directly on the preview stage
     * (100% identical HD font & layout to exported PNGs and printed physical photos — ZERO MC-font mockups!).
     */
    private void renderLivePreviewWithWatermark(class_332 ctx, PhotoStorageManager.ClientPhotoTex rawTex,
                                                PhotoMetadata meta, CamConfig cfg,
                                                int areaX, int areaY, int areaW, int areaH) {
        if (!cfg.exportExifWatermark) {
            CamUiKit.drawPhotoAspectFit(ctx, rawTex.id, rawTex.width, rawTex.height, areaX, areaY, areaW, areaH);
            return;
        }
        String previewKey = PhotoStorageManager.sanitizeId(meta.photoId) + "_" + computeWatermarkTag(cfg);
        PhotoStorageManager.ClientPhotoTex wmTex = storage.getOrRequestClientTexture(previewKey);
        if (wmTex != null) {
            CamUiKit.drawPhotoAspectFit(ctx, wmTex.id, wmTex.width, wmTex.height, areaX, areaY, areaW, areaH);
            return;
        }
        // Show clean photo while generating the real HD watermark preview in the background (~30ms)
        CamUiKit.drawPhotoAspectFit(ctx, rawTex.id, rawTex.width, rawTex.height, areaX, areaY, areaW, areaH);
        if (pendingPreviewKeys.add(previewKey)) {
            storage.submitIo(() -> {
                try {
                    BufferedImage src = loadCleanSourceImage(meta);
                    if (src == null) return;
                    BufferedImage framed = PhotoWatermarkRenderer.isAlreadyWatermarked(src)
                            ? src
                            : PhotoWatermarkRenderer.applyExifFrame(src, meta, cfg);
                    int fw = framed.getWidth(), fh = framed.getHeight();
                    int maxEdge = Math.max(1440, cfg.syncMaxEdgePx);
                    int sw = fw, sh = fh;
                    if (Math.max(fw, fh) > maxEdge) {
                        double scale = (double) maxEdge / Math.max(fw, fh);
                        sw = Math.max(16, (int) Math.round(fw * scale));
                        sh = Math.max(16, (int) Math.round(fh * scale));
                    }
                    BufferedImage scaled = (sw == fw && sh == fh) ? framed : new BufferedImage(sw, sh, BufferedImage.TYPE_INT_RGB);
                    if (scaled != framed) {
                        Graphics2D g2 = scaled.createGraphics();
                        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                        g2.drawImage(framed, 0, 0, sw, sh, null);
                        g2.dispose();
                    }
                    byte[] jpeg = CameraPostProcessor.encodeJpeg(scaled, 0.93f);
                    storage.registerClientPhotoBytes(previewKey, jpeg);
                } catch (Throwable ignored) {
                } finally {
                    pendingPreviewKeys.remove(previewKey);
                }
            });
        }
    }

    private static String trimDate(String s) {
        if (s == null) return "";
        return s.length() > 16 ? s.substring(0, 16) : s;
    }

    @Override
    public boolean method_25402(double mx, double my, int button) {
        if (button != 0) return super.method_25402(mx, my, button);
        CamConfig cfg = engine.getConfig();
        int x = px(), y = py(), w = pw(), h = ph();

        // Header buttons
        int closeW = 24, dirW = 58, sdW = 68;
        int closeX = x + w - closeW - 8;
        int dirX = closeX - dirW - 5;
        int sdX = dirX - sdW - 5;
        if (CamUiKit.hit(mx, my, closeX, y + 7, closeW, 17)) {
            this.method_25419();
            return true;
        }
        if (CamUiKit.hit(mx, my, dirX, y + 7, dirW, 17)) {
            openLocalFolder();
            return true;
        }
        if (CamUiKit.hit(mx, my, sdX, y + 7, sdW, 17)) {
            engine.sendActionToServer(hasSdCard ? "eject_sd" : "insert_sd", "");
            toast(hasSdCard ? "已请求弹出 SD 存储卡..." : "已请求插入背包中的 SD 存储卡...");
            return true;
        }

        // Scrollbar & Thumbnails
        int headerH = 30;
        int listX = x + 1, listY = y + headerH + 1, listW = 162, listH = h - headerH - 2;
        int cols = 2, gap = 6, cellW = 70, cellH = 52;
        int rows = (photos.size() + cols - 1) / cols;
        int contentH = Math.max(listH, rows * (cellH + gap) + gap + 4);
        if (scrollbar.mouseClicked(mx, my, listX + listW - 7, listY + 4, 6, listH - 8, contentH)) {
            return true;
        }

        if (mx >= listX + 2 && mx <= listX + listW - 8 && my >= listY + 2 && my <= listY + listH - 2) {
            int scrollOff = (int) Math.round(scrollbar.scrollY);
            for (int i = 0; i < photos.size(); i++) {
                int c = i % cols, r = i / cols;
                int tx = listX + 7 + c * (cellW + gap);
                int ty = listY + 7 + r * (cellH + gap) - scrollOff;
                if (CamUiKit.hit(mx, my, tx, ty, cellW, cellH)) {
                    selectedIdx = i;
                    CamHotEngineImpl.playNamedSound("dial_tick", CamBridge.SOUND_TIMER_TICK, 0.25f, 1.15f, 0.12f);
                    return true;
                }
            }
        }

        // Right studio controls & actions
        PhotoMetadata selMeta = (selectedIdx >= 0 && selectedIdx < photos.size()) ? photos.get(selectedIdx) : null;
        if (selMeta != null) {
            int rx = listX + listW + 12;
            int rw = x + w - rx - 12;
            int stageY = listY + 10;
            int stageH = listH - 82 - 16;
            int metaY = stageY + stageH + 7;
            int wmY = metaY + 14;
            int wmGap = 4;
            int wmW = (rw - wmGap * 4) / 5;

            // Watermark Studio 5 pills
            for (int i = 0; i < 5; i++) {
                int bx = rx + i * (wmW + wmGap);
                int bw = (i == 4) ? (rx + rw - bx) : wmW;
                if (CamUiKit.hit(mx, my, bx, wmY, bw, 18)) {
                    switch (i) {
                        case 0 -> cfg.exportExifWatermark = !cfg.exportExifWatermark;
                        case 1 -> {
                            cfg.exportExifWatermark = true;
                            cfg.watermarkBorderStyle = (cfg.watermarkBorderStyle + 1) % 3;
                        }
                        case 2 -> {
                            cfg.exportExifWatermark = true;
                            cfg.watermarkShowBrand = !cfg.watermarkShowBrand;
                        }
                        case 3 -> {
                            cfg.exportExifWatermark = true;
                            cfg.watermarkShowExif = !cfg.watermarkShowExif;
                        }
                        case 4 -> {
                            cfg.exportExifWatermark = true;
                            cfg.watermarkShowAuthor = !cfg.watermarkShowAuthor;
                        }
                    }
                    cfg.save();
                    CamHotEngineImpl.playNamedSound("dial_tick", CamBridge.SOUND_TIMER_TICK, 0.30f, 1.05f, 0.15f);
                    return true;
                }
            }

            // Bottom Action Bar
            int actY = wmY + 24;
            int delW = 54, mainGap = 6, expW = 104;
            int printW = rw - delW - expW - mainGap * 2;
            if (CamUiKit.hit(mx, my, rx, actY, printW, 22)) {
                printUnifiedPhoto(selMeta, cfg);
                return true;
            }
            if (CamUiKit.hit(mx, my, rx + printW + mainGap, actY, expW, 22)) {
                exportUnifiedPhoto(selMeta, cfg);
                return true;
            }
            if (CamUiKit.hit(mx, my, rx + rw - delW, actY, delW, 22)) {
                engine.sendActionToServer("delete_photo", selMeta.photoId);
                CamHotEngineImpl.playNamedSound("dial_tick", CamBridge.SOUND_TIMER_TICK, 0.45f, 0.80f, 0.22f);
                toast("已删除照片");
                return true;
            }
        }
        return super.method_25402(mx, my, button);
    }

    /**
     * Loads the clean unwatermarked source image for this photo (preferring raw cache so watermark settings
     * can be changed freely without double-wrapping!).
     */
    private BufferedImage loadCleanSourceImage(PhotoMetadata meta) throws Exception {
        Path cacheFile = storage.getClientCacheDir().resolve(PhotoStorageManager.sanitizeId(meta.photoId) + ".jpg");
        if (Files.isRegularFile(cacheFile)) {
            BufferedImage cImg = ImageIO.read(cacheFile.toFile());
            if (cImg != null && !PhotoWatermarkRenderer.isAlreadyWatermarked(cImg)) {
                return cImg;
            }
        }
        if (meta.localHdPath != null && !meta.localHdPath.isBlank()) {
            Path p = Path.of(meta.localHdPath);
            if (Files.isRegularFile(p) && p.toString().toLowerCase(Locale.ROOT).endsWith(".png")) {
                BufferedImage hd = ImageIO.read(p.toFile());
                if (hd != null) return hd;
            }
        }
        if (Files.isRegularFile(cacheFile)) {
            return ImageIO.read(cacheFile.toFile());
        }
        return null;
    }

    /**
     * Unified Print: prints a physical photograph item using the EXACT SAME watermarked image
     * configured in the Watermark Studio!
     */
    private void printUnifiedPhoto(PhotoMetadata meta, CamConfig cfg) {
        if (meta == null) return;
        CamHotEngineImpl.playNamedSound("photo_print", CamBridge.SOUND_FOCUS_BEEP, 0.55f, 1.0f, 0.55f);
        if (!cfg.exportExifWatermark) {
            engine.sendActionToServer("print_photo", meta.toJson());
            toast("已冲印原片实体照片并放入背包");
            return;
        }
        toast("正在冲印带水印的实体照片...");
        final int maxEdge = Math.max(1440, cfg.syncMaxEdgePx);
        final String wmTag = computeWatermarkTag(cfg);
        storage.submitIo(() -> {
            try {
                BufferedImage src = loadCleanSourceImage(meta);
                if (src == null) {
                    class_310 mc = class_310.method_1551();
                    if (mc != null) mc.execute(() -> {
                        engine.sendActionToServer("print_photo", meta.toJson());
                        toast("已冲印实体照片并放入背包");
                    });
                    return;
                }
                BufferedImage framed = PhotoWatermarkRenderer.isAlreadyWatermarked(src)
                        ? src
                        : PhotoWatermarkRenderer.applyExifFrame(src, meta, cfg);

                int fw = framed.getWidth(), fh = framed.getHeight();
                int sw = fw, sh = fh;
                if (Math.max(fw, fh) > maxEdge) {
                    double scale = (double) maxEdge / Math.max(fw, fh);
                    sw = Math.max(16, (int) Math.round(fw * scale));
                    sh = Math.max(16, (int) Math.round(fh * scale));
                }
                BufferedImage scaled = (sw == fw && sh == fh) ? framed : new BufferedImage(sw, sh, BufferedImage.TYPE_INT_RGB);
                if (scaled != framed) {
                    Graphics2D g2 = scaled.createGraphics();
                    g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                    g2.drawImage(framed, 0, 0, sw, sh, null);
                    g2.dispose();
                }
                byte[] jpeg = CameraPostProcessor.encodeJpeg(scaled, 0.93f);

                PhotoMetadata printMeta = PhotoMetadata.fromJson(meta.toJson());
                printMeta.photoId = PhotoStorageManager.sanitizeId(meta.photoId) + "_" + wmTag;
                printMeta.aspectRatio = fw / (float) Math.max(1, fh);

                class_310 mc = class_310.method_1551();
                if (mc != null) {
                    mc.execute(() -> {
                        storage.registerClientPhotoBytes(printMeta.photoId, jpeg);
                        storage.uploadPhotoToServer(printMeta.photoId, jpeg, printMeta);
                        engine.sendActionToServer("print_photo", printMeta.toJson());
                        toast("已冲印水印实体照片并放入背包");
                    });
                }
            } catch (Throwable t) {
                toast("冲印失败: " + t.getMessage());
            }
        });
    }

    private void exportUnifiedPhoto(PhotoMetadata meta, CamConfig cfg) {
        if (meta == null) return;
        CamHotEngineImpl.playNamedSound("photo_print", CamBridge.SOUND_FOCUS_BEEP, 0.55f, 1.15f, 0.45f);
        toast(cfg.exportExifWatermark ? "正在导出高清 EXIF 水印图..." : "正在导出高清原图...");
        storage.submitIo(() -> {
            try {
                BufferedImage src = loadCleanSourceImage(meta);
                if (src == null) {
                    toast("未找到本地照片缓存");
                    return;
                }
                BufferedImage outImg = (cfg.exportExifWatermark && !PhotoWatermarkRenderer.isAlreadyWatermarked(src))
                        ? PhotoWatermarkRenderer.applyExifFrame(src, meta, cfg)
                        : src;
                Path outDir = storage.getLocalHdScreenshotDir();
                Files.createDirectories(outDir);
                String shortId = PhotoStorageManager.sanitizeId(meta.photoId);
                if (shortId.length() > 8) shortId = shortId.substring(0, 8);
                String prefix = cfg.exportExifWatermark ? "EXIF_" : "RAW_";
                Path outFile = outDir.resolve(prefix + Math.round(meta.focalMm) + "mm_" + shortId + ".png");
                ImageIO.write(outImg, "png", outFile.toFile());
                toast("已导出: " + outFile.getFileName());
            } catch (Throwable t) {
                toast("导出失败: " + t.getMessage());
            }
        });
    }

    private void openLocalFolder() {
        try {
            Path dir = storage.getLocalHdScreenshotDir();
            Files.createDirectories(dir);
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(dir.toFile());
            } else {
                new ProcessBuilder("explorer.exe", dir.toAbsolutePath().toString()).start();
            }
            toast("已打开本地高清照片文件夹");
        } catch (Throwable t) {
            try {
                new ProcessBuilder("explorer.exe", storage.getLocalHdScreenshotDir().toAbsolutePath().toString()).start();
                toast("已打开本地高清照片文件夹");
            } catch (Throwable ignored) {
                toast("无法打开目录: " + t.getMessage());
            }
        }
    }

    @Override
    public boolean method_25403(double mx, double my, int button, double dx, double dy) {
        int x = px(), y = py(), h = ph();
        int listY = y + 31, listH = h - 32;
        int rows = (photos.size() + 1) / 2;
        int contentH = Math.max(listH, rows * 58 + 10);
        if (scrollbar.mouseDragged(my, listY + 4, listH - 8, contentH)) return true;
        return super.method_25403(mx, my, button, dx, dy);
    }

    @Override
    public boolean method_25406(double mx, double my, int button) {
        scrollbar.mouseReleased();
        return super.method_25406(mx, my, button);
    }

    @Override
    public boolean method_25401(double mx, double my, double horiz, double vert) {
        int h = ph();
        int listH = h - 32;
        int rows = (photos.size() + 1) / 2;
        int contentH = Math.max(listH, rows * 58 + 10);
        scrollbar.onWheel(vert, contentH, listH - 8);
        return true;
    }

    @Override
    public boolean method_25404(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.method_25419();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_UP) {
            if (!photos.isEmpty()) selectedIdx = Math.max(0, selectedIdx - 1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT || keyCode == GLFW.GLFW_KEY_DOWN) {
            if (!photos.isEmpty()) selectedIdx = Math.min(photos.size() - 1, selectedIdx + 1);
            return true;
        }
        return super.method_25404(keyCode, scanCode, modifiers);
    }
}
