package com.cncamera.hot.ui;

import com.cncamera.hot.CamHotEngineImpl;
import com.cncamera.hot.CameraSettings;
import com.cncamera.hot.PhotoMetadata;
import com.cncamera.hot.PhotoStorageManager;
import com.cncamera.shell.CamBridge;
import com.cncamera.shell.PhotoAlbumBlockEntity;
import com.cncamera.shell.PhotoAlbumEntity;
import net.minecraft.class_1799;
import net.minecraft.class_2338;
import net.minecraft.class_2561;
import net.minecraft.class_310;
import net.minecraft.class_332;
import net.minecraft.class_437;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Tactile Physical Hardcover Photo Album Screen:
 *  - Rich walnut-leather hardcover binding with brass corner protectors & gold-foil trim
 *  - Stepped multi-layer cream paper page edges & realistic curved center book gutter shadow
 *  - Crimson silk bookmark ribbon tucked at the spine
 *  - Photos mounted onto archival ivory linen pages with classic photo-mounting corners & drop shadow
 */
public final class PhotoAlbumScreen extends class_437 {
    private static final int COL_LEATHER = 0xFF3A251B;
    private static final int COL_LEATHER_DARK = 0xFF23150E;
    private static final int COL_GOLD_FOIL = 0xFF8C6B43;
    private static final int COL_BRASS = 0xFFC8A464;
    private static final int COL_PAPER_L = 0xFFF5F0E6;
    private static final int COL_PAPER_R = 0xFFF7F2E8;
    private static final int COL_PAPER_EDGE_1 = 0xFFE3DACB;
    private static final int COL_PAPER_EDGE_2 = 0xFFD0C4B1;
    private static final int COL_INK_DARK = 0xFF2E2620;
    private static final int COL_INK_MUTED = 0xFF7D7164;
    private static final int COL_RIBBON = 0xFFA82C26;
    private static final int COL_RIBBON_DARK = 0xFF751D19;

    private final CamHotEngineImpl engine;
    private final PhotoStorageManager storage;
    private final int placedAlbumEntityId;
    private final class_2338 placedAlbumPos;
    private final long openMs = System.currentTimeMillis();
    private List<PhotoMetadata> pages = new ArrayList<>();
    private int spreadIndex = 0;

    public PhotoAlbumScreen(CamHotEngineImpl engine, PhotoStorageManager storage) {
        this(engine, storage, -1, null);
    }

    public PhotoAlbumScreen(CamHotEngineImpl engine, PhotoStorageManager storage, int placedAlbumEntityId) {
        this(engine, storage, placedAlbumEntityId, null);
    }

    public PhotoAlbumScreen(CamHotEngineImpl engine, PhotoStorageManager storage, class_2338 placedAlbumPos) {
        this(engine, storage, -1, placedAlbumPos);
    }

    private PhotoAlbumScreen(CamHotEngineImpl engine, PhotoStorageManager storage, int placedAlbumEntityId, class_2338 placedAlbumPos) {
        super(class_2561.method_43470("精装旅行相册"));
        this.engine = engine;
        this.storage = storage;
        this.placedAlbumEntityId = placedAlbumEntityId;
        this.placedAlbumPos = placedAlbumPos;
        refresh();
    }

    private void refresh() {
        class_1799 album = class_1799.field_8037;
        if (placedAlbumPos != null) {
            class_310 mc = class_310.method_1551();
            if (mc != null && mc.field_1687 != null && mc.field_1687.method_8321(placedAlbumPos) instanceof PhotoAlbumBlockEntity be) {
                album = be.getAlbumStack();
            }
        } else if (placedAlbumEntityId >= 0) {
            class_310 mc = class_310.method_1551();
            if (mc != null && mc.field_1687 != null && mc.field_1687.method_8469(placedAlbumEntityId) instanceof PhotoAlbumEntity ae) {
                album = ae.getAlbumStack();
            }
        } else {
            album = engine.getClientHeldAlbumStack();
        }
        pages = (album != null && !album.method_7960()) ? PhotoMetadata.readPhotoListDirect(album) : new ArrayList<>();
        int maxSpread = Math.max(0, (pages.size() - 1) / 2);
        if (spreadIndex > maxSpread) spreadIndex = maxSpread;
    }

