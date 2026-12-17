package com.cncamera.hot.ui;

import com.cncamera.hot.CamConfig;
import com.cncamera.hot.CameraPostProcessor;
import com.cncamera.hot.CameraSettings;
import com.cncamera.hot.IrisDepthBridge;
import com.cncamera.hot.PhotoMetadata;
import com.cncamera.hot.PhotoStorageManager;
import com.cncamera.shell.CamBridge;
import net.minecraft.class_310;
import net.minecraft.class_327;
import net.minecraft.class_332;
import net.minecraft.class_7833;

import java.util.Locale;

/**
 * Renders the professional mirrorless viewfinder HUD:
 *  - Multi-stage physical raise -> rear LCD power-on glow -> push-in full-screen EVF animation
 *  - Aspect-ratio matte letterbox bars (3:2, 16:9, 4:3, 1:1, 2.35:1)
 *  - Composition guide lines (Rule of Thirds, Diagonals, Golden Ratio)
 *  - Virtual electronic horizon level bar (Pitch & Roll)
 *  - Center AF/MF focus box with real-time distance readout
 *  - Bottom mirrorless telemetry bar + 100% dynamic keybind hints
 *  - Countdown timer, Long Exposure REC bar, shutter blink, and slide-in captured thumbnail preview!
 */
public final class ViewfinderHudRenderer {

    private static float smoothstep(float e0, float e1, float x) {
        float t = Math.max(0.0f, Math.min(1.0f, (x - e0) / Math.max(1e-5f, e1 - e0)));
        return t * t * (3.0f - 2.0f * t);
    }

    private static int withAlpha(int argb, float alphaMul) {
        int a = (argb >>> 24) & 0xFF;
        int na = Math.max(0, Math.min(255, Math.round(a * Math.max(0.0f, Math.min(1.0f, alphaMul)))));
        return (na << 24) | (argb & 0x00FFFFFF);
    }

    private float evfWakeProgress = 1.0f;

    public void setEvfWakeProgress(float p) {
        this.evfWakeProgress = p;
    }

