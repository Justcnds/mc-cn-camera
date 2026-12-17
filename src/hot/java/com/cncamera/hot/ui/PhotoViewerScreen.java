package com.cncamera.hot.ui;

import com.cncamera.hot.CamHotEngineImpl;
import com.cncamera.hot.CameraSettings;
import com.cncamera.hot.PhotoMetadata;
import com.cncamera.hot.PhotoStorageManager;
import com.cncamera.shell.CamBridge;
import net.minecraft.class_2561;
import net.minecraft.class_332;
import net.minecraft.class_437;

import java.util.Locale;

/**
 * Full-screen physical photograph viewer:
 *  - Front: displays the exact HD photograph directly (with its own unified HD EXIF watermark if enabled — zero duplicate borders or MC-font captions!)
 *  - Back: clean archival EXIF metadata card.
 */
public final class PhotoViewerScreen extends class_437 {
    private final PhotoMetadata meta;
    private final PhotoStorageManager storage;
    private final long openMs = System.currentTimeMillis();
    private boolean showBackExif = false;

    public PhotoViewerScreen(PhotoMetadata meta, PhotoStorageManager storage) {
        super(class_2561.method_43470("实体照片欣赏"));
        this.meta = meta;
        this.storage = storage;
    }

    @Override
    public boolean method_25421() {
        return false;
    }

    private int[] computeCardRect(PhotoStorageManager.ClientPhotoTex tex) {
        int maxW = Math.min(this.field_22789 - 48, 480);
        int maxH = Math.min(this.field_22790 - 64, 310);
        float ratio = (tex != null && tex.width > 0 && tex.height > 0)
                ? (tex.width / (float) tex.height)
                : (meta.aspectRatio > 0.2f ? meta.aspectRatio : 1.5f);
        int w = maxW;
        int h = Math.round(w / ratio);
        if (h > maxH) {
            h = maxH;
            w = Math.round(h * ratio);
        }
        w = Math.max(160, w);
        h = Math.max(120, h);
        int x = (this.field_22789 - w) / 2;
        int y = (this.field_22790 - h) / 2 - 12;
        return new int[]{x, y, w, h};
    }

    private void drawDarkPill(class_332 ctx, int x, int y, int w, int h, String label, boolean hovered, boolean primary) {
        int bg = primary ? (hovered ? 0xFFFFFFFF : 0xFFEAECEF) : (hovered ? 0xFF1F2533 : 0xFF131720);
        int bd = primary ? 0xFFFFFFFF : (hovered ? 0xFF3E485C : 0xFF262C38);
        int tc = primary ? 0xFF101319 : (hovered ? 0xFFF2F4F8 : 0xFF9AA3B5);
        ctx.method_25294(x, y, x + w, y + h, bg);
        ctx.method_25294(x, y, x + w, y + 1, bd);
        ctx.method_25294(x, y + h - 1, x + w, y + h, bd);
        ctx.method_25294(x, y, x + 1, y + h, bd);
        ctx.method_25294(x + w - 1, y, x + w, y + h, bd);
        int tw = this.field_22793.method_1727(label);
        ctx.method_25303(this.field_22793, label, x + (w - tw) / 2, y + (h - 8) / 2, tc);
    }