    private String placedTargetPrefix() {
        if (placedAlbumPos != null) {
            return "block:" + placedAlbumPos.method_10263() + "," + placedAlbumPos.method_10264() + "," + placedAlbumPos.method_10260();
        }
        if (placedAlbumEntityId >= 0) {
            return String.valueOf(placedAlbumEntityId);
        }
        return "";
    }

    @Override
    public boolean method_25421() {
        return false;
    }

    private void drawBookButton(class_332 ctx, int x, int y, int w, int h, String label,
                                boolean hovered, boolean primary, boolean disabled) {
        int bg, bd, tc;
        if (disabled) {
            bg = 0xCC1A1512;
            bd = 0xFF2E2520;
            tc = 0xFF5C5047;
        } else if (primary) {
            bg = hovered ? 0xFFF6EFE2 : 0xFFEADFCC;
            bd = 0xFFC8A464;
            tc = 0xFF2B1D14;
        } else {
            bg = hovered ? 0xEE3C2A20 : 0xDD261B15;
            bd = hovered ? 0xFFB8925A : 0xFF5A4333;
            tc = hovered ? 0xFFF8F2E7 : 0xFFD8CBB8;
        }
        ctx.method_25294(x, y, x + w, y + h, bg);
        ctx.method_25294(x, y, x + w, y + 1, bd);
        ctx.method_25294(x, y + h - 1, x + w, y + h, bd);
        ctx.method_25294(x, y, x + 1, y + h, bd);
        ctx.method_25294(x + w - 1, y, x + w, y + h, bd);
        int tw = this.field_22793.method_1727(label);
        ctx.method_25303(this.field_22793, label, x + (w - tw) / 2, y + (h - 8) / 2, tc);
    }

    /**
     * Draws classic triangular/L-shaped black/gold archival photo-mounting corners on the 4 corners of a mounted print.
     */
    private static void drawPhotoCorners(class_332 ctx, int x, int y, int w, int h) {
        int c = 0xFF3E352E;
        int len = 7, th = 2;
        // Top-Left
        ctx.method_25294(x - 1, y - 1, x + len, y - 1 + th, c);
        ctx.method_25294(x - 1, y - 1, x - 1 + th, y + len, c);
        // Top-Right
        ctx.method_25294(x + w - len, y - 1, x + w + 1, y - 1 + th, c);
        ctx.method_25294(x + w + 1 - th, y - 1, x + w + 1, y + len, c);
        // Bottom-Left
        ctx.method_25294(x - 1, y + h + 1 - th, x + len, y + h + 1, c);
        ctx.method_25294(x - 1, y + h - len, x - 1 + th, y + h + 1, c);
        // Bottom-Right
        ctx.method_25294(x + w - len, y + h + 1 - th, x + w + 1, y + h + 1, c);
        ctx.method_25294(x + w + 1 - th, y + h - len, x + w + 1, y + h + 1, c);
    }

