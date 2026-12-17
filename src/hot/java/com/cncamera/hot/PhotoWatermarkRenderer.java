package com.cncamera.hot;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.font.TextAttribute;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Clean Left-Right Pure White Gallery EXIF Watermark Renderer for CIEN R1.
 *  - Pure archival white border (#FFFFFF) with refined hairline photo edge
 *  - Left:  CIEN R1 ● FULL FRAME  /  SHOT BY <PLAYER> · <DATE>
 *  - Right: 35mm  f/2.0  1/250s   /  3:2 · <PRESET> · <SHADER>
 *  - Wide-tracked German optical typography (Bahnschrift SemiBold + Light), zero logo clutter.
 */
public final class PhotoWatermarkRenderer {
    private static final Color LIGHT_BG = new Color(0xFF, 0xFF, 0xFF);
    private static final Color LIGHT_INK_1 = new Color(0x14, 0x15, 0x18);
    private static final Color LIGHT_INK_2 = new Color(0x78, 0x7C, 0x85);
    private static final Color LIGHT_INK_3 = new Color(0x9A, 0x9E, 0xA8);
    private static final Color LIGHT_EDGE = new Color(0x00, 0x00, 0x00, 22);
    private static final Color ACCENT_CRIMSON = new Color(0xD4, 0x35, 0x2B);

    private static volatile Set<String> installedFonts = null;

    private PhotoWatermarkRenderer() {}

    private static Set<String> getInstalledFonts() {
        if (installedFonts != null) return installedFonts;
        Set<String> set = new HashSet<>();
        try {
            String[] avail = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
            set.addAll(Arrays.asList(avail));
        } catch (Throwable ignored) {}
        installedFonts = set;
        return set;
    }

    private static String pickFont(String... candidates) {
        Set<String> set = getInstalledFonts();
        for (String c : candidates) {
            if (set.contains(c)) return c;
        }
        return Font.SANS_SERIF;
    }

    private static Font trackedFont(String family, int style, float size, float tracking) {
        Map<TextAttribute, Object> attrs = new HashMap<>();
        attrs.put(TextAttribute.FAMILY, family);
        attrs.put(TextAttribute.SIZE, size);
        attrs.put(TextAttribute.WEIGHT, (style == Font.BOLD) ? TextAttribute.WEIGHT_SEMIBOLD : TextAttribute.WEIGHT_LIGHT);
        attrs.put(TextAttribute.TRACKING, tracking);
        attrs.put(TextAttribute.KERNING, TextAttribute.KERNING_ON);
        return Font.getFont(attrs);
    }

    public static BufferedImage applyExifFrame(BufferedImage src, PhotoMetadata meta) {
        return applyExifFrame(src, meta, null);
    }

    public static BufferedImage applyExifFrame(BufferedImage src, PhotoMetadata meta, CamConfig cfg) {
        if (src == null) return null;
        if (cfg != null && !cfg.exportExifWatermark) return src;

        int borderStyle = (cfg != null) ? Math.max(0, Math.min(2, cfg.watermarkBorderStyle)) : 1;
        boolean showBrand = (cfg == null) || cfg.watermarkShowBrand;
        boolean showExif = (cfg == null) || cfg.watermarkShowExif;
        boolean showAuthor = (cfg == null) || cfg.watermarkShowAuthor;

        int pw = src.getWidth();
        int ph = src.getHeight();
        int minSide = Math.min(pw, ph);

        float padRatio = (borderStyle == 0) ? 0.022f : (borderStyle == 2 ? 0.068f : 0.040f);
        float chinRatio = (borderStyle == 0) ? 0.118f : (borderStyle == 2 ? 0.175f : 0.145f);
        if (!showBrand && !showExif && !showAuthor) {
            chinRatio = padRatio; // Clean pure-white gallery border with no text
        }

        int pad = Math.max(14, Math.round(minSide * padRatio));
        int chinH = Math.max(pad, Math.round(minSide * chinRatio));

        int outW = pw + pad * 2;
        int outH = ph + pad + chinH;

        BufferedImage out = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

            g.setColor(LIGHT_BG);
            g.fillRect(0, 0, outW, outH);

            g.drawImage(src, pad, pad, pw, ph, null);
            g.setColor(LIGHT_EDGE);
            g.setStroke(new BasicStroke(Math.max(1.0f, minSide / 1200.0f)));
            g.drawRect(pad, pad, pw, ph);

            if (showBrand || showExif || showAuthor) {
                int chinTop = pad + ph;
                int contentLeft = pad;
                int contentRight = outW - pad;
                int midY = chinTop + Math.round(chinH * 0.50f);

                String latinBoldFam = pickFont("Bahnschrift SemiBold", "Gill Sans MT", "Segoe UI Semibold", "Century Gothic", "SansSerif");
                String latinLightFam = pickFont("Bahnschrift Light", "Segoe UI Light", "Calibri Light", "Gill Sans MT", "SansSerif");
                String cjkLightFam = pickFont("Microsoft YaHei UI Light", "Microsoft YaHei Light", "DengXian Light", "STSong", "Microsoft YaHei UI");

                float mainSz = Math.max(19.0f, chinH * 0.255f);
                float subSz = Math.max(13.5f, chinH * 0.160f);

                Font fBrandBold = trackedFont(latinBoldFam, Font.BOLD, mainSz, 0.14f);
                Font fBrandLight = trackedFont(latinLightFam, Font.PLAIN, mainSz * 0.90f, 0.16f);
                Font fExifMain = trackedFont(latinBoldFam, Font.BOLD, mainSz * 0.96f, 0.08f);
                Font fSubLatin = trackedFont(latinLightFam, Font.PLAIN, subSz, 0.08f);
                Font fSubCjk = trackedFont(cjkLightFam, Font.PLAIN, subSz, 0.06f);

                int topY = midY - Math.round(chinH * 0.04f);
                int botY = midY + Math.round(chinH * 0.24f);
                int singleY = midY + Math.round(mainSz * 0.34f);

                // Left: Brand + Crimson Dot + FULL FRAME
                if (showBrand) {
                    int bY = showAuthor ? topY : singleY;
                    String brandModel = "CIEN R1";
                    String brandSeries = "FULL FRAME";

                    g.setFont(fBrandBold);
                    g.setColor(LIGHT_INK_1);
                    g.drawString(brandModel, contentLeft, bY);
                    int curX = contentLeft + g.getFontMetrics().stringWidth(brandModel) + Math.max(8, Math.round(mainSz * 0.55f));

                    float dotD = Math.max(3.5f, mainSz * 0.22f);
                    g.setColor(ACCENT_CRIMSON);
                    g.fill(new Ellipse2D.Float(curX, bY - mainSz * 0.38f, dotD, dotD));
                    curX += Math.round(dotD) + Math.max(8, Math.round(mainSz * 0.55f));

                    g.setFont(fBrandLight);
                    g.setColor(LIGHT_INK_2);
                    g.drawString(brandSeries, curX, bY);
                }

                if (showAuthor) {
                    int aY = showBrand ? botY : singleY;
                    String photographer = (meta != null && meta.photographer != null && !meta.photographer.isBlank())
                            ? meta.photographer.toUpperCase(Locale.ROOT) : "PHOTOGRAPHER";
                    String dateStr = (meta != null && meta.dateText != null && !meta.dateText.isBlank())
                            ? meta.dateText.replace('/', '.').replace('-', '.') : "";
                    String leftSub = dateStr.isEmpty()
                            ? ("SHOT BY " + photographer)
                            : ("SHOT BY " + photographer + "   ·   " + dateStr);
                    g.setFont(containsCjk(leftSub) ? fSubCjk : fSubLatin);
                    g.setColor(LIGHT_INK_3);
                    g.drawString(leftSub, contentLeft, aY);
                }

                // Right: Optical EXIF + Aspect/Film
                if (showExif) {
                    String focalStr = (meta != null ? Math.round(meta.focalMm) : 35) + "mm";
                    String apStr = "f/" + CameraSettings.formatAperture(meta != null ? meta.aperture : 2.0f);
                    String shutterStr = (meta != null && meta.shutter != null && !meta.shutter.isBlank()) ? meta.shutter : "1/250s";
                    if (!shutterStr.endsWith("s") && !shutterStr.endsWith("S")) shutterStr = shutterStr + "s";
                    String evStr = (meta != null && Math.abs(meta.ev) >= 0.05f)
                            ? String.format(Locale.US, "   %+.1fEV", meta.ev) : "";
                    String exifMain = focalStr + "   " + apStr + "   " + shutterStr + evStr;

                    String presetLabel = (meta != null && meta.preset != null && !meta.preset.isBlank()) ? meta.preset : "原片";
                    String aspectStr = (meta != null && meta.aspectLabel != null && !meta.aspectLabel.isBlank()) ? meta.aspectLabel : "3:2";
                    String rightSub = aspectStr + "   ·   " + presetLabel;

                    g.setFont(fExifMain);
                    FontMetrics fmExif = g.getFontMetrics();
                    int exifW = fmExif.stringWidth(exifMain);
                    g.setColor(LIGHT_INK_1);
                    g.drawString(exifMain, contentRight - exifW, topY);

                    g.setFont(containsCjk(rightSub) ? fSubCjk : fSubLatin);
                    FontMetrics fmRSub = g.getFontMetrics();
                    int rSubW = fmRSub.stringWidth(rightSub);
                    g.setColor(LIGHT_INK_3);
                    g.drawString(rightSub, contentRight - rSubW, botY);
                }
            }
        } finally {
            g.dispose();
        }
        return out;
    }

    private static boolean containsCjk(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 0x2E80) return true;
        }
        return false;
    }

    public static boolean isAlreadyWatermarked(BufferedImage img) {
        if (img == null || img.getWidth() < 64 || img.getHeight() < 64) return false;
        int w = img.getWidth();
        int h = img.getHeight();
        return matchesBorderColor(img, w, h, LIGHT_BG)
                || matchesBorderColor(img, w, h, new Color(0xFA, 0xF9, 0xF6));
    }

    private static boolean matchesBorderColor(BufferedImage img, int w, int h, Color target) {
        return nearColor(img.getRGB(2, 2), target)
                && nearColor(img.getRGB(w - 3, 2), target)
                && nearColor(img.getRGB(2, h - 3), target)
                && nearColor(img.getRGB(w - 3, h - 3), target)
                && nearColor(img.getRGB(w / 2, h - 4), target);
    }

    private static boolean nearColor(int rgb, Color c) {
        int r = (rgb >>> 16) & 0xFF;
        int g = (rgb >>> 8) & 0xFF;
        int b = rgb & 0xFF;
        return Math.abs(r - c.getRed()) <= 3
                && Math.abs(g - c.getGreen()) <= 3
                && Math.abs(b - c.getBlue()) <= 3;
    }
}