    public void renderViewfinder(class_332 ctx, class_310 mc, CameraSettings s, CamConfig cfg,
                                 CameraPostProcessor post, PhotoStorageManager storage,
                                 float measuredFocusDist, float liveDynamicRollDeg, boolean isTripodView,
                                 int storedCount, boolean hasSdCard,
                                 long shutterFlashUntilMs, float countdownSecLeft,
                                 PhotoMetadata toastMeta, long toastUntilMs, boolean dialOpen,
                                 boolean eyeAfActive, float afDispX, float afDispY,
                                 float raiseProgress, boolean lowering, boolean leftHand,
                                 boolean shellHandActive, String swivelBanner,
                                 String modeNoticeText, long modeNoticeUntilMs) {
        int sw = ctx.method_51421();
        int sh = ctx.method_51443();
        class_327 font = mc.field_1772;
        if (sw <= 0 || sh <= 0 || font == null) return;

        // 3-Stage Seamless Mirrorless Raise & Center-Zoom Transition:
        //   0.00 .. 0.42 : Real 3D camera smoothly glides from hand into dead-center of screen (no hand swing!)
        //   0.38 .. 0.50 : Seamless cross-fade to centered rear LCD (scale 0.42) + screen powers on
        //   0.46 .. 1.00 : Camera stays dead-center and smoothly zooms up (0.42 -> 1.00) into full-screen viewfinder!
        float rp = Math.max(0.0f, Math.min(1.0f, raiseProgress));
        boolean animatingRaise = rp < 0.998f;
        float liftT = smoothstep(0.00f, 0.42f, rp);
        float powerT = smoothstep(0.40f, 0.64f, rp);
        float enterT = smoothstep(0.46f, 1.00f, rp);
        float handSign = leftHand ? -1.0f : 1.0f;

        // Let Steve's real 3D camera glide cleanly to exact dead-center (0.00..0.43), then seamlessly hand off in-place!
        if (animatingRaise && shellHandActive && rp < 0.43f) {
            renderCapturedToast(ctx, mc, cfg, storage, toastMeta, toastUntilMs);
            return;
        }
        float chassisAlpha = !animatingRaise ? 1.0f
                : (shellHandActive ? smoothstep(0.43f, 0.48f, rp) : smoothstep(0.00f, 0.14f, rp));
        float evfWake = Math.max(0.0f, Math.min(1.0f, evfWakeProgress));
        float wakeEase = 1.0f - (1.0f - evfWake) * (1.0f - evfWake) * (1.0f - evfWake);
        // Clean Viewfinder Mode ("纯净取景"): hides ALL surface HUD overlays (grids, brackets, bars, histogram, AF box)!
        float hudPowerAlpha = s.cleanViewfinder ? 0.0f
                : (!animatingRaise ? smoothstep(0.22f, 1.00f, evfWake) : smoothstep(0.20f, 0.85f, powerT));

        if (animatingRaise) {
            // Centered smooth zoom: hand (0.22) -> dead-center held camera (0.42) -> smoothly expands to full-screen EVF (1.00)!
            float scale = 0.22f + 0.20f * liftT + 0.58f * enterT;
            float shiftX = (1.0f - liftT) * (sw * 0.28f * handSign);
            float shiftY = (1.0f - liftT) * (sh * 0.30f);
            float tiltDeg = (1.0f - liftT) * (8.0f * handSign);

            ctx.method_51448().method_22903();
            ctx.method_51448().method_46416(sw * 0.5f + shiftX, sh * 0.5f + shiftY, 0.0f);
            if (Math.abs(tiltDeg) > 0.05f) {
                ctx.method_51448().method_22907(class_7833.field_40718.rotationDegrees(tiltDeg));
            }
            ctx.method_51448().method_22905(scale, scale, 1.0f);
            ctx.method_51448().method_46416(-sw * 0.5f, -sh * 0.5f, 0.0f);
        }

        // Always keep physical 3:2 camera chassis proportions when raising/lowering, framing custom aspect ratios inside the LCD!
        int[] lcd = animatingRaise ? CameraPostProcessor.computeCropRect(sw, sh, 1.5f) : null;
        int cx, cy, cw, ch;
        if (animatingRaise) {
            int[] inner = CameraPostProcessor.computeCropRect(lcd[2], lcd[3], s.getAspectRatio());
            cx = lcd[0] + inner[0];
            cy = lcd[1] + inner[1];
            cw = inner[2];
            ch = inner[3];
            drawCameraRearChassis(ctx, font, lcd[0], lcd[1], lcd[2], lcd[3], s.bodyStyle, powerT, chassisAlpha, lowering);
            // Matte black aspect-ratio letterbox bars inside the fixed 3:2 rear LCD
            int barCol = withAlpha(0xF5050608, chassisAlpha);
            if (cy > lcd[1]) {
                ctx.method_25294(lcd[0], lcd[1], lcd[0] + lcd[2], cy, barCol);
                ctx.method_25294(lcd[0], cy + ch, lcd[0] + lcd[2], lcd[1] + lcd[3], barCol);
            }
            if (cx > lcd[0]) {
                ctx.method_25294(lcd[0], cy, cx, cy + ch, barCol);
                ctx.method_25294(cx + cw, cy, lcd[0] + lcd[2], cy + ch, barCol);
            }
        } else {
            int[] crop = CameraPostProcessor.computeCropRect(sw, sh, s.getAspectRatio());
            cx = crop[0];
            cy = crop[1];
            cw = crop[2];
            ch = crop[3];
            // Always preserve active aspect-ratio letterbox bars even in Clean Viewfinder mode!
            // Plus sleek 0.26s optical EVF shutter-blade opening & blackout clear on entry!
            int extraBlade = (evfWake < 0.999f) ? Math.round((1.0f - wakeEase) * (sh * 0.20f)) : 0;
            int topBar = Math.min(sh / 2, cy + extraBlade);
            int botBar = Math.max(sh / 2, cy + ch - extraBlade);
            if (topBar > 0) {
                ctx.method_25294(0, 0, sw, topBar, 0xF5050608);
                ctx.method_25294(0, botBar, sw, sh, 0xF5050608);
            }
            if (cx > 0) {
                ctx.method_25294(0, topBar, cx, botBar, 0xF5050608);
                ctx.method_25294(cx + cw, topBar, sw, botBar, 0xF5050608);
            }
            if (evfWake < 0.999f) {
                float veilA = (1.0f - wakeEase) * (1.0f - wakeEase) * 0.78f;
                if (veilA > 0.01f) {
                    ctx.method_25294(cx, topBar, cx + cw, botBar, withAlpha(0xFF04060A, veilA));
                }
                // Crisp subtle OLED corner settle ticks during EVF wake-up
                float tickA = (1.0f - Math.abs(evfWake * 2.0f - 1.0f)) * 0.72f;
                if (tickA > 0.02f) {
                    int settle = Math.round((1.0f - wakeEase) * 14.0f);
                    drawCornerBrackets(ctx, cx + 10 + settle, cy + 10 + settle,
                            Math.max(20, cw - 20 - settle * 2), Math.max(20, ch - 20 - settle * 2),
                            10, withAlpha(0xFFFFFFFF, tickA));
                }
            }
        }

        // Only draw internal EVF overlays once the rear LCD screen has begun powering on!
        if (hudPowerAlpha > 0.02f) {
            // Only show subtle crimson REC outline during active Long Exposure (no CCTV white frame/brackets!)
            if (post.isLongExposureActive()) {
                int recBorder = withAlpha(0xBBEE3B3B, hudPowerAlpha);
                ctx.method_25294(cx, cy, cx + cw, cy + 1, recBorder);
                ctx.method_25294(cx, cy + ch - 1, cx + cw, cy + ch, recBorder);
                ctx.method_25294(cx, cy, cx + 1, cy + ch, recBorder);
                ctx.method_25294(cx + cw - 1, cy, cx + cw, cy + ch, recBorder);
            }

            // 2. Subtle Composition Guides inside crop frame
            if (hudPowerAlpha > 0.35f) {
                drawCompositionGrid(ctx, cx, cy, cw, ch, s.gridMode);
            }

            // 3. Minimalist Mirrorless AF / Eye-AF Reticle (no big floating text over subject's face!)
            int midX = cx + cw / 2;
            int midY = cy + ch / 2;
            int afX = cx + Math.round(cw * Math.max(0.06f, Math.min(0.94f, afDispX)));
            int afY = cy + Math.round(ch * Math.max(0.06f, Math.min(0.94f, afDispY)));
            if (eyeAfActive) {
                // Crisp Sony/Fuji-style minimalist green Eye-AF square directly on the eye
                int eyeCol = withAlpha(0xDD3AE58C, hudPowerAlpha);
                int es = 16;
                int ex0 = afX - es / 2, ey0 = afY - es / 2;
                ctx.method_25294(ex0, ey0, ex0 + es, ey0 + 1, eyeCol);
                ctx.method_25294(ex0, ey0 + es - 1, ex0 + es, ey0 + es, eyeCol);
                ctx.method_25294(ex0, ey0, ex0 + 1, ey0 + es, eyeCol);
                ctx.method_25294(ex0 + es - 1, ey0, ex0 + es, ey0 + es, eyeCol);
            } else {
                int afCol = withAlpha(s.autoFocus ? 0x99FFFFFF : 0xCCEB9A3E, hudPowerAlpha);
                int boxW = 22, boxH = 16;
                drawCornerBrackets(ctx, afX - boxW / 2, afY - boxH / 2, boxW, boxH, 4, afCol);
                ctx.method_25294(afX, afY, afX + 1, afY + 1, afCol);
            }

            // 4. Minimalist Electronic Horizon Level (hairline thin, subtle green when level)
            if (s.showLevel && mc.field_1724 != null && hudPowerAlpha > 0.45f) {
                float pitch = mc.field_1724.method_36455();
                float totalRoll = s.cameraRollDeg + liveDynamicRollDeg;
                boolean levelOk = Math.abs(pitch) < 2.8f && Math.abs(totalRoll) < 1.6f;
                int lvlCol = withAlpha(levelOk ? 0xCC48E58B : 0x88FFFFFF, hudPowerAlpha);
                int refCol = withAlpha(0x40FFFFFF, hudPowerAlpha);
                ctx.method_25294(midX - 46, midY, midX - 24, midY + 1, refCol);
                ctx.method_25294(midX + 24, midY, midX + 46, midY + 1, refCol);
                int pitchOff = Math.max(-20, Math.min(20, Math.round(pitch * 0.42f)));
                int rollTiltPx = Math.max(-14, Math.min(14, Math.round((float) Math.sin(Math.toRadians(totalRoll)) * 24.0f)));
                ctx.method_25294(midX - 21, midY + pitchOff - rollTiltPx, midX - 14, midY + pitchOff - rollTiltPx + 1, lvlCol);
                ctx.method_25294(midX + 15, midY + pitchOff + rollTiltPx, midX + 22, midY + pitchOff + rollTiltPx + 1, lvlCol);
                if (Math.abs(s.cameraRollDeg) > 1.0f) {
                    String degTxt = String.format(Locale.US, "%+.0f°", s.cameraRollDeg);
                    ctx.method_25303(font, degTxt, midX - font.method_1727(degTxt) / 2, midY - 18, withAlpha(0xCCFFFFFF, hudPowerAlpha));
                }
            }

            // 5. Authentic Sony α / Fuji X Borderless Top Icons + Pure-Black Bottom Telemetry Strip
            if (s.showParamBar && hudPowerAlpha > 0.45f) {
                int topY = Math.max(6, cy + 7);
                int textWhite = withAlpha(0xEEF2F5FA, hudPowerAlpha);
                int textDim = withAlpha(0xB8C8D0DC, hudPowerAlpha);
                int accentAmber = withAlpha(0xEEFFAE52, hudPowerAlpha);

                // ---- Top-Left: Mode Square [A]/[M] · AF-C/MF · Flash Bolt Icon · Timer · Film Preset ----
                int lx = cx + 10;
                boolean isManual = (s.exposureMode == 0);
                int modeBorderCol = isManual ? accentAmber : textWhite;
                // Crisp 12x11 camera mode box
                ctx.method_25294(lx, topY - 1, lx + 12, topY, modeBorderCol);
                ctx.method_25294(lx, topY + 9, lx + 12, topY + 10, modeBorderCol);
                ctx.method_25294(lx, topY - 1, lx + 1, topY + 10, modeBorderCol);
                ctx.method_25294(lx + 11, topY - 1, lx + 12, topY + 10, modeBorderCol);
                String modeChar = isManual ? "M" : "A";
                ctx.method_25303(font, modeChar, lx + 3, topY + 1, modeBorderCol);
                lx += 18;

                // Focus mode shorthand
                String afMode = s.autoFocus ? (eyeAfActive ? "AF-E" : "AF-C") : "MF";
                ctx.method_25303(font, afMode, lx, topY + 1, s.autoFocus ? textWhite : accentAmber);
                lx += font.method_1727(afMode) + 8;

                // Crisp pixel-drawn Flash Lightning Icon
                drawFlashIcon(ctx, lx, topY, s.flashMode, hudPowerAlpha);
                lx += 9;
                if (s.flashMode == 1) {
                    ctx.method_25303(font, "A", lx, topY + 1, textDim);
                    lx += 9;
                } else if (s.flashMode == 2) {
                    String fl = String.valueOf(s.flashBrightness);
                    ctx.method_25303(font, fl, lx, topY + 1, textWhite);
                    lx += font.method_1727(fl) + 6;
                } else {
                    lx += 4;
                }

                // Self-Timer shorthand (only when enabled)
                if (s.getTimerSeconds() > 0) {
                    String tm = s.getTimerSeconds() + "s";
                    ctx.method_25303(font, tm, lx, topY + 1, accentAmber);
                    lx += font.method_1727(tm) + 8;
                }

                // Subtle preset/film badge (skip in tight 9:16 portrait crops to avoid overlap)
                if (cw >= 240) {
                    String presetShort = s.getPresetName();
                    ctx.method_25303(font, presetShort, lx, topY + 1, textDim);
                    lx += font.method_1727(presetShort) + 8;
                }

                // Optional brief indicator for Selfie / Tripod / Swivel (plain crisp text, no chunky pill)
                if (swivelBanner != null) {
                    ctx.method_25303(font, swivelBanner, lx, topY + 1, withAlpha(0xEE7BE3FF, hudPowerAlpha));
                } else if (isTripodView) {
                    ctx.method_25303(font, "REMOTE", lx, topY + 1, withAlpha(0xEE48E58B, hudPowerAlpha));
                } else if (s.selfieMode && !animatingRaise) {
                    ctx.method_25303(font, "SELFIE", lx, topY + 1, accentAmber);
                }

                // ---- Top-Right: Format · Aspect · Remaining Shots [N] · Battery Icon ----
                int rx = cx + cw - 10;
                // Crisp Mirrorless Battery Icon (16x8)
                drawBatteryIcon(ctx, rx - 16, topY + 1, hudPowerAlpha);
                rx -= 22;

                int remaining = Math.max(0, cfg.sdCardCapacity - storedCount);
                String remStr = "[" + remaining + "]";
                int remW = font.method_1727(remStr);
                ctx.method_25303(font, remStr, rx - remW, topY + 1, remaining <= 10 ? withAlpha(0xEEFF5E4D, hudPowerAlpha) : textWhite);
                rx -= remW + 8;

                String aspectStr = s.getAspectLabel();
                int aspW = font.method_1727(aspectStr);
                ctx.method_25303(font, aspectStr, rx - aspW, topY + 1, textDim);
                rx -= aspW + 8;

                if (cw >= 210) {
                    String fmtTag = (s.saveRawDng ? "RAW+" : "") + (cfg.saveLocalHdPng ? "PNG" : "JPG")
                            + (s.captureScaleIndex > 0 ? (" " + s.getCaptureScaleLabel()) : "");
                    int fmtW = font.method_1727(fmtTag);
                    ctx.method_25303(font, fmtTag, rx - fmtW, topY + 1, textDim);
                }

                // ---- Bottom Authentic Pure-Black Mirrorless Telemetry Strip (Monochrome White, Zero Keybind Clutter!) ----
                int barH = 18;
                int barY = Math.min(sh - barH, cy + ch - barH);
                ctx.method_25294(cx, barY, cx + cw, barY + barH, withAlpha(0xC8050608, hudPowerAlpha));

                int ty = barY + 5;
                int gap = (cw < 240) ? 6 : 14;
                int bx = cx + (cw < 240 ? 6 : 12);
                // Shutter Speed
                String shStr = s.getShutterLabel();
                ctx.method_25303(font, shStr, bx, ty, textWhite);
                bx += font.method_1727(shStr) + gap;

                // Aperture
                String apStr = "F" + CameraSettings.formatAperture(s.apertureFStop);
                ctx.method_25303(font, apStr, bx, ty, textWhite);
                bx += font.method_1727(apStr) + gap;

                // Exposure Compensation
                String evStr = (Math.abs(s.exposureEv) < 0.05f) ? "±0.0" : String.format(Locale.US, "%+.1f", s.exposureEv);
                ctx.method_25303(font, evStr, bx, ty, Math.abs(s.exposureEv) >= 0.05f ? accentAmber : textDim);
                bx += font.method_1727(evStr) + gap;

                // ISO
                String isoStr = (cw < 240 ? "I" : "ISO ") + s.getIsoValue();
                ctx.method_25303(font, isoStr, bx, ty, textWhite);
                bx += font.method_1727(isoStr) + gap;

                // Focal Length
                String flStr = Math.round(s.focalLengthMm) + "mm";
                if (bx + font.method_1727(flStr) < cx + cw - 8) {
                    ctx.method_25303(font, flStr, bx, ty, textDim);
                    bx += font.method_1727(flStr) + Math.max(6, gap - 2);
                }

                // Focus Distance (quietly tucked in telemetry bar instead of floating over subject's face!)
                float dispFocus = s.autoFocus ? measuredFocusDist : s.manualFocusDist;
                String distText = dispFocus >= 320.0f ? "∞" : String.format(Locale.US, "%.1fm", dispFocus);
                if (bx + font.method_1727(distText) < cx + cw - (cw >= 280 ? 92 : 8)) {
                    ctx.method_25303(font, distText, bx, ty, textDim);
                }

                // Right: Classic Monochrome Mirrorless Exposure Meter (-2 .. 0 .. +2)
                if (cw >= 280) {
                    drawExposureMeter(ctx, font, post.getLiveMeterEv(), cx + cw - 82, barY + 5, 70);
                }

                if (s.showHistogram && !dialOpen && !animatingRaise) {
                    drawLiveHistogram(ctx, font, post, cx + cw - 76, barY - 34, 66, 28);
                }
            }
        }

        // 5C. Rear LCD Power-On / Power-Off Glass & Backlight Illumination Effect!
        if (animatingRaise && powerT < 0.995f) {
            drawLcdPowerTransition(ctx, font, lcd[0], lcd[1], lcd[2], lcd[3], powerT, chassisAlpha, lowering);
        }

        // 6. Multi-Frame Shader Denoise OR Live Composite Long Exposure Progress Banner
        int midX = cx + cw / 2;
        int midY = cy + ch / 2;
        if (!animatingRaise && post.isDenoiseActive()) {
            int pw = 216, ph = 28;
            int px = midX - pw / 2;
            int py = cy + 28;
            ctx.method_25294(px, py, px + pw, py + ph, 0xDD0B161E);
            ctx.method_25294(px, py, px + pw, py + 1, 0xFF42C9E8);
            ctx.method_25294(px, py + ph - 1, px + pw, py + ph, 0xFF42C9E8);
            int curF = post.getDenoiseCurrentFrames();
            int tgtF = Math.max(1, post.getDenoiseTargetFrames());
            String rec = String.format(Locale.US, "● 光影静帧降噪中  %d / %d 帧", curF, tgtF);
            ctx.method_25303(font, rec, px + 8, py + 5, 0xFF7BE3FF);
            int barW = pw - 16;
            ctx.method_25294(px + 8, py + 18, px + 8 + barW, py + 23, 0xFF152936);
            ctx.method_25294(px + 8, py + 18, px + 8 + Math.round(barW * (curF / (float) tgtF)), py + 23, 0xFF42C9E8);
        } else if (post.isLongExposureActive()) {
            int pw = 248, ph = 28;
            int px = midX - pw / 2;
            int py = cy + 28;
            ctx.method_25294(px, py, px + pw, py + ph, 0xDD180B0D);
            ctx.method_25294(px, py, px + pw, py + 1, 0xFFEE3B3B);
            ctx.method_25294(px, py + ph - 1, px + pw, py + ph, 0xFFEE3B3B);
            String rec = String.format(Locale.US, "● 实时合成 %.1fs/%.1fs [左键提前收片]",
                    post.getLongExposureElapsedSec(), post.getLongExposureTargetSec());
            ctx.method_25303(font, rec, px + 8, py + 5, 0xFFFF7878);
            int barW = pw - 16;
            ctx.method_25294(px + 8, py + 18, px + 8 + barW, py + 23, 0xFF33181C);
            ctx.method_25294(px + 8, py + 18, px + 8 + Math.round(barW * post.getLongExposureProgress()), py + 23, 0xFFEE3B3B);
        }

        // 7. Self-Timer Countdown Overlay
        if (countdownSecLeft > 0.01f) {
            String cd = String.format(Locale.US, "定时倒计时  %.1f 秒", countdownSecLeft);
            int w = font.method_1727(cd) + 24;
            ctx.method_25294(midX - w / 2, midY - 46, midX + w / 2, midY - 26, 0xCC12161E);
            ctx.method_25303(font, cd, midX - font.method_1727(cd) / 2, midY - 40, 0xFFFFC15E);
        }

        // 8. Mechanical Shutter Curtain Blink
        long now = System.currentTimeMillis();
        if (now < shutterFlashUntilMs) {
            float alpha = (shutterFlashUntilMs - now) / 140.0f;
            int a = Math.max(0, Math.min(200, Math.round(alpha * 200)));
            int sx0 = s.cleanViewfinder ? 0 : cx;
            int sy0 = s.cleanViewfinder ? 0 : cy;
            int sx1 = s.cleanViewfinder ? sw : (cx + cw);
            int sy1 = s.cleanViewfinder ? sh : (cy + ch);
            ctx.method_25294(sx0, sy0, sx1, sy1, (a << 24) | 0x00FFFFFF);
        }

        // 9. Captured Thumbnail Slide-In Toast (pop raise animation matrix cleanly before toast!)
        if (animatingRaise) {
            ctx.method_51448().method_22909();
        }

        // Brief unobtrusive fade-out pill when toggling Clean Viewfinder Mode (vanishes completely after 2s!)
        if (modeNoticeText != null && now < modeNoticeUntilMs) {
            long rem = modeNoticeUntilMs - now;
            float fade = rem < 450L ? (rem / 450.0f) : 1.0f;
            int nw = font.method_1727(modeNoticeText) + 18;
            int nx = (sw - nw) / 2;
            int ny = sh - 34;
            ctx.method_25294(nx, ny, nx + nw, ny + 16, withAlpha(0xB80E1218, fade));
            ctx.method_25294(nx, ny, nx + nw, ny + 1, withAlpha(0xAA4CE88E, fade));
            ctx.method_25303(font, modeNoticeText, nx + 9, ny + 4, withAlpha(0xFFEAF2FA, fade));
        }

        if (!s.cleanViewfinder) {
            renderCapturedToast(ctx, mc, cfg, storage, toastMeta, toastUntilMs);
        }
    }