    @Override
    public void method_25394(class_332 ctx, int mx, int my, float delta) {
        refresh();
        ctx.method_25294(0, 0, this.field_22789, this.field_22790, 0xBB0B0806);

        int w = Math.min(this.field_22789 - 32, 504);
        int h = Math.min(this.field_22790 - 56, 286);
        int x = (this.field_22789 - w) / 2;
        int y = (this.field_22790 - h) / 2 - 10;

        float sc = CamUiKit.easeOutOpenScale(openMs);
        ctx.method_51448().method_22903();
        if (sc < 0.999f) {
            float cx = x + w * 0.5f, cy = y + h * 0.5f;
            ctx.method_51448().method_46416(cx, cy, 0f);
            ctx.method_51448().method_22905(sc, sc, 1f);
            ctx.method_51448().method_46416(-cx, -cy, 0f);
        }

        // 1. Soft table drop-shadow under the open hardcover album
        ctx.method_25294(x - 4, y + 3, x + w + 6, y + h + 8, 0x77000000);
        ctx.method_25294(x - 2, y + 1, x + w + 3, y + h + 4, 0x55000000);

        // 2. Walnut Leather Hardcover Binding + Inner Gold-Foil Debossed Line
        ctx.method_25294(x, y, x + w, y + h, COL_LEATHER);
        ctx.method_25294(x, y, x + w, y + 2, COL_LEATHER_DARK);
        ctx.method_25294(x, y + h - 2, x + w, y + h, COL_LEATHER_DARK);
        ctx.method_25294(x, y, x + 2, y + h, COL_LEATHER_DARK);
        ctx.method_25294(x + w - 2, y, x + w, y + h, COL_LEATHER_DARK);

        // Subtle gold-foil tooling line around cover edge
        ctx.method_25294(x + 4, y + 4, x + w - 4, y + 5, COL_GOLD_FOIL);
        ctx.method_25294(x + 4, y + h - 5, x + w - 4, y + h - 4, COL_GOLD_FOIL);
        ctx.method_25294(x + 4, y + 4, x + 5, y + h - 4, COL_GOLD_FOIL);
        ctx.method_25294(x + w - 5, y + 4, x + w - 4, y + h - 4, COL_GOLD_FOIL);

        // 4 Metallic Brass Book Corner Protectors
        int cr = 10;
        ctx.method_25294(x, y, x + cr, y + 3, COL_BRASS);
        ctx.method_25294(x, y, x + 3, y + cr, COL_BRASS);
        ctx.method_25294(x + w - cr, y, x + w, y + 3, COL_BRASS);
        ctx.method_25294(x + w - 3, y, x + w, y + cr, COL_BRASS);
        ctx.method_25294(x, y + h - 3, x + cr, y + h, COL_BRASS);
        ctx.method_25294(x, y + h - cr, x + 3, y + h, COL_BRASS);
        ctx.method_25294(x + w - cr, y + h - 3, x + w, y + h, COL_BRASS);
        ctx.method_25294(x + w - 3, y + h - cr, x + w, y + h, COL_BRASS);

        // 3. Stepped Physical Page-Stack Edges (left & right thickness of real pages)
        int pgTop = y + 9;
        int pgH = h - 18;
        int stackL = x + 9;
        int stackR = x + w - 9;
        ctx.method_25294(stackL, pgTop + 2, stackR, pgTop + pgH - 2, COL_PAPER_EDGE_2);
        ctx.method_25294(stackL + 2, pgTop + 1, stackR - 2, pgTop + pgH - 1, COL_PAPER_EDGE_1);

        // 4. Open Archival Ivory Linen Pages (Left & Right Spread)
        int bookL = stackL + 5;
        int bookW = (stackR - 5) - bookL;
        int midX = bookL + bookW / 2;
        int pageW = bookW / 2;

        ctx.method_25294(bookL, pgTop, midX, pgTop + pgH, COL_PAPER_L);
        ctx.method_25294(midX, pgTop, bookL + bookW, pgTop + pgH, COL_PAPER_R);

        // Subtle stepped page-edge lines
        ctx.method_25294(bookL - 2, pgTop + 1, bookL - 1, pgTop + pgH - 1, 0xFFC5B8A3);
        ctx.method_25294(bookL + bookW + 1, pgTop + 1, bookL + bookW + 2, pgTop + pgH - 1, 0xFFC5B8A3);

        // 5. Realistic Curved Center Book Gutter Shadow (multi-band soft shading!)
        ctx.method_25294(midX - 16, pgTop, midX - 10, pgTop + pgH, 0x0A382818);
        ctx.method_25294(midX - 10, pgTop, midX - 5, pgTop + pgH, 0x16382818);
        ctx.method_25294(midX - 5, pgTop, midX - 2, pgTop + pgH, 0x2B382818);
        ctx.method_25294(midX - 2, pgTop, midX, pgTop + pgH, 0x48322214);
        ctx.method_25294(midX, pgTop, midX + 2, pgTop + pgH, 0x38322214);
        ctx.method_25294(midX + 2, pgTop, midX + 6, pgTop + pgH, 0x1E382818);
        ctx.method_25294(midX + 6, pgTop, midX + 12, pgTop + pgH, 0x0E382818);
        ctx.method_25294(midX + 12, pgTop, midX + 18, pgTop + pgH, 0x06382818);
        // Fine stitch seam right in the center crease
        ctx.method_25294(midX, pgTop, midX + 1, pgTop + pgH, 0x664A3525);

        // 6. Crimson Silk Bookmark Ribbon peeking neatly from the top of the spine!
        int ribX = midX - 4;
        ctx.method_25294(ribX, y - 3, ribX + 7, pgTop + 16, COL_RIBBON);
        ctx.method_25294(ribX + 5, y - 3, ribX + 7, pgTop + 16, COL_RIBBON_DARK);
        // Ribbon swallowtail notch at bottom
        ctx.method_25294(ribX, pgTop + 16, ribX + 2, pgTop + 20, COL_RIBBON);
        ctx.method_25294(ribX + 5, pgTop + 16, ribX + 7, pgTop + 20, COL_RIBBON_DARK);

        // 7. Render Left & Right Physical Album Pages
        int leftIdx = spreadIndex * 2;
        int rightIdx = leftIdx + 1;
        renderPhysicalPage(ctx, bookL + 14, pgTop + 12, pageW - 30, pgH - 24, leftIdx, true, mx, my);
        renderPhysicalPage(ctx, midX + 16, pgTop + 12, pageW - 30, pgH - 24, rightIdx, false, mx, my);

        // 8. Bottom Table Control Bar (outside the physical book)
        int by = y + h + 12;
        int maxSpread = Math.max(0, (pages.size() - 1) / 2);
        drawBookButton(ctx, x, by, 72, 20, "◀ 上一页", CamUiKit.hit(mx, my, x, by, 72, 20), false, spreadIndex <= 0);
        drawBookButton(ctx, x + 78, by, 72, 20, "下一页 ▶", CamUiKit.hit(mx, my, x + 78, by, 72, 20), false, spreadIndex >= maxSpread);

        String pgInfo = String.format(Locale.US, "第 %d / %d 页  ·  收录 %d/32 张", spreadIndex + 1, maxSpread + 1, pages.size());
        ctx.method_25303(this.field_22793, pgInfo, x + 162, by + 6, 0xFFD9CDBB);

        drawBookButton(ctx, x + w - 166, by, 108, 20, "+ 贴入背包照片", CamUiKit.hit(mx, my, x + w - 166, by, 108, 20), true, false);
        drawBookButton(ctx, x + w - 52, by, 52, 20, "合上相册", CamUiKit.hit(mx, my, x + w - 52, by, 52, 20), false, false);

        ctx.method_51448().method_22909();
    }

