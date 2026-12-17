package com.cncamera.hot.ui;

import com.cncamera.shell.CamBridge;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.class_1011;
import net.minecraft.class_1043;
import net.minecraft.class_2960;
import net.minecraft.class_310;
import net.minecraft.class_327;
import net.minecraft.class_332;

import java.io.File;
import java.io.FileInputStream;
import java.util.List;
import java.util.function.Consumer;

/**
 * Custom mirrorless pixel-art UI toolkit backed by ui_atlas.png (256x256).
 * Provides: cubic ease-out pop-in animation, 9-slice panels, 4-state hover/shimmer/press buttons,
 * bidirectional draggable sliders with -/+ nudge buttons, independent checkboxes, and vertical scrollbars.
 */
public final class CamUiKit {
    public static final class_2960 UI_ATLAS = new class_2960(CamBridge.MOD_ID, "textures/gui/ui_atlas.png");
    public static final class_2960 MOD_ICON = new class_2960(CamBridge.MOD_ID, "icon.png");

    // Color palette (Dark Graphite Mirrorless + Leica/Sony Orange Accent)
    public static final int COL_BG_DARK = 0xEE14171E;
    public static final int COL_BG_TRANSLUCENT = 0xCC101319;
    public static final int COL_CARD = 0xEE1E222B;
    public static final int COL_BORDER = 0xFF4C5566;
    public static final int COL_ACCENT = 0xFFEB7C2A;
    public static final int COL_ACCENT_BRIGHT = 0xFFFFAE62;
    public static final int COL_GREEN = 0xFF2FA86E;
    public static final int COL_RED = 0xFFD9444B;
    public static final int COL_TEXT = 0xFFF2F5FA;
    public static final int COL_MUTED = 0xFF9AA5B8;

    private CamUiKit() {}