    public void renderCapturedToast(class_332 ctx, class_310 mc, CamConfig cfg,
                                    PhotoStorageManager storage, PhotoMetadata meta, long toastUntilMs) {
        if (!cfg.showShutterPreviewToast || meta == null) return;
        long remain = toastUntilMs - System.currentTimeMillis();
        if (remain <= 0) return;
        int sw = ctx.method_51421();
        int sh = ctx.method_51443();

        // Minimalist real-camera instant review thumbnail (clean 1px white hairline border, zero game-notification text!)
        int boxW = 92, boxH = 62;
        float fade = remain < 320 ? (remain / 320.0f) : 1.0f;
        int x = sw - boxW - 14;
        int y = sh - boxH - 26;
        int bgCol = withAlpha(0xD0080A0E, fade);
        int borderCol = withAlpha(0xCCFFFFFF, fade);
        ctx.method_25294(x, y, x + boxW, y + boxH, bgCol);
        ctx.method_25294(x, y, x + boxW, y + 1, borderCol);
        ctx.method_25294(x, y + boxH - 1, x + boxW, y + boxH, borderCol);
        ctx.method_25294(x, y, x + 1, y + boxH, borderCol);
        ctx.method_25294(x + boxW - 1, y, x + boxW, y + boxH, borderCol);

        PhotoStorageManager.ClientPhotoTex tex = storage.getOrRequestClientTexture(meta.photoId);
        if (tex != null) {
            CamUiKit.drawPhotoAspectFit(ctx, tex.id, tex.width, tex.height, x + 2, y + 2, boxW - 4, boxH - 4);
        }
    }