    private void renderPhysicalPage(class_332 ctx, int x, int y, int w, int h, int idx, boolean isLeft, int mx, int my) {
        // Subtle engraved page number at bottom-outer corner
        String pgNum = String.format(Locale.US, "— %02d —", idx + 1);
        int pgNumW = this.field_22793.method_1727(pgNum);
        int pgNumX = isLeft ? x : (x + w - pgNumW);
        ctx.method_51433(this.field_22793, pgNum, pgNumX, y + h - 9, 0xFFA39686, false);

        if (idx >= pages.size()) {
            // Subtle dashed archival guide frame on empty album page
            int gx = x + 10, gy = y + 18, gw = w - 20, gh = h - 56;
            ctx.method_25294(gx, gy, gx + gw, gy + 1, 0xFFDCD3C4);
            ctx.method_25294(gx, gy + gh - 1, gx + gw, gy + gh, 0xFFDCD3C4);
            ctx.method_25294(gx, gy, gx + 1, gy + gh, 0xFFDCD3C4);
            ctx.method_25294(gx + gw - 1, gy, gx + gw, gy + gh, 0xFFDCD3C4);
            String emp = "空白相册页";
            ctx.method_51433(this.field_22793, emp, x + (w - this.field_22793.method_1727(emp)) / 2, gy + gh / 2 - 4, 0xFFA69988, false);
            return;
        }

        PhotoMetadata m = pages.get(idx);
        int maxPhotoW = w - 8;
        int maxPhotoH = h - 54;
        PhotoStorageManager.ClientPhotoTex tex = storage.getOrRequestClientTexture(m.photoId);

        int drawW = maxPhotoW, drawH = maxPhotoH;
        float ratio = (tex != null && tex.width > 0 && tex.height > 0)
                ? (tex.width / (float) tex.height)
                : (m.aspectRatio > 0.2f ? m.aspectRatio : 1.5f);
        if (maxPhotoW / (float) Math.max(1, maxPhotoH) > ratio) {
            drawH = maxPhotoH;
            drawW = Math.max(24, Math.round(drawH * ratio));
        } else {
            drawW = maxPhotoW;
            drawH = Math.max(24, Math.round(drawW / ratio));
        }
        int px = x + (w - drawW) / 2;
        int py = y + 6 + (maxPhotoH - drawH) / 2;
        boolean photoHov = CamUiKit.hit(mx, my, px - 3, py - 3, drawW + 6, drawH + 6);

        // Soft warm contact shadow under the pasted physical photo
        ctx.method_25294(px + 2, py + 3, px + drawW + 3, py + drawH + 4, photoHov ? 0x422B2016 : 0x2A2B2016);

        if (tex != null) {
            CamUiKit.drawPhotoAspectFit(ctx, tex.id, tex.width, tex.height, px, py, drawW, drawH);
        } else {
            ctx.method_25294(px, py, px + drawW, py + drawH, 0xFFE8E0D2);
            String ld = "读取照片中...";
            ctx.method_51433(this.field_22793, ld, px + (drawW - this.field_22793.method_1727(ld)) / 2, py + drawH / 2 - 4, COL_INK_MUTED, false);
        }

        // Classic 4 photo-mounting corners holding the print onto the album page!
        drawPhotoCorners(ctx, px, py, drawW, drawH);

        // Handwritten-style ink notes neatly below the mounted photo
        int noteY = y + maxPhotoH + 14;
        String note1 = String.format(Locale.US, "%dmm · f/%s · %s", Math.round(m.focalMm), CameraSettings.formatAperture(m.aperture), m.shutter);
        String note2 = (m.dateText != null && m.dateText.length() > 10) ? m.dateText.substring(0, 10) : (m.dateText == null ? "" : m.dateText);
        ctx.method_51433(this.field_22793, note1, x + 2, noteY, COL_INK_DARK, false);
        if (!note2.isEmpty()) {
            ctx.method_51433(this.field_22793, note2, x + 2, noteY + 11, COL_INK_MUTED, false);
        }

        // Subtle paper-toned "取出" button neatly tucked opposite the page number
        int extW = 36, extH = 14;
        int extX = isLeft ? (x + w - extW) : x;
        int extY = y + h - 13;
        boolean extHov = CamUiKit.hit(mx, my, extX, extY, extW, extH);
        ctx.method_25294(extX, extY, extX + extW, extY + extH, extHov ? 0xFFE3D7C4 : 0xFFEFE8DB);
        ctx.method_25294(extX, extY, extX + extW, extY + 1, extHov ? 0xFF9C8468 : 0xFFD0C4B1);
        ctx.method_25294(extX, extY + extH - 1, extX + extW, extY + extH, extHov ? 0xFF9C8468 : 0xFFD0C4B1);
        ctx.method_25294(extX, extY, extX + 1, extY + extH, extHov ? 0xFF9C8468 : 0xFFD0C4B1);
        ctx.method_25294(extX + extW - 1, extY, extX + extW, extY + extH, extHov ? 0xFF9C8468 : 0xFFD0C4B1);
        String extLbl = "取出";
        ctx.method_51433(this.field_22793, extLbl, extX + (extW - this.field_22793.method_1727(extLbl)) / 2, extY + 3, extHov ? COL_INK_DARK : COL_INK_MUTED, false);
    }