    @Override
    public void method_25394(class_332 ctx, int mx, int my, float delta) {
        ctx.method_25294(0, 0, this.field_22789, this.field_22790, 0xCC06080C);

        PhotoStorageManager.ClientPhotoTex tex = storage.getOrRequestClientTexture(meta.photoId);
        int[] r = computeCardRect(tex);
        int x = r[0], y = r[1], cardW = r[2], cardH = r[3];

        float sc = CamUiKit.easeOutOpenScale(openMs);
        ctx.method_51448().method_22903();
        if (sc < 0.999f) {
            float cx = x + cardW * 0.5f, cy = y + cardH * 0.5f;
            ctx.method_51448().method_46416(cx, cy, 0f);
            ctx.method_51448().method_22905(sc, sc, 1f);
            ctx.method_51448().method_46416(-cx, -cy, 0f);
        }

        // Subtle darkroom drop shadow behind the print
        ctx.method_25294(x - 3, y - 3, x + cardW + 3, y + cardH + 3, 0x66000000);

        if (!showBackExif) {
            if (tex != null) {
                CamUiKit.drawPhotoAspectFit(ctx, tex.id, tex.width, tex.height, x, y, cardW, cardH);
            } else {
                ctx.method_25294(x, y, x + cardW, y + cardH, 0xFF10131A);
                String msg = "正在加载高清照片...";
                ctx.method_25303(this.field_22793, msg, x + (cardW - this.field_22793.method_1727(msg)) / 2, y + cardH / 2 - 4, 0xFF9AA3B5);
            }
        } else {
            // Clean white archival back-of-photo EXIF card
            ctx.method_25294(x, y, x + cardW, y + cardH, 0xFFFBFBFB);
            ctx.method_25294(x, y, x + cardW, y + 1, 0xFFD8DCE3);
            ctx.method_25294(x, y + cardH - 1, x + cardW, y + cardH, 0xFFD8DCE3);
            ctx.method_25294(x, y, x + 1, y + cardH, 0xFFD8DCE3);
            ctx.method_25294(x + cardW - 1, y, x + cardW, y + cardH, 0xFFD8DCE3);

            int ty = y + 18;
            ctx.method_51433(this.field_22793, "CIEN R1  ·  EXIF 拍摄档案", x + 20, ty, 0xFF141518, false);
            ctx.method_25294(x + 18, ty + 13, x + cardW - 18, ty + 14, 0xFFE2E5EC);
            ty += 22;
            String[][] rows = {
                    {"摄影师", meta.photographer},
                    {"拍摄时间", meta.dateText},
                    {"光学参数", String.format(Locale.US, "%dmm  ·  f/%s  ·  %s", Math.round(meta.focalMm), CameraSettings.formatAperture(meta.aperture), meta.shutter)},
                    {"曝光风格", String.format(Locale.US, "%+.1f EV  ·  %s  ·  %s", meta.ev, meta.aspectLabel, meta.preset)},
                    {"拍摄坐标", String.format(Locale.US, "%s (%d, %d, %d)", meta.dimension, meta.x, meta.y, meta.z)}
            };
            for (String[] row : rows) {
                ctx.method_51433(this.field_22793, row[0], x + 20, ty, 0xFF7A808D, false);
                ctx.method_51433(this.field_22793, row[1], x + 76, ty, 0xFF181B22, false);
                ty += 18;
            }
        }

        int by2 = y + cardH + 12;
        int b1x = this.field_22789 / 2 - 96;
        drawDarkPill(ctx, b1x, by2, 110, 20, showBackExif ? "翻回正面照片" : "翻看背面 EXIF",
                CamUiKit.hit(mx, my, b1x, by2, 110, 20), true);
        drawDarkPill(ctx, b1x + 118, by2, 74, 20, "关闭",
                CamUiKit.hit(mx, my, b1x + 118, by2, 74, 20), false);

        ctx.method_51448().method_22909();
    }

    @Override
    public boolean method_25402(double mx, double my, int button) {
        if (button != 0) return super.method_25402(mx, my, button);
        PhotoStorageManager.ClientPhotoTex tex = storage.getOrRequestClientTexture(meta.photoId);
        int[] r = computeCardRect(tex);
        int by2 = r[1] + r[3] + 12;
        int b1x = this.field_22789 / 2 - 96;

        if (CamUiKit.hit(mx, my, b1x, by2, 110, 20)) {
            showBackExif = !showBackExif;
            CamHotEngineImpl.playNamedSound("photo_print", CamBridge.SOUND_FOCUS_BEEP, 0.45f, showBackExif ? 1.05f : 0.94f, 0.45f);
            return true;
        }
        if (CamUiKit.hit(mx, my, b1x + 118, by2, 74, 20)) {
            this.method_25419();
            return true;
        }
        return super.method_25402(mx, my, button);
    }
}