    private void drawFlashIcon(class_332 ctx, int x, int y, int flashMode, float alpha) {
        int col = withAlpha(flashMode == 0 ? 0x889BA5B4 : (flashMode == 2 ? 0xFFFFD875 : 0xEEF2F5FA), alpha);
        // Crisp 7x9 pixel lightning bolt
        ctx.method_25294(x + 3, y, x + 6, y + 1, col);
        ctx.method_25294(x + 2, y + 1, x + 5, y + 2, col);
        ctx.method_25294(x + 1, y + 2, x + 4, y + 3, col);
        ctx.method_25294(x + 1, y + 3, x + 6, y + 4, col);
        ctx.method_25294(x + 3, y + 4, x + 6, y + 5, col);
        ctx.method_25294(x + 2, y + 5, x + 5, y + 6, col);
        ctx.method_25294(x + 1, y + 6, x + 4, y + 7, col);
        ctx.method_25294(x + 1, y + 7, x + 3, y + 8, col);
        if (flashMode == 0) {
            // Subtle diagonal slash for Flash Off
            int slash = withAlpha(0xDDE05A5A, alpha);
            for (int i = 0; i < 8; i++) {
                ctx.method_25294(x + i, y + i, x + i + 1, y + i + 1, slash);
            }
        }
    }