    @Override
    public boolean method_25402(double mx, double my, int button) {
        if (button != 0) return super.method_25402(mx, my, button);
        int w = Math.min(this.field_22789 - 32, 504);
        int h = Math.min(this.field_22790 - 56, 286);
        int x = (this.field_22789 - w) / 2;
        int y = (this.field_22790 - h) / 2 - 10;
        int by = y + h + 12;
        int maxSpread = Math.max(0, (pages.size() - 1) / 2);

        if (CamUiKit.hit(mx, my, x, by, 72, 20)) {
            if (spreadIndex > 0) {
                spreadIndex--;
                CamHotEngineImpl.playNamedSound("photo_print", CamBridge.SOUND_FOCUS_BEEP, 0.45f, 0.94f, 0.45f);
            }
            return true;
        }
        if (CamUiKit.hit(mx, my, x + 78, by, 72, 20)) {
            if (spreadIndex < maxSpread) {
                spreadIndex++;
                CamHotEngineImpl.playNamedSound("photo_print", CamBridge.SOUND_FOCUS_BEEP, 0.45f, 1.04f, 0.45f);
            }
            return true;
        }
        if (CamUiKit.hit(mx, my, x + w - 166, by, 108, 20)) {
            engine.sendActionToServer("album_add", placedTargetPrefix());
            return true;
        }
        if (CamUiKit.hit(mx, my, x + w - 52, by, 52, 20)) {
            this.method_25419();
            return true;
        }

        int pgTop = y + 9, pgH = h - 18;
        int bookL = x + 14;
        int bookW = (x + w - 14) - bookL;
        int midX = bookL + bookW / 2;
        int pageW = bookW / 2;
        if (handlePageClick(mx, my, bookL + 14, pgTop + 12, pageW - 30, pgH - 24, spreadIndex * 2, true)) return true;
        if (handlePageClick(mx, my, midX + 16, pgTop + 12, pageW - 30, pgH - 24, spreadIndex * 2 + 1, false)) return true;
        return super.method_25402(mx, my, button);
    }