    /**
     * Hot-reloads PNG textures directly from workspace disk on RenderThread (zero F3+T / restart).
     */
    public static void reloadTexturesFromDisk() {
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.method_22683() == null || mc.method_1531() == null) return;
        if (!RenderSystem.isOnRenderThread()) {
            mc.execute(CamUiKit::reloadTexturesFromDisk);
            return;
        }
        try {
            if (org.lwjgl.opengl.GL.getCapabilities() == null) return;
        } catch (Throwable ignored) {
            return;
        }
        File resBase = new File("E:\\cursorProject\\mc-cn-camera\\src\\shell\\resources\\assets\\cncamera");
        if (!resBase.isDirectory()) return;
        loadDiskPng(mc, new File(resBase, "textures/gui/ui_atlas.png"), UI_ATLAS);
        loadDiskPng(mc, new File(resBase, "icon.png"), MOD_ICON);
    }

    private static void loadDiskPng(class_310 mc, File file, class_2960 id) {
        if (!file.isFile()) return;
        try (FileInputStream fis = new FileInputStream(file)) {
            class_1011 img = class_1011.method_4309(fis);
            class_1043 tex = new class_1043(img);
            mc.method_1531().method_4616(id, tex);
        } catch (Throwable ignored) {}
    }

    public static float easeOutOpenScale(long openTimeMs) {
        float t = Math.min(1.0f, Math.max(0.0f, (System.currentTimeMillis() - openTimeMs) / 210.0f));
        float inv = 1.0f - t;
        float eased = 1.0f - inv * inv * inv;
        return 0.92f + 0.08f * eased;
    }

    public static void drawPanel(class_332 ctx, int x, int y, int w, int h, int bg, int border, boolean topAccentBar) {
        ctx.method_25294(x, y, x + w, y + h, bg);
        // Outer 1px pixel border
        ctx.method_25294(x, y, x + w, y + 1, border);
        ctx.method_25294(x, y + h - 1, x + w, y + h, border);
        ctx.method_25294(x, y, x + 1, y + h, border);
        ctx.method_25294(x + w - 1, y, x + w, y + h, border);
        if (topAccentBar) {
            ctx.method_25294(x + 1, y + 1, x + w - 1, y + 3, COL_ACCENT);
        }
    }

    public static void drawButton(class_332 ctx, class_327 font, int x, int y, int w, int h, String label,
                                  int style, boolean hovered, boolean pressed, boolean shimmer) {
        // style: 0=normal dark, 1=accent orange, 2=green, 3=red, 4=selected chip
        int py = pressed ? y + 1 : y;
        int fill, border, hi;
        switch (style) {
            case 1 -> { fill = hovered ? 0xFFEA7F2F : 0xFFD0641C; border = 0xFFFFB270; hi = 0xFFF5974E; }
            case 2 -> { fill = hovered ? 0xFF2FB474 : 0xFF238F5A; border = 0xFF7BE8B0; hi = 0xFF42C988; }
            case 3 -> { fill = hovered ? 0xFFDC4D54 : 0xFFB4333A; border = 0xFFF58E92; hi = 0xFFE5646B; }
            case 4 -> { fill = hovered ? 0xFF4A3524 : 0xFF3A291B; border = COL_ACCENT; hi = 0xFF5A402A; }
            default -> { fill = hovered ? 0xFF3A4252 : 0xFF292F3B; border = hovered ? COL_ACCENT : 0xFF566074; hi = 0xFF434C5E; }
        }
        ctx.method_25294(x, py, x + w, py + h, fill);
        ctx.method_25294(x + 1, py + 1, x + w - 1, py + 2, hi);
        ctx.method_25294(x, py, x + w, py + 1, border);
        ctx.method_25294(x, py + h - 1, x + w, py + h, border);
        ctx.method_25294(x, py, x + 1, py + h, border);
        ctx.method_25294(x + w - 1, py, x + w, py + h, border);

        if (shimmer && w > 24) {
            long ms = System.currentTimeMillis() % 2600L;
            if (ms < 750L) {
                float p = ms / 750.0f;
                int sx = x + (int) ((w + 20) * p) - 10;
                int x1 = Math.max(x + 1, sx);
                int x2 = Math.min(x + w - 1, sx + 10);
                if (x2 > x1) {
                    ctx.method_25294(x1, py + 1, x2, py + h - 1, 0x33FFFFFF);
                }
            }
        }

        int tw = font.method_1727(label);
        int tx = x + (w - tw) / 2;
        int ty = py + (h - 8) / 2;
        ctx.method_25303(font, label, tx, ty, COL_TEXT);
    }

    public static void drawCheckbox(class_332 ctx, class_327 font, int x, int y, int rowW, String label, boolean checked, boolean hovered) {
        if (hovered) {
            ctx.method_25294(x - 2, y - 2, x + rowW, y + 16, 0x22FFFFFF);
        }
        int boxBg = checked ? 0xFF238E59 : 0xFF1A1E28;
        int boxBd = hovered ? COL_ACCENT : (checked ? 0xFF7BE8B0 : 0xFF6A758A);
        ctx.method_25294(x, y, x + 14, y + 14, boxBg);
        ctx.method_25294(x, y, x + 14, y + 1, boxBd);
        ctx.method_25294(x, y + 13, x + 14, y + 14, boxBd);
        ctx.method_25294(x, y, x + 1, y + 14, boxBd);
        ctx.method_25294(x + 13, y, x + 14, y + 14, boxBd);
        if (checked) {
            ctx.method_25303(font, "✓", x + 3, y + 3, 0xFFFFFFFF);
        }
        ctx.method_25303(font, label, x + 20, y + 3, checked ? COL_TEXT : COL_MUTED);
    }

    public static void drawPhotoAspectFit(class_332 ctx, class_2960 texId, int texW, int texH,
                                          int boxX, int boxY, int boxW, int boxH) {
        float aspect = (texH > 0) ? ((float) texW / texH) : 1.5f;
        int dw = boxW;
        int dh = Math.round(dw / aspect);
        if (dh > boxH) {
            dh = boxH;
            dw = Math.round(dh * aspect);
        }
        int dx = boxX + (boxW - dw) / 2;
        int dy = boxY + (boxH - dh) / 2;
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        ctx.method_25290(texId, dx, dy, 0, 0, dw, dh, dw, dh);
    }

    // ---- Reusable Interactive Slider Model ----

    public static final class Slider {
        public final String label;
        public final float min;
        public final float max;
        public final float step;
        public float value;
        public final ValueFormatter formatter;
        public final Consumer<Float> onChange;
        public int x, y, w, h;

        @FunctionalInterface
        public interface ValueFormatter {
            String format(float v);
        }

        public Slider(String label, float min, float max, float step, float initial, ValueFormatter formatter, Consumer<Float> onChange) {
            this.label = label;
            this.min = min;
            this.max = max;
            this.step = step;
            this.value = initial;
            this.formatter = formatter;
            this.onChange = onChange;
        }

        public void setBounds(int x, int y, int w, int h) {
            this.x = x; this.y = y; this.w = w; this.h = h;
        }

        public void render(class_332 ctx, class_327 font, int mx, int my) {
            // Label top-left, formatted value top-right
            ctx.method_25303(font, label, x, y, COL_MUTED);
            String valStr = formatter.format(value);
            ctx.method_25303(font, valStr, x + w - font.method_1727(valStr), y, COL_ACCENT_BRIGHT);

            int rowY = y + 11;
            int btnW = 14;
            int trackX = x + btnW + 4;
            int trackW = Math.max(20, w - (btnW + 4) * 2);

            boolean hovMinus = mx >= x && mx < x + btnW && my >= rowY && my < rowY + 13;
            boolean hovPlus = mx >= x + w - btnW && mx < x + w && my >= rowY && my < rowY + 13;
            drawButton(ctx, font, x, rowY, btnW, 13, "-", 0, hovMinus, false, false);
            drawButton(ctx, font, x + w - btnW, rowY, btnW, 13, "+", 0, hovPlus, false, false);

            // Track
            int ty = rowY + 4;
            ctx.method_25294(trackX, ty, trackX + trackW, ty + 5, 0xFF141820);
            ctx.method_25294(trackX, ty, trackX + trackW, ty + 1, 0xFF495264);
            float ratio = (max > min) ? Math.max(0f, Math.min(1f, (value - min) / (max - min))) : 0f;
            int fillW = Math.round(trackW * ratio);
            ctx.method_25294(trackX + 1, ty + 1, trackX + Math.max(1, fillW), ty + 4, COL_ACCENT);

            // Thumb
            int thumbX = trackX + Math.round((trackW - 6) * ratio);
            boolean hovTrack = mx >= trackX - 3 && mx <= trackX + trackW + 3 && my >= rowY && my <= rowY + 13;
            ctx.method_25294(thumbX, rowY, thumbX + 6, rowY + 13, hovTrack ? COL_ACCENT_BRIGHT : COL_ACCENT);
            ctx.method_25294(thumbX + 1, rowY + 1, thumbX + 5, rowY + 12, 0xFFFCE2C2);
        }

        public boolean mouseClicked(double mx, double my) {
            int rowY = y + 11;
            int btnW = 14;
            if (my < rowY - 1 || my > rowY + 14) return false;
            if (mx >= x && mx < x + btnW) {
                setAndNotify(value - step);
                return true;
            }
            if (mx >= x + w - btnW && mx < x + w) {
                setAndNotify(value + step);
                return true;
            }
            int trackX = x + btnW + 4;
            int trackW = Math.max(20, w - (btnW + 4) * 2);
            if (mx >= trackX - 4 && mx <= trackX + trackW + 4) {
                updateFromMouseX(mx, trackX, trackW);
                return true;
            }
            return false;
        }

        public boolean mouseDragged(double mx) {
            int btnW = 14;
            int trackX = x + btnW + 4;
            int trackW = Math.max(20, w - (btnW + 4) * 2);
            updateFromMouseX(mx, trackX, trackW);
            return true;
        }

        private void updateFromMouseX(double mx, int trackX, int trackW) {
            double r = Math.max(0.0, Math.min(1.0, (mx - trackX) / Math.max(1.0, trackW)));
            float raw = (float) (min + r * (max - min));
            if (step > 0f) {
                raw = min + Math.round((raw - min) / step) * step;
            }
            setAndNotify(raw);
        }

        private void setAndNotify(float v) {
            float clamped = Math.max(min, Math.min(max, v));
            if (Math.abs(clamped - value) > 1e-5f) {
                value = clamped;
                if (onChange != null) onChange.accept(value);
            }
        }
    }

    // ---- Reusable Browser-Style Vertical Scrollbar ----

    public static final class VerticalScrollbar {
        public double scrollY = 0;
        public double targetScrollY = 0;
        public boolean dragging = false;
        private double dragOffsetY = 0;

        public void updateSmooth(int contentH, int viewH) {
            double maxScroll = Math.max(0, contentH - viewH);
            targetScrollY = Math.max(0, Math.min(maxScroll, targetScrollY));
            scrollY += (targetScrollY - scrollY) * 0.35;
            if (Math.abs(targetScrollY - scrollY) < 0.25) scrollY = targetScrollY;
        }

        public void onWheel(double verticalAmount, int contentH, int viewH) {
            double maxScroll = Math.max(0, contentH - viewH);
            targetScrollY = Math.max(0, Math.min(maxScroll, targetScrollY - verticalAmount * 28.0));
        }

        public void render(class_332 ctx, int barX, int barY, int barW, int viewH, int contentH, int mx, int my) {
            if (contentH <= viewH) return;
            ctx.method_25294(barX, barY, barX + barW, barY + viewH, 0xFF141820);
            int thumbH = Math.max(22, Math.round(viewH * ((float) viewH / contentH)));
            double maxScroll = Math.max(1, contentH - viewH);
            int thumbY = barY + (int) Math.round((viewH - thumbH) * (scrollY / maxScroll));
            boolean hov = dragging || (mx >= barX && mx <= barX + barW && my >= thumbY && my <= thumbY + thumbH);
            ctx.method_25294(barX + 1, thumbY, barX + barW - 1, thumbY + thumbH, hov ? COL_ACCENT_BRIGHT : COL_ACCENT);
        }

        public boolean mouseClicked(double mx, double my, int barX, int barY, int barW, int viewH, int contentH) {
            if (contentH <= viewH) return false;
            if (mx < barX - 2 || mx > barX + barW + 2 || my < barY || my > barY + viewH) return false;
            int thumbH = Math.max(22, Math.round(viewH * ((float) viewH / contentH)));
            double maxScroll = Math.max(1, contentH - viewH);
            int thumbY = barY + (int) Math.round((viewH - thumbH) * (scrollY / maxScroll));
            if (my >= thumbY && my <= thumbY + thumbH) {
                dragging = true;
                dragOffsetY = my - thumbY;
            } else {
                double ratio = Math.max(0, Math.min(1, (my - barY - thumbH * 0.5) / Math.max(1, viewH - thumbH)));
                targetScrollY = scrollY = ratio * maxScroll;
                dragging = true;
                dragOffsetY = thumbH * 0.5;
            }
            return true;
        }

        public boolean mouseDragged(double my, int barY, int viewH, int contentH) {
            if (!dragging || contentH <= viewH) return false;
            int thumbH = Math.max(22, Math.round(viewH * ((float) viewH / contentH)));
            double maxScroll = Math.max(1, contentH - viewH);
            double ratio = Math.max(0, Math.min(1, (my - barY - dragOffsetY) / Math.max(1, viewH - thumbH)));
            targetScrollY = scrollY = ratio * maxScroll;
            return true;
        }

        public void mouseReleased() {
            dragging = false;
        }
    }

    public static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    public static void drawWrappedHint(class_332 ctx, class_327 font, int x, int y, List<String> lines, int col) {
        int cy = y;
        for (String line : lines) {
            ctx.method_25303(font, line, x, cy, col);
            cy += 11;
        }
    }
}