    private void drawBatteryIcon(class_332 ctx, int x, int y, float alpha) {
        int frame = withAlpha(0xD8E8EEF6, alpha);
        int bar = withAlpha(0xD8DCE4F0, alpha);
        // 14x8 body + 2x4 positive terminal nub
        ctx.method_25294(x, y, x + 14, y + 1, frame);
        ctx.method_25294(x, y + 7, x + 14, y + 8, frame);
        ctx.method_25294(x, y, x + 1, y + 8, frame);
        ctx.method_25294(x + 13, y, x + 14, y + 8, frame);
        ctx.method_25294(x + 14, y + 2, x + 16, y + 6, frame);
        // 4 crisp charge bars inside
        for (int i = 0; i < 4; i++) {
            int bx = x + 2 + i * 3;
            ctx.method_25294(bx, y + 2, bx + 2, y + 6, bar);
        }
    }

    private void drawExposureMeter(class_332 ctx, class_327 font, float meterEv, int x, int y, int w) {
        // Classic monochrome mirrorless -2 .. -1 .. 0 .. +1 .. +2 EV exposure scale
        int trackY = y + 4;
        ctx.method_25294(x, trackY, x + w, trackY + 1, 0x48FFFFFF);
        for (int i = -6; i <= 6; i++) {
            int tx = x + Math.round(((i + 6.5f) / 13.0f) * w);
            boolean major = (i % 3 == 0);
            int th = (i == 0) ? 5 : (major ? 3 : 1);
            ctx.method_25294(tx, trackY - th / 2, tx + 1, trackY + th / 2 + 1, major ? 0xCCFFFFFF : 0x55FFFFFF);
        }
        float norm = Math.max(0.0f, Math.min(1.0f, (meterEv + 2.5f) / 5.0f));
        int nx = x + Math.round(norm * (w - 2));
        int needleCol = Math.abs(meterEv) > 1.7f ? 0xFFFF5E4D : 0xFFFFFFFF;
        ctx.method_25294(nx, trackY - 3, nx + 2, trackY + 4, needleCol);
    }