    private boolean handlePageClick(double mx, double my, int x, int y, int w, int h, int idx, boolean isLeft) {
        if (idx >= pages.size()) return false;
        int extW = 36, extH = 14;
        int extX = isLeft ? (x + w - extW) : x;
        int extY = y + h - 13;
        if (CamUiKit.hit(mx, my, extX, extY, extW, extH)) {
            String pref = placedTargetPrefix();
            String rmPayload = pref.isEmpty() ? pages.get(idx).photoId : (pref + "|" + pages.get(idx).photoId);
            engine.sendActionToServer("album_remove", rmPayload);
            return true;
        }
        int maxPhotoH = h - 54;
        if (CamUiKit.hit(mx, my, x, y + 4, w, maxPhotoH + 4)) {
            if (this.field_22787 != null) {
                this.field_22787.method_1507(new PhotoViewerScreen(pages.get(idx), storage));
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean method_25404(int keyCode, int scanCode, int modifiers) {
        int maxSpread = Math.max(0, (pages.size() - 1) / 2);
        if (keyCode == GLFW.GLFW_KEY_LEFT && spreadIndex > 0) {
            spreadIndex--;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT && spreadIndex < maxSpread) {
            spreadIndex++;
            return true;
        }
        return super.method_25404(keyCode, scanCode, modifiers);
    }
}