    private void drawLiveHistogram(class_332 ctx, class_327 font, CameraPostProcessor post, int x, int y, int w, int h) {
        ctx.method_25294(x, y, x + w, y + h, 0x7806080C);
        ctx.method_25294(x, y, x + w, y + 1, 0x38FFFFFF);
        ctx.method_25294(x, y + h - 1, x + w, y + h, 0x38FFFFFF);
        ctx.method_25294(x, y, x + 1, y + h, 0x38FFFFFF);
        ctx.method_25294(x + w - 1, y, x + w, y + h, 0x38FFFFFF);

        // Subtle exposure zone quarter ticks (25%, 50%, 75%)
        int innerW = w - 6;
        int innerH = h - 6;
        int ix = x + 3;
        int ib = y + h - 3;
        for (int q = 1; q <= 3; q++) {
            int qx = ix + (innerW * q) / 4;
            ctx.method_25294(qx, y + 3, qx + 1, ib, 0x26FFFFFF);
        }

        float[] bins = post.getHistogramBins();
        boolean clipWarn = post.getHistogramClipPct() > 0.045f;
        for (int i = 0; i < 32; i++) {
            int bx0 = ix + (i * innerW) / 32;
            int bx1 = Math.max(bx0 + 1, ix + ((i + 1) * innerW) / 32);
            int bh = Math.max(1, Math.round(bins[i] * innerH));
            int col = (i >= 30 && clipWarn) ? 0xDDFF5A4E : (i < 4 ? 0xBB8FA4C4 : 0xCCDEE8F6);
            ctx.method_25294(bx0, ib - bh, bx1, ib, col);
        }
        if (clipWarn) {
            ctx.method_25294(x + w - 5, y + 2, x + w - 2, y + 5, 0xFFFF4E42); // Highlight clip LED
        }
    }

    private void drawCornerBrackets(class_332 ctx, int x, int y, int w, int h, int len, int col) {
        // Top-left
        ctx.method_25294(x, y, x + len, y + 1, col);
        ctx.method_25294(x, y, x + 1, y + len, col);
        // Top-right
        ctx.method_25294(x + w - len, y, x + w, y + 1, col);
        ctx.method_25294(x + w - 1, y, x + w, y + len, col);
        // Bottom-left
        ctx.method_25294(x, y + h - 1, x + len, y + h, col);
        ctx.method_25294(x, y + h - len, x + 1, y + h, col);
        // Bottom-right
        ctx.method_25294(x + w - len, y + h - 1, x + w, y + h, col);
        ctx.method_25294(x + w - 1, y + h - len, x + w, y + h, col);
    }

    private void drawCompositionGrid(class_332 ctx, int cx, int cy, int cw, int ch, int mode) {
        if (mode <= 0) return;
        int col = 0x44FFFFFF;
        if (mode == 1) {
            // Rule of Thirds
            ctx.method_25294(cx + cw / 3, cy, cx + cw / 3 + 1, cy + ch, col);
            ctx.method_25294(cx + (cw * 2) / 3, cy, cx + (cw * 2) / 3 + 1, cy + ch, col);
            ctx.method_25294(cx, cy + ch / 3, cx + cw, cy + ch / 3 + 1, col);
            ctx.method_25294(cx, cy + (ch * 2) / 3, cx + cw, cy + (ch * 2) / 3 + 1, col);
        } else if (mode == 2) {
            // Diagonals (stepped crisp pixel dots)
            int steps = Math.max(cw, ch) / 3;
            for (int i = 0; i <= steps; i++) {
                float t = i / (float) Math.max(1, steps);
                int px1 = cx + Math.round(cw * t);
                int py1 = cy + Math.round(ch * t);
                int px2 = cx + cw - Math.round(cw * t);
                ctx.method_25294(px1, py1, px1 + 1, py1 + 1, col);
                ctx.method_25294(px2, py1, px2 + 1, py1 + 1, col);
            }
        } else if (mode == 3) {
            // Golden Ratio (0.382 / 0.618)
            int x1 = cx + Math.round(cw * 0.382f);
            int x2 = cx + Math.round(cw * 0.618f);
            int y1 = cy + Math.round(ch * 0.382f);
            int y2 = cy + Math.round(ch * 0.618f);
            ctx.method_25294(x1, cy, x1 + 1, cy + ch, col);
            ctx.method_25294(x2, cy, x2 + 1, cy + ch, col);
            ctx.method_25294(cx, y1, cx + cw, y1 + 1, col);
            ctx.method_25294(cx, y2, cx + cw, y2 + 1, col);
        }
    }

    /**
     * Draws a rich flagship mirrorless camera rear chassis around the live LCD window (cx, cy, cw, ch)
     * during the physical raise-to-eye and lower-to-hand animations.
     */
    private void drawCameraRearChassis(class_332 ctx, class_327 font, int cx, int cy, int cw, int ch,
                                       int bodyStyle, float powerT, float alpha, boolean lowering) {
        if (alpha <= 0.01f) return;
        int topPlateCol = (bodyStyle == 1) ? 0xF4BFC7D2 : (bodyStyle == 2 ? 0xF4DCE2EC : 0xF4262C36);
        int topEdgeCol  = (bodyStyle == 1) ? 0xF8E2E8F0 : (bodyStyle == 2 ? 0xF8F3F6FA : 0xF8475162);
        int bodyDarkCol = (bodyStyle == 2) ? 0xF42B303A : 0xF613171F;
        int leatherCol  = (bodyStyle == 2) ? 0xF4383F4B : 0xF61B2029;
        int bezelCol    = 0xF80B0E14;

        int padL = 24;
        int padR = 46; // Wider ergonomic right thumb grip + rear buttons
        int padT = 30;
        int padB = 18;
        int bx0 = cx - padL;
        int bx1 = cx + cw + padR;
        int by0 = cy - padT;
        int by1 = cy + ch + padB;
        int midX = cx + cw / 2;

        // 4 outer chassis walls (leaving inner LCD window cx..cx+cw, cy..cy+ch 100% open to live world!)
        ctx.method_25294(bx0, by0, bx1, cy, withAlpha(topPlateCol, alpha));             // Top magnesium deck
        ctx.method_25294(bx0, cy + ch, bx1, by1, withAlpha(bodyDarkCol, alpha));        // Bottom baseplate
        ctx.method_25294(bx0, cy, cx, cy + ch, withAlpha(leatherCol, alpha));           // Left grip bezel
        ctx.method_25294(cx + cw, cy, bx1, cy + ch, withAlpha(leatherCol, alpha));      // Right thumb grip bezel

        // Subtle metallic top chamfer & orange flagship accent stripe
        ctx.method_25294(bx0, by0, bx1, by0 + 2, withAlpha(topEdgeCol, alpha));
        ctx.method_25294(bx0, cy - 3, bx1, cy - 1, withAlpha(0xDD101319, alpha));
        ctx.method_25294(bx0 + 4, by1 - 2, bx1 - 4, by1, withAlpha(0xFF3E4654, alpha));

        // Recessed glossy black LCD screen bezel ring
        int b = 4;
        ctx.method_25294(cx - b, cy - b, cx + cw + b, cy, withAlpha(bezelCol, alpha));
        ctx.method_25294(cx - b, cy + ch, cx + cw + b, cy + ch + b, withAlpha(bezelCol, alpha));
        ctx.method_25294(cx - b, cy, cx, cy + ch, withAlpha(bezelCol, alpha));
        ctx.method_25294(cx + cw, cy, cx + cw + b, cy + ch, withAlpha(bezelCol, alpha));

        // Central EVF viewfinder prism hump + rubber eyecup + brushed metallic hot shoe!
        int evfW = Math.min(92, Math.max(58, cw / 4));
        ctx.method_25294(midX - evfW / 2, by0 - 18, midX + evfW / 2, by0 + 2, withAlpha(topPlateCol, alpha));
        ctx.method_25294(midX - evfW / 2 + 4, by0 - 22, midX + evfW / 2 - 4, by0 - 18, withAlpha(topEdgeCol, alpha));
        // Hot shoe rails
        ctx.method_25294(midX - 14, by0 - 25, midX + 14, by0 - 22, withAlpha(0xF0CBD4E0, alpha));
        // Rubber EVF eyecup + dark glass eyepiece
        ctx.method_25294(midX - 18, by0 - 13, midX + 18, by0 - 2, withAlpha(0xF8090B10, alpha));
        ctx.method_25294(midX - 12, by0 - 10, midX + 12, by0 - 4, withAlpha(0xE81C2E48, alpha));

        // Top-right knurled Mode Dial, EV Dial & orange-ringed Shutter Button
        int dial1X = cx + cw - 36;
        ctx.method_25294(dial1X, by0 - 9, dial1X + 24, by0, withAlpha(0xF41E232B, alpha));
        ctx.method_25294(dial1X + 2, by0 - 10, dial1X + 22, by0 - 8, withAlpha(0xF08B95A6, alpha));
        int dial2X = cx + cw + 4;
        ctx.method_25294(dial2X, by0 - 7, dial2X + 20, by0, withAlpha(0xF4252B36, alpha));
        ctx.method_25294(dial2X + 2, by0 - 8, dial2X + 18, by0 - 6, withAlpha(0xF4EB8C34, alpha));

        // Right-hand thumb grip controls: Power LED (lights bright green when LCD powers on!), AF-ON, D-pad dial
        int gx = cx + cw + 12;
        int gy = cy + 14;
        int ledCol = (powerT > 0.08f) ? 0xFF3DFF92 : 0xFF28342E;
        ctx.method_25294(gx, gy, gx + 5, gy + 5, withAlpha(ledCol, alpha));
        if (powerT > 0.12f) {
            // Soft green halo around active power LED
            ctx.method_25294(gx - 2, gy - 2, gx + 7, gy + 7, withAlpha(0x553DFF92, alpha * powerT));
        }
        // AF-ON / MENU buttons
        ctx.method_25294(gx + 10, gy - 2, gx + 24, gy + 8, withAlpha(0xEE2B323E, alpha));
        ctx.method_25294(gx + 10, gy + 16, gx + 24, gy + 24, withAlpha(0xEE2B323E, alpha));
        // Rear Control Wheel
        int wx = cx + cw + 22;
        int wy = cy + ch / 2 + 12;
        ctx.method_25294(wx - 11, wy - 11, wx + 11, wy + 11, withAlpha(0xF2252C38, alpha));
        ctx.method_25294(wx - 5, wy - 5, wx + 5, wy + 5, withAlpha(0xF612161E, alpha));

        // Bottom brand plate & orange G-accent
        ctx.method_25294(cx + 6, cy + ch + 7, cx + 22, cy + ch + 9, withAlpha(0xFFEB8C34, alpha));
        String brand = lowering ? "CIEN R1  STANDBY" : "CIEN R1  FULL FRAME";
        ctx.method_25303(font, brand, midX - font.method_1727(brand) / 2, cy + ch + 6, withAlpha(0xCC9AA6BA, alpha));
    }

    /**
     * Renders the physical OLED/EVF screen lighting up (from dark off-screen reflective glass ->
     * backlit wake-up shimmer -> clear live viewfinder feed) or smoothly powering off when lowering.
     */
    private void drawLcdPowerTransition(class_332 ctx, class_327 font, int cx, int cy, int cw, int ch,
                                        float powerT, float chassisAlpha, boolean lowering) {
        if (chassisAlpha <= 0.01f) return;

        // 1. Dark reflective off-screen glass cover that opens from center slit as the LCD powers on!
        float darkAmt = (1.0f - powerT) * chassisAlpha;
        if (darkAmt > 0.01f) {
            // Subtle vertical OLED wake slit opening from center
            int openHalfH = Math.round((ch * 0.5f) * smoothstep(0.08f, 0.72f, powerT));
            int midY = cy + ch / 2;
            int slitTop = Math.max(cy, midY - openHalfH);
            int slitBot = Math.min(cy + ch, midY + openHalfH);

            int offGlassCol = withAlpha(0xF2080B10, darkAmt);
            if (slitTop > cy) {
                ctx.method_25294(cx, cy, cx + cw, slitTop, offGlassCol);
            }
            if (slitBot < cy + ch) {
                ctx.method_25294(cx, slitBot, cx + cw, cy + ch, offGlassCol);
            }
            // Inner slit semi-dark veil fading cleanly to 0 as LCD reaches full brightness
            float veilAmt = (1.0f - smoothstep(0.05f, 0.85f, powerT)) * chassisAlpha;
            if (veilAmt > 0.01f && slitBot > slitTop) {
                ctx.method_25294(cx, slitTop, cx + cw, slitBot, withAlpha(0xCC0A0F16, veilAmt));
            }
            // Diagonal anti-glare glass reflection streak while screen is powered off
            float sheenAmt = (1.0f - smoothstep(0.0f, 0.45f, powerT)) * chassisAlpha;
            if (sheenAmt > 0.02f) {
                int sx = cx + Math.round(cw * 0.16f);
                ctx.method_25294(sx, cy + 4, sx + Math.max(8, cw / 9), cy + ch - 4, withAlpha(0x18D8E8FF, sheenAmt));
                ctx.method_25294(sx + Math.max(14, cw / 7), cy + 4, sx + Math.max(18, cw / 7 + 4), cy + ch - 4, withAlpha(0x10FFFFFF, sheenAmt));
            }
        }

        // 2. Crisp electronic OLED backlight illumination pulse right as screen wakes up!
        float glowPulse = (float) Math.sin(Math.PI * powerT) * chassisAlpha;
        if (glowPulse > 0.02f) {
            int flashCol = withAlpha(lowering ? 0x2688A8CC : 0x38D8F2FF, glowPulse);
            ctx.method_25294(cx, cy, cx + cw, cy + ch, flashCol);
            // Glowing inner backlight border
            int rimCol = withAlpha(lowering ? 0x6688A8CC : 0xAA7BE3FF, glowPulse);
            ctx.method_25294(cx, cy, cx + cw, cy + 2, rimCol);
            ctx.method_25294(cx, cy + ch - 2, cx + cw, cy + ch, rimCol);
            ctx.method_25294(cx, cy, cx + 2, cy + ch, rimCol);
            ctx.method_25294(cx + cw - 2, cy, cx + cw, cy + ch, rimCol);

            // Subtle boot / power-off indicator inside LCD
            String msg = lowering ? "EVF  休眠" : "● EVF  已点亮";
            int tw = font.method_1727(msg);
            int mx = cx + (cw - tw) / 2;
            int my = cy + ch / 2 - 4;
            ctx.method_25294(mx - 8, my - 3, mx + tw + 8, my + 11, withAlpha(0xAA0C1118, glowPulse));
            ctx.method_25303(font, msg, mx, my, withAlpha(lowering ? 0xFF9FB2C8 : 0xFF7BE3FF, glowPulse));
        }
    }
}
