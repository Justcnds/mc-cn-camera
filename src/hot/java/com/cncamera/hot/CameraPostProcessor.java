package com.cncamera.hot;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.class_276;
import net.minecraft.class_310;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Iterator;
import java.util.UUID;

/**
 * Production 5-Stage Cinematic Bokeh DoF Pipeline (inspired by OtisFX CinematicDOF,
 * Jorge Jimenez CoD:AW 2014, and AMD FidelityFX DoF):
 *
 *  Stage 1 (Half-Res CoC & Near/Far Split):
 *      Computes signed physical 35mm thin-lens CoC from Iris/vanilla depth, separates Far-Field
 *      (zeroing foreground so sharp subjects never bleed into background) and Near-Field in linear space.
 *  Stage 2 (Half-Res Separable Near-Field CoC Dilation - H & V):
 *      Max-dilates near-field CoC so out-of-focus foreground leaves/bushes smoothly feather over sharp background
 *      with zero cutout halo artifacts.
 *  Stage 3 (Half-Res 61-Tap Circular Aperture Gather with Dual MRT: Near Premul + Far Bokeh):
 *      4 concentric aperture rings (6+12+18+24+center) rotated by IGN at half-res (sample spacing <1.8px!),
 *      linear-space highlight energy preservation (true round glowing bokeh orbs!) + subtle optical Cat's-Eye.
 *  Stage 4 (Half-Res 3x3 Jimenez Tent Post-Filter on Near + Far MRT):
 *      Eliminates all residual sample stipple for magazine-smooth creamy bokeh.
 *  Stage 5 (Full-Res 3-Layer Premultiplied Composite + Photographic Color Grading):
 *      Full-res sharp focus layer + Far-Field blend + Premultiplied Near-Field over-composite +
 *      Filmic highlight shoulder + EV / WB / Saturation / Contrast / 8 Presets / Vignette / Film Grain.
 */
public final class CameraPostProcessor {
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private static final DateTimeFormatter HUMAN_TS = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss");

    private static final String VERT_SRC = """
            #version 150 core
            out vec2 vUv;
            void main() {
                vec2 pos = vec2((gl_VertexID == 1) ? 3.0 : -1.0, (gl_VertexID == 2) ? 3.0 : -1.0);
                vUv = pos * 0.5 + 0.5;
                gl_Position = vec4(pos, 0.0, 1.0);
            }
            """;

    // Shared GLSL physical thin-lens CoC helper snippet
    private static final String COC_MATH_GLSL = """
            float linearizeDepth(float d, float nearP, float farP) {
                float z = d * 2.0 - 1.0;
                return (2.0 * nearP * farP) / max(0.0001, (farP + nearP - z * (farP - nearP)));
            }
            vec3 srgbToLinear(vec3 c) {
                return pow(max(c, vec3(0.0)), vec3(2.2));
            }
            // Returns signed normalized CoC in [-1.0, +1.0]:
            //   negative = near-field (foreground in front of focus plane)
            //   positive = far-field  (background behind focus plane)
            float computeNormSignedCoc(float distM, float focusDist, float focalMm, float aperture, float dofMult) {
                float f = focalMm * 0.001;
                float d = max(0.25, distM);
                float df = max(0.45, focusDist);
                // Exact 35mm full-frame thin-lens equation: CoC_mm = (f^2 / (N * (df - f))) * ((d - df) / d) * 1000
                float cocMm = ((f * f) / max(0.0001, aperture * max(0.18, df - f))) * ((d - df) / d) * 1000.0;
                // Natural optical hyperfocal sharpness band right around the focal plane
                float sgn = sign(cocMm);
                float absMm = max(0.0, abs(cocMm) - 0.014);
                // Smooth asymptotic optical bokeh mapping: never hits a flat ceiling at f/4.0 on 50mm/85mm,
                // so every stop from f/16 -> f/8 -> f/4 -> f/2.8 -> f/2.0 -> f/1.4 -> f/0.95 gives clearly distinct blur!
                float rawNorm = (absMm / 0.42) * dofMult;
                float norm = rawNorm / (1.0 + rawNorm);
                return clamp(sgn * norm, -1.0, 1.0);
            }
            """;

    // STAGE 0: 1x1 5-Point Custom-Point AF Depth Sensor (works identically on Iris/Rethinking Voxels, Voxy LOD & Vanilla!)
    private static final String AF_PROBE_FRAG_SRC = "#version 150 core\n"
            + "in vec2 vUv;\n"
            + "out vec4 outDist;\n"
            + "uniform sampler2D uDepthTex;\n"
            + "uniform vec2 uAfPoint;\n"
            + "uniform float uNear, uFar;\n"
            + COC_MATH_GLSL
            + """
            float sampleDist(vec2 uv) {
                float raw = texture(uDepthTex, clamp(uv, vec2(0.005), vec2(0.995))).r;
                if (raw <= 0.00001 || raw >= 0.99998) return uFar;
                return clamp(linearizeDepth(raw, uNear, uFar), 0.45, uFar);
            }
            void main() {
                // 5-point AF zone centered at custom uAfPoint; take median to ignore 1px gaps/grass
                float d[5];
                d[0] = sampleDist(uAfPoint);
                d[1] = sampleDist(uAfPoint + vec2(-0.006, 0.0));
                d[2] = sampleDist(uAfPoint + vec2( 0.006, 0.0));
                d[3] = sampleDist(uAfPoint + vec2(0.0, -0.008));
                d[4] = sampleDist(uAfPoint + vec2(0.0,  0.008));
                for (int i = 0; i < 4; i++) {
                    for (int j = i + 1; j < 5; j++) {
                        if (d[j] < d[i]) {
                            float tmp = d[i]; d[i] = d[j]; d[j] = tmp;
                        }
                    }
                }
                outDist = vec4(d[2], 0.0, 0.0, 1.0);
            }
            """;

    // STAGE 1: Half-res Linear Downsample + Near/Far Split (MRT: out0=colorLin+signedCoc, out1=nearCoc)
    private static final String PREP_FRAG_SRC = "#version 150 core\n"
            + "in vec2 vUv;\n"
            + "out vec4 outSceneCoc;\n"
            + "out vec4 outNearCoc;\n"
            + "uniform sampler2D uColorTex;\n"
            + "uniform sampler2D uDepthTex;\n"
            + "uniform vec2 uFullTexel;\n"
            + "uniform float uNear, uFar, uFocalMm, uAperture, uFocusDist, uDofMult, uTiltShift, uTiltFocusY;\n"
            + COC_MATH_GLSL
            + """
            void main() {
                // 2x2 Karis-weighted box downsample prevents firefly shimmering on high-contrast speculars
                vec2 offs[4] = vec2[4](
                    vec2(-0.5, -0.5), vec2(0.5, -0.5),
                    vec2(-0.5,  0.5), vec2(0.5,  0.5)
                );
                vec3 colAcc = vec3(0.0);
                float wAcc = 0.0;
                float cocSum = 0.0;
                float maxNear = 0.0;
                float minCoc = 1.0;
                float maxCoc = -1.0;

                for (int i = 0; i < 4; i++) {
                    vec2 suv = clamp(vUv + offs[i] * uFullTexel, vec2(0.0005), vec2(0.9995));
                    vec3 c = srgbToLinear(texture(uColorTex, suv).rgb);
                    float raw = texture(uDepthTex, suv).r;
                    float dist = (raw >= 0.99998 || raw <= 0.00001) ? uFar : linearizeDepth(raw, uNear, uFar);
                    float coc = computeNormSignedCoc(dist, uFocusDist, uFocalMm, uAperture, uDofMult);
                    if (uTiltShift > 0.004) {
                        // Scheimpflug miniature tilt-shift focal plane around uTiltFocusY (preserves near-field sign!)
                        float band = abs(suv.y - uTiltFocusY);
                        float tsCoc = smoothstep(0.07, 0.44, band) * uTiltShift;
                        float combinedCoc = (abs(coc) >= tsCoc) ? coc : tsCoc;
                        coc = mix(coc, combinedCoc, smoothstep(0.0, 0.45, uTiltShift));
                    }

                    float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
                    float karisW = 1.0 / (1.0 + luma * 0.5);
                    colAcc += c * karisW;
                    wAcc += karisW;
                    cocSum += coc;
                    minCoc = min(minCoc, coc);
                    maxCoc = max(maxCoc, coc);
                    maxNear = max(maxNear, max(0.0, -coc));
                }

                // Preserve strongest near CoC if any texel in the 2x2 quad is foreground
                float finalCoc = (maxNear > 0.02) ? minCoc : (cocSum * 0.25);
                outSceneCoc = vec4(colAcc / max(0.0001, wAcc), finalCoc);
                outNearCoc = vec4(maxNear, 0.0, 0.0, 1.0);
            }
            """;

    // STAGE 2: Separable Max-Dilation of Near-Field CoC (eliminates hard foreground cutout halos!)
    private static final String DILATE_FRAG_SRC = """
            #version 150 core
            in vec2 vUv;
            out vec4 outDilated;
            uniform sampler2D uNearCocTex;
            uniform vec2 uDirTexel;
            uniform int uRadius;

            void main() {
                float maxC = texture(uNearCocTex, vUv).r;
                for (int i = 1; i <= 24; i++) {
                    if (i > uRadius) break;
                    vec2 off = uDirTexel * float(i);
                    float c1 = texture(uNearCocTex, clamp(vUv + off, vec2(0.001), vec2(0.999))).r;
                    float c2 = texture(uNearCocTex, clamp(vUv - off, vec2(0.001), vec2(0.999))).r;
                    // Smooth falloff check: a pixel at distance i only influences center if its CoC reaches i
                    float reach = float(i) / max(1.0, float(uRadius));
                    if (c1 >= reach * 0.85) maxC = max(maxC, c1);
                    if (c2 >= reach * 0.85) maxC = max(maxC, c2);
                }
                outDilated = vec4(maxC, 0.0, 0.0, 1.0);
            }
            """;

    // STAGE 3: Half-Res 61-Tap Concentric Circular Aperture Gather (Dual MRT: out0=FarBokeh, out1=NearPremul)
    private static final String GATHER_FRAG_SRC = """
            #version 150 core
            in vec2 vUv;
            out vec4 outFar;
            out vec4 outNear;

            uniform sampler2D uSceneCocTex;
            uniform sampler2D uDilatedNearTex;
            uniform vec2 uHalfTexel;
            uniform float uMaxRadiusHalfPx;
            uniform int uBokehShape; // 0=圆形, 1=六边形, 2=八边形, 3=漩涡散景(Helios 44-2)

            float ign(vec2 px) {
                vec3 magic = vec3(0.06711056, 0.00583715, 52.9829189);
                return fract(magic.z * fract(dot(px, magic.xy)));
            }

            vec2 shapeBokehDir(vec2 dir, float ang, vec2 cornerVec) {
                if (uBokehShape == 1) {
                    // 6-blade Hexagonal mechanical diaphragm mapping
                    float sec = mod(ang, 1.04719755) - 0.52359878;
                    return dir * (0.8660254 / max(0.50, cos(sec)));
                } else if (uBokehShape == 2) {
                    // 8-blade Octagonal mechanical diaphragm mapping
                    float sec = mod(ang, 0.78539816) - 0.39269908;
                    return dir * (0.9238795 / max(0.50, cos(sec)));
                } else if (uBokehShape == 3) {
                    // Helios 44-2 Petzval Swirly Bokeh: tangential stretch + radial compression toward corners!
                    float r2 = clamp(dot(cornerVec, cornerVec) * 0.52, 0.0, 1.0);
                    if (r2 > 0.01) {
                        vec2 radN = normalize(cornerVec + vec2(1e-4));
                        vec2 tanN = vec2(-radN.y, radN.x);
                        float dr = dot(dir, radN);
                        float dt = dot(dir, tanN);
                        return radN * (dr * (1.0 - 0.48 * r2)) + tanN * (dt * (1.0 + 1.42 * r2));
                    }
                }
                return dir;
            }

            void main() {
                vec4 center = texture(uSceneCocTex, vUv);
                float cCoc = center.a;
                float cFarCoc = max(0.0, cCoc);
                float cNearCoc = max(0.0, -cCoc);
                float dilNear = texture(uDilatedNearTex, vUv).r;

                // Subtle optical Cat's-Eye squeeze near frame corners (like real fast f/1.4 prime lenses)
                vec2 cornerVec = (vUv - 0.5) * 2.0;
                float cornerDist = clamp(length(cornerVec), 0.0, 1.4);

                float jitter = ign(gl_FragCoord.xy) * 6.2831853;
                int ringCounts[4] = int[4](6, 12, 18, 24);
                float ringRadii[4] = float[4](0.25, 0.50, 0.75, 1.00);

                // ---- A. FAR-FIELD GATHER (Strictly ignores sharp foreground!) ----
                vec3 farAcc = vec3(0.0);
                float farW = 0.0;
                if (cFarCoc > 0.01) {
                    farAcc = center.rgb * cFarCoc;
                    farW = cFarCoc;
                    float farRadPx = cFarCoc * uMaxRadiusHalfPx;
                    for (int r = 0; r < 4; r++) {
                        int cnt = ringCounts[r];
                        float rad = ringRadii[r] * farRadPx;
                        float stepA = 6.2831853 / float(cnt);
                        for (int k = 0; k < cnt; k++) {
                            float ang = jitter + float(k) * stepA + float(r) * 0.37;
                            vec2 rawDir = vec2(cos(ang), sin(ang));
                            vec2 dir = shapeBokehDir(rawDir, ang, cornerVec);
                            vec2 suv = clamp(vUv + dir * rad * uHalfTexel, vec2(0.001), vec2(0.999));
                            vec4 s = texture(uSceneCocTex, suv);
                            float sFar = max(0.0, s.a);
                            if (sFar > 0.01) {
                                // Only gather background samples whose CoC is comparable or farther (blocks sharp fg bleed!)
                                float cocMatch = clamp(sFar / max(0.02, cFarCoc), 0.0, 1.0);
                                float sRad = sFar * uMaxRadiusHalfPx;
                                float cov = smoothstep(rad - 1.0, rad + 1.0, sRad + 0.5);
                                // Specular highlight Bokeh Ball energy boost (makes lamps/sky gaps bloom into round orbs!)
                                float luma = dot(s.rgb, vec3(0.2126, 0.7152, 0.0722));
                                float orbBoost = 1.0 + 2.4 * pow(smoothstep(0.55, 1.0, luma), 2.0) * smoothstep(0.12, 0.6, sFar);
                                // Subtle Cat's-Eye optical vignette at corners
                                float catsEye = 1.0 - 0.18 * cornerDist * abs(dot(dir, normalize(cornerVec + vec2(0.0001))));
                                float w = cocMatch * cov * orbBoost * catsEye;
                                farAcc += s.rgb * w;
                                farW += w;
                            }
                        }
                    }
                }
                vec3 farRgb = (farW > 0.0001) ? (farAcc / farW) : center.rgb;
                outFar = vec4(farRgb, cFarCoc);

                // ---- B. NEAR-FIELD GATHER (Guided by Dilated CoC -> Smooth Foreground Feathering!) ----
                vec3 nearAcc = vec3(0.0);
                float nearW = 0.0;
                float nearCovAcc = 0.0;
                if (dilNear > 0.01) {
                    if (cNearCoc > 0.01) {
                        nearAcc = center.rgb;
                        nearW = 1.0;
                        nearCovAcc = 1.0;
                    }
                    float nearRadPx = dilNear * uMaxRadiusHalfPx;
                    for (int r = 0; r < 4; r++) {
                        int cnt = ringCounts[r];
                        float rad = ringRadii[r] * nearRadPx;
                        float stepA = 6.2831853 / float(cnt);
                        for (int k = 0; k < cnt; k++) {
                            float ang = jitter + float(k) * stepA + float(r) * 0.53;
                            vec2 dir = shapeBokehDir(vec2(cos(ang), sin(ang)), ang, cornerVec);
                            vec2 suv = clamp(vUv + dir * rad * uHalfTexel, vec2(0.001), vec2(0.999));
                            vec4 s = texture(uSceneCocTex, suv);
                            float sNear = max(0.0, -s.a);
                            if (sNear > 0.01) {
                                float sRad = sNear * uMaxRadiusHalfPx;
                                float reach = smoothstep(rad - 1.2, rad + 1.2, sRad + 0.6);
                                if (reach > 0.001) {
                                    float luma = dot(s.rgb, vec3(0.2126, 0.7152, 0.0722));
                                    float orbBoost = 1.0 + 1.8 * pow(smoothstep(0.55, 1.0, luma), 2.0) * smoothstep(0.12, 0.6, sNear);
                                    nearAcc += s.rgb * reach * orbBoost;
                                    nearW += reach * orbBoost;
                                    nearCovAcc += reach;
                                }
                            }
                        }
                    }
                }
                // Premultiplied alpha encoding for artifact-free compositing over sharp background!
                float nearAlpha = clamp(nearCovAcc / 26.0, 0.0, 1.0);
                if (cNearCoc > 0.05) {
                    nearAlpha = max(nearAlpha, smoothstep(0.02, 0.20, cNearCoc));
                }
                vec3 nearRgb = (nearW > 0.0001) ? (nearAcc / nearW) : vec3(0.0);
                outNear = vec4(nearRgb * nearAlpha, nearAlpha);
            }
            """;

    // STAGE 4: Jimenez 3x3 Tent Post-Filter on Half-Res Far & Near Bokeh Layers (100% Creamy Smoothness!)
    private static final String TENT_FRAG_SRC = """
            #version 150 core
            in vec2 vUv;
            out vec4 outFarSmooth;
            out vec4 outNearSmooth;

            uniform sampler2D uFarIn;
            uniform sampler2D uNearIn;
            uniform vec2 uHalfTexel;

            vec4 tent3x3(sampler2D tex, vec2 uv, vec2 t) {
                vec4 sum = texture(tex, uv) * 4.0;
                sum += texture(tex, clamp(uv + vec2(-t.x, -t.y), vec2(0.001), vec2(0.999))) * 1.0;
                sum += texture(tex, clamp(uv + vec2( 0.0, -t.y), vec2(0.001), vec2(0.999))) * 2.0;
                sum += texture(tex, clamp(uv + vec2( t.x, -t.y), vec2(0.001), vec2(0.999))) * 1.0;
                sum += texture(tex, clamp(uv + vec2(-t.x,  0.0), vec2(0.001), vec2(0.999))) * 2.0;
                sum += texture(tex, clamp(uv + vec2( t.x,  0.0), vec2(0.001), vec2(0.999))) * 2.0;
                sum += texture(tex, clamp(uv + vec2(-t.x,  t.y), vec2(0.001), vec2(0.999))) * 1.0;
                sum += texture(tex, clamp(uv + vec2( 0.0,  t.y), vec2(0.001), vec2(0.999))) * 2.0;
                sum += texture(tex, clamp(uv + vec2( t.x,  t.y), vec2(0.001), vec2(0.999))) * 1.0;
                return sum * (1.0 / 16.0);
            }

            void main() {
                outFarSmooth = tent3x3(uFarIn, vUv, uHalfTexel);
                outNearSmooth = tent3x3(uNearIn, vUv, uHalfTexel);
            }
            """;

    // STAGE 5: Full-Res 3-Layer Premultiplied Composite + Photographic Color Grading
    private static final String COMPOSITE_FRAG_SRC = "#version 150 core\n"
            + "in vec2 vUv;\n"
            + "out vec4 fragColor;\n"
            + "uniform sampler2D uColorTex;\n"
            + "uniform sampler2D uDepthTex;\n"
            + "uniform sampler2D uFarTex;\n"
            + "uniform sampler2D uNearTex;\n"
            + "uniform sampler2D uMistTex;\n"
            + "uniform sampler2D uStarTex;\n"
            + "uniform sampler2D uFlareTex;\n"
            + "uniform sampler2D uGodRayTex;\n"
            + "uniform sampler2D uRtgiTex;\n"
            + "uniform vec2 uResolution;\n"
            + "uniform float uNear, uFar, uFocalMm, uAperture, uFocusDist, uDofEnabled, uDofMult, uTiltShift, uTiltFocusY;\n"
            + "uniform float uExposureEv, uColorTemp, uSaturation, uContrast, uVignette, uGrain, uTime, uFlashBoost;\n"
            + "uniform float uChromaticAberration, uLensDistortion, uIsoGain, uIsoNoise, uShowAssists, uShowZebra;\n"
            + "uniform float uBlackMist, uHalation, uSunstar, uLensFlare, uGodRays, uLensDirt;\n"
            + "uniform float uRtEnabled, uRtGiStrength, uRtAoStrength;\n"
            + "uniform float uPreviewZoom, uPreviewRoll;\n"
            + "uniform vec2 uCropScale;\n"
            + "uniform int uPreset, uPeakingMode;\n"
            + COC_MATH_GLSL
            + """
            float hash12(vec2 p) {
                vec3 p3 = fract(vec3(p.xyx) * 0.1031);
                p3 += dot(p3, p3.yzx + 33.33);
                return fract((p3.x + p3.y) * p3.z);
            }

            // Procedural organic cinema lens micro-dust & coating bokeh specks (zero VRAM, lights up ONLY under bright backlight!)
            float lensDirtMask(vec2 uv) {
                float asp = uResolution.x / max(1.0, uResolution.y);
                vec2 p = vec2(uv.x * asp, uv.y);
                float mask = 0.0;
                // Layer 1: Fine out-of-focus micro dust circles on front lens element
                vec2 g1 = p * 9.5;
                vec2 id1 = floor(g1);
                vec2 f1 = fract(g1) - 0.5;
                float h1 = hash12(id1 * 1.37 + 7.1);
                if (h1 > 0.62) {
                    vec2 jitter = vec2(hash12(id1 + 3.1) - 0.5, hash12(id1 + 9.7) - 0.5) * 0.52;
                    float rad = mix(0.08, 0.24, fract(h1 * 13.7));
                    float d = length(f1 - jitter);
                    float ring = smoothstep(rad, rad * 0.45, d) * (0.65 + 0.35 * smoothstep(rad * 0.35, rad * 0.85, d));
                    mask += ring * 0.72;
                }
                // Layer 2: Soft medium cinema lens coating smudge blotches
                vec2 g2 = p * 4.2 + vec2(2.3, 1.7);
                vec2 id2 = floor(g2);
                vec2 f2 = fract(g2) - 0.5;
                float h2 = hash12(id2 * 2.13 + 19.4);
                if (h2 > 0.54) {
                    vec2 j2 = vec2(hash12(id2 + 5.3) - 0.5, hash12(id2 + 12.1) - 0.5) * 0.45;
                    float r2 = mix(0.16, 0.42, fract(h2 * 7.3));
                    mask += smoothstep(r2, 0.0, length(f2 - j2)) * 0.48;
                }
                return clamp(mask, 0.0, 1.35);
            }

            vec3 linearToSrgb(vec3 c) {
                // Soft photographic highlight roll-off (preserves luminous round bokeh orbs cleanly)
                c = c / (vec3(1.0) + max(vec3(0.0), c - vec3(0.90)) * 0.35);
                return pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2));
            }

            vec3 applyColorGrading(vec3 col, vec2 uv) {
                if (abs(uColorTemp) > 0.001) {
                    vec3 warm = vec3(1.0 + 0.18 * uColorTemp, 1.0 + 0.04 * uColorTemp, 1.0 - 0.18 * uColorTemp);
                    col *= max(warm, vec3(0.2));
                }

                col = (col - 0.5) * uContrast + 0.5;
                col = max(col, vec3(0.0));

                float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
                col = mix(vec3(luma), col, uSaturation);

                if (uPreset == 1) {
                    col = vec3(col.r * 0.98 + 0.01, col.g * 1.03 + 0.012, col.b * 1.04 + 0.018);
                    float l = dot(col, vec3(0.2126, 0.7152, 0.0722));
                    col = mix(vec3(l), col, 1.12);
                    col = pow(max(col, vec3(0.0)), vec3(0.96));
                } else if (uPreset == 2) {
                    col = col * 0.92 + vec3(0.045, 0.055, 0.07);
                    col.b += 0.03 * (1.0 - col.r);
                    col.r *= 1.03;
                } else if (uPreset == 3) {
                    col = vec3(col.r * 1.10 + 0.03, col.g * 1.02 + 0.015, col.b * 0.84 + 0.02);
                    col = mix(col, pow(max(col, vec3(0.0)), vec3(1.06)), 0.5);
                } else if (uPreset == 4) {
                    float bw = dot(col, vec3(0.299, 0.587, 0.114));
                    bw = clamp((bw - 0.5) * 1.38 + 0.52, 0.0, 1.0);
                    col = vec3(bw);
                } else if (uPreset == 5) {
                    vec3 shadows = vec3(0.0, 0.055, 0.075);
                    vec3 highs = vec3(0.07, 0.035, -0.02);
                    float l = clamp(dot(col, vec3(0.2126, 0.7152, 0.0722)), 0.0, 1.0);
                    col += mix(shadows, highs, smoothstep(0.15, 0.85, l));
                    col = clamp((col - 0.5) * 1.12 + 0.5, 0.0, 1.0);
                } else if (uPreset == 6) {
                    col = vec3(col.r * 0.88 + 0.02, col.g * 1.02, col.b * 1.18 + 0.04);
                    col = clamp((col - 0.5) * 1.15 + 0.5, 0.0, 1.0);
                } else if (uPreset == 7) {
                    col = col * 0.86 + vec3(0.06, 0.06, 0.075);
                    float l = dot(col, vec3(0.2126, 0.7152, 0.0722));
                    col = mix(vec3(l), col, 0.78);
                }

                if (uVignette > 0.001) {
                    vec2 d = (uv - 0.5) * vec2(uResolution.x / max(1.0, uResolution.y), 1.0);
                    float dist = length(d);
                    float vig = smoothstep(1.05, 0.25, dist * (0.62 + uVignette * 0.72));
                    col *= mix(1.0, vig, uVignette);
                }

                if (uGrain > 0.001) {
                    float g = (hash12(uv * uResolution + fract(uTime * 17.31) * 97.0) - 0.5) * 0.16 * uGrain;
                    col += vec3(g);
                }

                // Authentic high-ISO shadow-weighted CMOS chroma & luma sensor readout noise
                if (uIsoNoise > 0.001) {
                    float lumaIso = dot(col, vec3(0.2126, 0.7152, 0.0722));
                    float shadowWeight = mix(1.0, 0.25, clamp(lumaIso * 1.4, 0.0, 1.0));
                    vec2 seed = uv * uResolution + vec2(fract(uTime * 31.7) * 113.0, fract(uTime * 19.3) * 71.0);
                    float nr = hash12(seed) - 0.5;
                    float ng = hash12(seed + vec2(17.1, 31.7)) - 0.5;
                    float nb = hash12(seed + vec2(43.3, 11.9)) - 0.5;
                    float nLuma = (nr + ng + nb) * 0.333;
                    vec3 noise = mix(vec3(nLuma), vec3(nr, ng, nb), 0.55) * (uIsoNoise * 0.14 * shadowWeight);
                    col += noise;
                }

                return clamp(col, 0.0, 1.0);
            }

            void main() {
                // 0. Optional In-LCD Picture-in-Picture Optical Zoom & Roll (keeps outer player view 100% untouched!)
                vec2 baseUv = vUv;
                if (uPreviewZoom > 1.0005 || abs(uPreviewRoll) > 0.0005 || uCropScale.x < 0.999 || uCropScale.y < 0.999) {
                    float aspFull = uResolution.x / max(1.0, uResolution.y);
                    vec2 rel = (vUv - 0.5) * uCropScale;
                    if (abs(uPreviewRoll) > 0.0005) {
                        vec2 px = vec2(rel.x * aspFull, rel.y);
                        float cs = cos(-uPreviewRoll);
                        float sn = sin(-uPreviewRoll);
                        px = vec2(px.x * cs - px.y * sn, px.x * sn + px.y * cs);
                        rel = vec2(px.x / aspFull, px.y);
                    }
                    baseUv = clamp(0.5 + rel / max(1.0, uPreviewZoom), vec2(0.001), vec2(0.999));
                }

                // 1. Optional Real Lens Barrel / Pincushion Distortion (auto-scaled to prevent black edges!)
                vec2 uv = baseUv;
                if (abs(uLensDistortion) > 0.002) {
                    float asp = uResolution.x / max(1.0, uResolution.y);
                    float k = uLensDistortion * 0.42;
                    float edgeScale = (k < 0.0) ? (1.0 / max(0.55, 1.0 + k * 0.56)) : (1.0 / (1.0 + k * 0.14));
                    vec2 p = (baseUv - 0.5) * edgeScale;
                    vec2 pa = vec2(p.x * asp, p.y);
                    float r2 = dot(pa, pa);
                    uv = clamp(0.5 + p * (1.0 + k * r2), vec2(0.001), vec2(0.999));
                }

                // 2. Optional Radial Lateral Chromatic Aberration (tack-sharp center, optical RGB edge dispersion!)
                vec3 sharpSrgb;
                if (uChromaticAberration > 0.005) {
                    vec2 dir = uv - 0.5;
                    float r2 = dot(dir, dir);
                    vec2 caShift = dir * (uChromaticAberration * 0.0115 * r2);
                    sharpSrgb.r = texture(uColorTex, clamp(uv + caShift, vec2(0.001), vec2(0.999))).r;
                    sharpSrgb.g = texture(uColorTex, uv).g;
                    sharpSrgb.b = texture(uColorTex, clamp(uv - caShift, vec2(0.001), vec2(0.999))).b;
                } else {
                    sharpSrgb = texture(uColorTex, uv).rgb;
                }
                vec3 compLin = srgbToLinear(sharpSrgb);

                float fullCoc = 0.0;
                float rawDepth = texture(uDepthTex, uv).r;
                if (rawDepth > 0.00001 || uTiltShift > 0.004) {
                    float dist = (rawDepth >= 0.99998 || rawDepth <= 0.00001) ? uFar : linearizeDepth(rawDepth, uNear, uFar);
                    fullCoc = computeNormSignedCoc(dist, uFocusDist, uFocalMm, max(0.95, uAperture), max(0.0, uDofMult));
                    if (uTiltShift > 0.004) {
                        float band = abs(uv.y - uTiltFocusY);
                        float tsCoc = smoothstep(0.07, 0.44, band) * uTiltShift;
                        float combinedCoc = (abs(fullCoc) >= tsCoc) ? fullCoc : tsCoc;
                        fullCoc = mix(fullCoc, combinedCoc, smoothstep(0.0, 0.45, uTiltShift));
                    }
                    if (uDofEnabled > 0.5 && (uTiltShift > 0.004 || uDofMult > 0.01)) {
                        float farCoc = max(0.0, fullCoc);
                        vec4 farSample = texture(uFarTex, uv);
                        float farMix = smoothstep(0.015, 0.16, farCoc);
                        compLin = mix(compLin, farSample.rgb, farMix);

                        vec4 nearPremul = texture(uNearTex, uv);
                        compLin = nearPremul.rgb + compLin * (1.0 - clamp(nearPremul.a, 0.0, 1.0));
                    }
                }

                // Apply Deterministic Zero-Flicker Realistic Lighting Engine (Modes 1..4) in LINEAR light!
                // True optical defocus integration: shadows & GI NEVER vanish when out of focus (no knife-cut or
                // telephoto focus-plane stripe!) — instead they softly blur to match the active bokeh Circle of Confusion!
                if (uRtEnabled > 0.5 && rawDepth > 0.00001 && rawDepth < 0.99995) {
                    float cocAbs = (uDofEnabled > 0.5 && (uTiltShift > 0.004 || uDofMult > 0.01))
                            ? abs(fullCoc) : 0.0;
                    float blurWeight = smoothstep(0.02, 0.35, cocAbs);

                    vec4 rt = texture(uRtgiTex, uv);
                    if (blurWeight > 0.005) {
                        // 9-tap circular bokeh blur on RTGI light + shadow so out-of-focus shadows soften seamlessly!
                        vec2 bOff = (clamp(cocAbs, 0.0, 1.0) * 14.0) / max(vec2(1.0), uResolution);
                        vec2 bOff2 = bOff * 0.55;
                        vec4 rtSoft = rt * 0.20
                                + texture(uRtgiTex, clamp(uv + vec2( bOff.x,  0.0), 0.001, 0.999)) * 0.10
                                + texture(uRtgiTex, clamp(uv + vec2(-bOff.x,  0.0), 0.001, 0.999)) * 0.10
                                + texture(uRtgiTex, clamp(uv + vec2( 0.0,  bOff.y), 0.001, 0.999)) * 0.10
                                + texture(uRtgiTex, clamp(uv + vec2( 0.0, -bOff.y), 0.001, 0.999)) * 0.10
                                + texture(uRtgiTex, clamp(uv + vec2( bOff2.x,  bOff2.y), 0.001, 0.999)) * 0.10
                                + texture(uRtgiTex, clamp(uv + vec2(-bOff2.x,  bOff2.y), 0.001, 0.999)) * 0.10
                                + texture(uRtgiTex, clamp(uv + vec2( bOff2.x, -bOff2.y), 0.001, 0.999)) * 0.10
                                + texture(uRtgiTex, clamp(uv + vec2(-bOff2.x, -bOff2.y), 0.001, 0.999)) * 0.10;
                        rt = mix(rt, rtSoft, blurWeight);
                    }

                    float ao = clamp(rt.a, 0.08, 1.0);
                    vec3 rtLight = max(vec3(0.0), rt.rgb);
                    // Keep shadow energy continuous across the entire focus plane (never erase shadows in out-of-focus zones!)
                    float aoDarken = pow(ao, 0.92 + uRtAoStrength * 1.10);
                    compLin *= mix(1.0, aoDarken, clamp(0.42 + uRtAoStrength * 0.52, 0.0, 0.94));

                    // Energy-conserving soft compression so overlapping lights never blow out to dead white
                    vec3 compressedRt = rtLight / (vec3(1.0) + rtLight * 0.85);
                    if (uRtEnabled > 3.5) {
                        // Mode 4 (GGX Cinema Specular + Schlick Fresnel + Filmic Local Contrast)
                        compLin += compressedRt * (uRtGiStrength * 1.45);
                        float lC = dot(compLin, vec3(0.2126, 0.7152, 0.0722));
                        float sCurve = mix(0.88, 1.12, smoothstep(0.03, 0.55, lC));
                        compLin *= mix(1.0, sCurve, uRtAoStrength * 0.55);
                    } else {
                        // Modes 1..3 (Radiance Cascades / 3D Colored Light Field / Octahedral RSM):
                        // Use bokeh-matched compLin albedo in defocused zones so sharp block textures never bleed into bokeh!
                        vec3 sharpLinAlbedo = srgbToLinear(clamp(sharpSrgb, 0.0, 1.0));
                        vec3 baseLin = mix(sharpLinAlbedo, clamp(compLin, vec3(0.0), vec3(1.0)), blurWeight);
                        float bLuma = dot(baseLin, vec3(0.2126, 0.7152, 0.0722));
                        vec3 vividAlbedo = clamp(mix(vec3(bLuma), baseLin, 1.18) * 1.15, vec3(0.0), vec3(0.92));
                        float baseLuma = dot(compLin, vec3(0.2126, 0.7152, 0.0722));
                        float rtChroma = max(compressedRt.r, max(compressedRt.g, compressedRt.b))
                                       - min(compressedRt.r, min(compressedRt.g, compressedRt.b));
                        float chromaWeight = clamp(rtChroma * 2.5, 0.0, 1.0);
                        vec3 surfaceAlbedo = vividAlbedo + vec3(0.018 * chromaWeight);
                        float headroom = mix(1.0 / (1.0 + baseLuma * 2.4), 1.0 / (1.0 + baseLuma * 0.55), chromaWeight);
                        compLin += compressedRt * surfaceAlbedo * (uRtGiStrength * 1.50 * headroom);
                    }
                }

                // Apply physical Exposure Triangle EV (Aperture × Shutter × ISO + EV) in true LINEAR light before tone-mapping!
                compLin *= pow(2.0, uExposureEv);

                // Physical On-Camera Xenon Direct Flash (5600K CCD / Film Direct-Flash Selfie Lighting!)
                //  1. Ambient & peripheral exposure pull-down (real flash metering darkens surroundings & far background!)
                //  2. Focused center reflector beam cone + inverse-square 3D depth falloff (bright center foreground, dark far background/sky!)
                //  3. View-space surface normal facing check (front-facing faces catch crisp direct light, side faces fall off naturally!)
                //  4. Subtle hot-shoe offset drop-shadow behind closer foreground silhouettes + delicate direct-flash specular sheen!
                if (uFlashBoost > 0.004) {
                    float fPow = clamp(uFlashBoost, 0.0, 1.0);
                    float aspF = uResolution.x / max(1.0, uResolution.y);
                    vec2 fc = (uv - 0.5) * vec2(aspF, 1.0);
                    float rSq = dot(fc, fc);

                    bool isGeo = (rawDepth > 0.00001 && rawDepth < 0.99995);
                    float zC = isGeo ? linearizeDepth(rawDepth, uNear, uFar) : uFar;

                    // 1) Flash AE ambient pull-down: outer edges & far background/sky drop into moody shadow so the center subject pops!
                    float edgeDim = mix(1.0, exp(-rSq * 2.10), 0.82 * fPow);
                    float bgDim = isGeo
                            ? mix(0.72, 0.30, smoothstep(2.2, 10.0, zC))
                            : 0.28;
                    vec3 origLin = compLin;
                    compLin *= mix(1.0, bgDim, fPow) * edgeDim;

                    // 2) Direct 3D xenon flash illumination on geometry:
                    //    Purely multiplicative physical reflection (Albedo * Flash) -> DEEP blacks stay inky black (ZERO milky gray haze on hair/eyes/selfie stick!)
                    if (isGeo) {
                        float tanHalfY = 12.0 / max(6.0, uFocalMm);
                        vec2 tx = 1.0 / max(vec2(1.0), uResolution);

                        float dL = texture(uDepthTex, clamp(uv - vec2(tx.x, 0.0), vec2(0.001), vec2(0.999))).r;
                        float dR = texture(uDepthTex, clamp(uv + vec2(tx.x, 0.0), vec2(0.001), vec2(0.999))).r;
                        float dD = texture(uDepthTex, clamp(uv - vec2(0.0, tx.y), vec2(0.001), vec2(0.999))).r;
                        float dU = texture(uDepthTex, clamp(uv + vec2(0.0, tx.y), vec2(0.001), vec2(0.999))).r;
                        float zL = (dL >= 0.99995) ? uFar : linearizeDepth(dL, uNear, uFar);
                        float zR = (dR >= 0.99995) ? uFar : linearizeDepth(dR, uNear, uFar);
                        float zD = (dD >= 0.99995) ? uFar : linearizeDepth(dD, uNear, uFar);
                        float zU = (dU >= 0.99995) ? uFar : linearizeDepth(dU, uNear, uFar);

                        vec2 ndcC = uv * 2.0 - 1.0;
                        vec3 pC = vec3(ndcC.x * aspF * tanHalfY * zC, ndcC.y * tanHalfY * zC, -zC);

                        vec3 dPdx;
                        if (abs(zR - zC) < abs(zC - zL)) {
                            vec2 nR = (uv + vec2(tx.x, 0.0)) * 2.0 - 1.0;
                            dPdx = vec3(nR.x * aspF * tanHalfY * zR, nR.y * tanHalfY * zR, -zR) - pC;
                        } else {
                            vec2 nL = (uv - vec2(tx.x, 0.0)) * 2.0 - 1.0;
                            dPdx = pC - vec3(nL.x * aspF * tanHalfY * zL, nL.y * tanHalfY * zL, -zL);
                        }
                        vec3 dPdy;
                        if (abs(zU - zC) < abs(zC - zD)) {
                            vec2 nU = (uv + vec2(0.0, tx.y)) * 2.0 - 1.0;
                            dPdy = vec3(nU.x * aspF * tanHalfY * zU, nU.y * tanHalfY * zU, -zU) - pC;
                        } else {
                            vec2 nD = (uv - vec2(0.0, tx.y)) * 2.0 - 1.0;
                            dPdy = pC - vec3(nD.x * aspF * tanHalfY * zD, nD.y * tanHalfY * zD, -zD);
                        }

                        vec3 vN = cross(dPdx, dPdy);
                        float nLen = length(vN);
                        vN = (nLen > 1e-6) ? (vN / nLen) : vec3(0.0, 0.0, 1.0);
                        if (vN.z < 0.0) vN = -vN;

                        // Hot-shoe flash origin slightly above lens center (natural direct-flash modeling!)
                        vec3 toFlash = normalize(vec3(0.0, 0.16, 0.0) - pC);
                        float ndf = clamp(dot(vN, toFlash), 0.0, 1.0);
                        // Brightest on front-facing planes, with subtle wrap so angled shoulders/clothes don't drop off harshly
                        float facing = mix(0.22, 1.0, pow(max(0.0, ndf), 0.85));

                        // Focused compact-flash reflector cone (bright punchy center -> smooth natural edge falloff)
                        float beamCone = exp(-rSq * 2.25);

                        // Physical inverse-square depth falloff:
                        // Clamp dEff >= 1.25m so a hand holding the selfie stick stays luminous without clipping flat white
                        float dEff = max(1.25, zC);
                        float distFalloff = 1.0 / (1.0 + 0.055 * dEff * dEff);

                        // Subtle hot-shoe drop shadow right behind closer foreground silhouettes
                        float dShadowTap = texture(uDepthTex, clamp(uv + vec2(0.0, 0.011), vec2(0.001), vec2(0.999))).r;
                        float zAbove = (dShadowTap >= 0.99995) ? uFar : linearizeDepth(dShadowTap, uNear, uFar);
                        float occluderGap = max(0.0, zC - zAbove);
                        float flashShadow = mix(1.0, 0.42, smoothstep(0.18, 0.72, occluderGap) * smoothstep(9.0, 1.2, zC));

                        // Crisp 5600K xenon flash tube color
                        vec3 xenonCol = vec3(1.00, 0.985, 0.96);
                        float flashIrr = fPow * beamCone * distFalloff * facing * flashShadow;

                        // Hue-preserving high-output xenon reflectance (+2.5 EV pop on foreground; ZERO gray floor on blacks!)
                        float origLuma = dot(origLin, vec3(0.2126, 0.7152, 0.0722));
                        vec3 vividBase = max(vec3(0.0), mix(vec3(origLuma), origLin, 1.14));
                        // Smooth photographic shoulder keeps close skin bright & glowing without flat paper-white clipping
                        float headroom = 1.0 / (1.0 + origLuma * 1.45);
                        vec3 flashDiff = vividBase * xenonCol * (flashIrr * 4.20 * headroom);

                        // Crisp direct-flash specular highlight ONLY on mid/bright front-facing surfaces (never lifts blacks!)
                        float specGate = smoothstep(0.07, 0.30, origLuma);
                        vec3 flashSpec = xenonCol * (pow(ndf, 8.0) * beamCone * distFalloff * flashShadow * fPow * specGate * 0.11);

                        compLin += flashDiff + flashSpec;
                    }
                }

                // Optical Light Phenomena in TRUE Linear Light (before filmic highlight roll-off!):
                //  1. 3-Level Dual-Kawase Black Pro-Mist soft glass diffusion glow
                //  2. Kodak / CineStill crimson-orange film halation
                //  3. Aperture-coupled 8-point spectral diffraction sunstars (sharpens smoothly f/2.8 -> f/16!)
                //  4. John Chapman multi-coated diagonal ghosting & chromatic halo lens flare
                //  5. Screen-space Volumetric Tyndall God Rays (depth-occluded sun/moon shafts!)
                //  6. Procedural Optical Lens Dirt / Micro-Dust illuminated ONLY where strong light hits the lens!
                vec3 mistCol = vec3(0.0);
                vec3 flareCol = vec3(0.0);
                vec3 godRayCol = vec3(0.0);

                if (uBlackMist > 0.004 || uHalation > 0.004 || uLensDirt > 0.004) {
                    mistCol = texture(uMistTex, uv).rgb;
                    if (uBlackMist > 0.004) {
                        compLin += mistCol * (uBlackMist * 0.78);
                    }
                    if (uHalation > 0.004) {
                        float edgeMask = smoothstep(0.02, 0.42, dot(mistCol, vec3(0.3, 0.5, 0.2)));
                        compLin += mistCol * vec3(1.05, 0.22, 0.04) * (uHalation * 0.90 * (0.45 + 0.55 * edgeMask));
                    }
                }
                if (uSunstar > 0.004) {
                    vec3 starCol = texture(uStarTex, uv).rgb;
                    // Physically accurate: wide-open f/0.95..f/2.0 has retracted blades (no diffraction spikes); stopping down f/2.8->f/16 grows crisp 8-point sunstars!
                    float apFactor = mix(0.0, 1.55, smoothstep(2.0, 11.0, uAperture));
                    compLin += starCol * (uSunstar * apFactor * 0.95);
                }
                if (uLensFlare > 0.004) {
                    vec2 qTex = 2.0 / max(vec2(1.0), uResolution);
                    flareCol = texture(uFlareTex, uv).rgb * 0.40
                            + texture(uFlareTex, clamp(uv + vec2( qTex.x,  qTex.y), 0.001, 0.999)).rgb * 0.15
                            + texture(uFlareTex, clamp(uv + vec2(-qTex.x,  qTex.y), 0.001, 0.999)).rgb * 0.15
                            + texture(uFlareTex, clamp(uv + vec2( qTex.x, -qTex.y), 0.001, 0.999)).rgb * 0.15
                            + texture(uFlareTex, clamp(uv + vec2(-qTex.x, -qTex.y), 0.001, 0.999)).rgb * 0.15;
                    compLin += flareCol * (uLensFlare * 0.95);
                }
                if (uGodRays > 0.004) {
                    vec2 gTex = 1.6 / max(vec2(1.0), uResolution);
                    godRayCol = texture(uGodRayTex, uv).rgb * 0.40
                            + texture(uGodRayTex, clamp(uv + vec2( gTex.x,  gTex.y), 0.001, 0.999)).rgb * 0.15
                            + texture(uGodRayTex, clamp(uv + vec2(-gTex.x,  gTex.y), 0.001, 0.999)).rgb * 0.15
                            + texture(uGodRayTex, clamp(uv + vec2( gTex.x, -gTex.y), 0.001, 0.999)).rgb * 0.15
                            + texture(uGodRayTex, clamp(uv + vec2(-gTex.x, -gTex.y), 0.001, 0.999)).rgb * 0.15;
                    compLin += godRayCol * uGodRays;
                }
                if (uLensDirt > 0.004) {
                    vec3 lensHit = mistCol * 1.15 + flareCol * 2.0 + godRayCol * 1.1;
                    float dirt = lensDirtMask(vUv);
                    compLin += lensHit * dirt * (uLensDirt * 0.82);
                }

                vec3 finalSrgb = linearToSrgb(compLin);
                vec3 graded = applyColorGrading(finalSrgb, uv);
                if (uTiltShift > 0.004) {
                    // Subtle miniature architectural diorama saturation & clarity pop
                    float tl = dot(graded, vec3(0.2126, 0.7152, 0.0722));
                    graded = clamp(mix(vec3(tl), graded, 1.0 + 0.22 * uTiltShift), 0.0, 1.0);
                }

                // 3. Viewfinder-Only Pro Assists (Focus Peaking + Highlight Zebra — NEVER baked into captured photos!)
                if (uShowAssists > 0.5) {
                    if (uPeakingMode > 0 && rawDepth > 0.00001) {
                        float inFocus = 1.0 - smoothstep(0.012, 0.055, abs(fullCoc));
                        if (inFocus > 0.25) {
                            vec2 px = 1.0 / max(vec2(1.0), uResolution);
                            float lL = dot(texture(uColorTex, clamp(uv - vec2(px.x, 0.0), vec2(0.001), vec2(0.999))).rgb, vec3(0.299, 0.587, 0.114));
                            float lR = dot(texture(uColorTex, clamp(uv + vec2(px.x, 0.0), vec2(0.001), vec2(0.999))).rgb, vec3(0.299, 0.587, 0.114));
                            float lD = dot(texture(uColorTex, clamp(uv - vec2(0.0, px.y), vec2(0.001), vec2(0.999))).rgb, vec3(0.299, 0.587, 0.114));
                            float lU = dot(texture(uColorTex, clamp(uv + vec2(0.0, px.y), vec2(0.001), vec2(0.999))).rgb, vec3(0.299, 0.587, 0.114));
                            float edge = length(vec2(lR - lL, lU - lD));
                            float peak = smoothstep(0.11, 0.24, edge) * inFocus;
                            vec3 pCol = (uPeakingMode == 1) ? vec3(1.0, 0.20, 0.22)
                                      : (uPeakingMode == 2 ? vec3(0.18, 0.96, 1.0) : vec3(1.0, 0.92, 0.20));
                            graded = mix(graded, pCol, clamp(peak * 0.85, 0.0, 0.85));
                        }
                    }
                    if (uShowZebra > 0.5) {
                        float maxCh = max(graded.r, max(graded.g, graded.b));
                        if (maxCh > 0.955) {
                            float stripe = step(0.55, fract((gl_FragCoord.x + gl_FragCoord.y) * 0.11 - uTime * 1.4));
                            graded = mix(graded, vec3(0.12, 0.12, 0.14), stripe * 0.55);
                        }
                    }
                }

                fragColor = vec4(graded, 1.0);
            }
            """;

    // ==== OPTICAL LIGHT PIPELINE SHADERS (Quarter-Res: Highlight Extract + Black Mist/Halation + Sunstars + Lens Flare) ====
    private static final String LIGHT_EXTRACT_FRAG_SRC = """
            #version 330 core
            in vec2 vUv;
            out vec4 outBright;
            uniform sampler2D uColorTex;
            uniform vec2 uFullTexel;

            vec3 srgbToLin(vec3 c) {
                return pow(max(c, vec3(0.0)), vec3(2.2));
            }

            void main() {
                // 4-tap anti-flicker box downsample into linear light
                vec2 o = uFullTexel;
                vec3 c0 = srgbToLin(texture(uColorTex, clamp(vUv + vec2(-o.x, -o.y), 0.001, 0.999)).rgb);
                vec3 c1 = srgbToLin(texture(uColorTex, clamp(vUv + vec2( o.x, -o.y), 0.001, 0.999)).rgb);
                vec3 c2 = srgbToLin(texture(uColorTex, clamp(vUv + vec2(-o.x,  o.y), 0.001, 0.999)).rgb);
                vec3 c3 = srgbToLin(texture(uColorTex, clamp(vUv + vec2( o.x,  o.y), 0.001, 0.999)).rgb);
                vec3 col = (c0 + c1 + c2 + c3) * 0.25;

                // Jorge Jimenez soft quadratic knee highlight extraction (preserves vivid lamp/neon colors!)
                float peak = max(col.r, max(col.g, col.b));
                float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
                float br = mix(luma, peak, 0.55);
                float threshold = 0.56;
                float knee = 0.32;
                float soft = clamp(br - threshold + knee, 0.0, 2.0 * knee);
                soft = (soft * soft) / max(1e-5, 4.0 * knee);
                float contrib = max(soft, br - threshold) / max(br, 1e-4);
                vec3 extracted = col * clamp(contrib, 0.0, 2.5);
                outBright = vec4(extracted, 1.0);
            }
            """;

    private static final String MIST_BLUR_FRAG_SRC = """
            #version 330 core
            in vec2 vUv;
            out vec4 outBlur;
            uniform sampler2D uSrcTex;
            uniform vec2 uDirTexel;

            void main() {
                // Wide 13-tap separable Gaussian blur for silky Black Pro-Mist & Film Halation
                const float w0 = 0.160;
                const float w1 = 0.145;
                const float w2 = 0.115;
                const float w3 = 0.080;
                const float w4 = 0.048;
                const float w5 = 0.024;
                const float w6 = 0.008;
                vec3 sum = texture(uSrcTex, vUv).rgb * w0;
                sum += (texture(uSrcTex, clamp(vUv + uDirTexel * 1.4, 0.001, 0.999)).rgb
                      + texture(uSrcTex, clamp(vUv - uDirTexel * 1.4, 0.001, 0.999)).rgb) * w1;
                sum += (texture(uSrcTex, clamp(vUv + uDirTexel * 3.0, 0.001, 0.999)).rgb
                      + texture(uSrcTex, clamp(vUv - uDirTexel * 3.0, 0.001, 0.999)).rgb) * w2;
                sum += (texture(uSrcTex, clamp(vUv + uDirTexel * 5.0, 0.001, 0.999)).rgb
                      + texture(uSrcTex, clamp(vUv - uDirTexel * 5.0, 0.001, 0.999)).rgb) * w3;
                sum += (texture(uSrcTex, clamp(vUv + uDirTexel * 7.5, 0.001, 0.999)).rgb
                      + texture(uSrcTex, clamp(vUv - uDirTexel * 7.5, 0.001, 0.999)).rgb) * w4;
                sum += (texture(uSrcTex, clamp(vUv + uDirTexel * 10.5, 0.001, 0.999)).rgb
                      + texture(uSrcTex, clamp(vUv - uDirTexel * 10.5, 0.001, 0.999)).rgb) * w5;
                sum += (texture(uSrcTex, clamp(vUv + uDirTexel * 14.0, 0.001, 0.999)).rgb
                      + texture(uSrcTex, clamp(vUv - uDirTexel * 14.0, 0.001, 0.999)).rgb) * w6;
                outBlur = vec4(sum, 1.0);
            }
            """;

    private static final String STAR_STREAK_FRAG_SRC = """
            #version 330 core
            in vec2 vUv;
            out vec4 outStar;
            uniform sampler2D uBrightTex;
            uniform vec2 uQuarterTexel;
            uniform float uAspect;
            uniform float uAperture;

            void main() {
                // Kawase-inspired 8-point aperture diffraction starburst across EVERY bright point light!
                // 4 conjugate axes (tilted 15 deg like an 8-blade mirrorless diaphragm) with subtle spectral dispersion
                float lenScale = mix(0.65, 1.55, smoothstep(2.0, 14.0, uAperture));
                float decay = mix(0.80, 0.885, smoothstep(2.0, 14.0, uAperture));
                vec3 acc = vec3(0.0);

                for (int a = 0; a < 4; a++) {
                    float ang = 0.261799 + float(a) * 0.78539816; // 15° + a*45° -> 8 crisp rays
                    vec2 dir = vec2(cos(ang) / max(0.5, uAspect), sin(ang)) * (uQuarterTexel.y * 2.1 * lenScale);
                    float w = 1.0;
                    for (int s = 1; s <= 12; s++) {
                        float fs = float(s);
                        w *= decay;
                        vec2 off = dir * fs;
                        vec3 p = texture(uBrightTex, clamp(vUv + off, 0.001, 0.999)).rgb;
                        vec3 m = texture(uBrightTex, clamp(vUv - off, 0.001, 0.999)).rgb;
                        // Keep only crisp bright point cores so flat clouds don't streak
                        float pkP = max(p.r, max(p.g, p.b));
                        float pkM = max(m.r, max(m.g, m.b));
                        p *= smoothstep(0.18, 0.55, pkP);
                        m *= smoothstep(0.18, 0.55, pkM);
                        // Subtle Fraunhofer diffraction spectral tint along ray length
                        float t = fs / 12.0;
                        vec3 spec = mix(vec3(0.92, 0.97, 1.08), vec3(1.10, 0.96, 0.82), t);
                        acc += (p + m) * (w * 0.075) * spec;
                    }
                }
                outStar = vec4(acc, 1.0);
            }
            """;

    private static final String LENS_FLARE_FRAG_SRC = """
            #version 330 core
            in vec2 vUv;
            out vec4 outFlare;
            uniform sampler2D uBrightTex;
            uniform vec2 uQuarterTexel;
            uniform float uAspect;

            vec3 sampleChromatic(vec2 uv, vec2 dir, float distAmt) {
                float r = texture(uBrightTex, clamp(uv + dir * distAmt, 0.001, 0.999)).r;
                float g = texture(uBrightTex, clamp(uv, 0.001, 0.999)).g;
                float b = texture(uBrightTex, clamp(uv - dir * distAmt, 0.001, 0.999)).b;
                return vec3(r, g, b);
            }

            void main() {
                // John Chapman Pseudo Lens Flare: flipped bright map -> diagonal multi-coated ghosts + chromatic halo + subtle streak!
                vec2 flipped = vec2(1.0) - vUv;
                vec2 ghostVec = (vec2(0.5) - flipped) * 0.34;
                vec2 dirNorm = normalize(ghostVec + vec2(1e-5));
                vec3 result = vec3(0.0);

                // 1. 5 Multi-Coated AR-Reflection Ghosts along the optical center axis
                const vec3 ghostTints[5] = vec3[](
                    vec3(0.55, 0.82, 1.25), // Sapphire coating
                    vec3(0.45, 1.12, 0.88), // Emerald AR coating
                    vec3(1.15, 0.86, 0.52), // Warm amber reflection
                    vec3(0.85, 0.55, 1.18), // Violet multi-coat
                    vec3(0.65, 0.92, 1.10)  // Soft cyan secondary
                );
                for (int i = 0; i < 5; i++) {
                    vec2 suv = fract(flipped + ghostVec * float(i + 1));
                    float dCenter = length(vec2(0.5) - suv) / 0.7071;
                    float weight = pow(max(0.0, 1.0 - dCenter), 2.6);
                    vec3 s = sampleChromatic(suv, dirNorm, 0.0045 * float(i + 1));
                    float pk = max(s.r, max(s.g, s.b));
                    s *= smoothstep(0.24, 0.65, pk);
                    result += s * weight * ghostTints[i] * 0.28;
                }

                // 2. Chromatic Lens Halo Ring around optical reflection
                vec2 haloVec = dirNorm * vec2(0.36 / max(0.5, uAspect), 0.36);
                vec2 huv = clamp(flipped + haloVec, 0.001, 0.999);
                float hDist = length(vec2(0.5) - huv) / 0.7071;
                float hWeight = pow(max(0.0, 1.0 - hDist), 3.5);
                vec3 haloCol = sampleChromatic(huv, dirNorm, 0.010);
                haloCol *= smoothstep(0.26, 0.68, max(haloCol.r, max(haloCol.g, haloCol.b)));
                result += haloCol * hWeight * vec3(0.82, 0.92, 1.12) * 0.24;

                // 3. Subtle Horizontal Anamorphic Cinema Coating Streak on intense hotspots
                vec3 anam = vec3(0.0);
                for (int k = 1; k <= 8; k++) {
                    float fk = float(k);
                    float aw = pow(0.78, fk);
                    vec2 off = vec2(uQuarterTexel.x * fk * 3.8, 0.0);
                    vec3 sp = texture(uBrightTex, clamp(vUv + off, 0.001, 0.999)).rgb;
                    vec3 sm = texture(uBrightTex, clamp(vUv - off, 0.001, 0.999)).rgb;
                    sp *= smoothstep(0.38, 0.78, max(sp.r, max(sp.g, sp.b)));
                    sm *= smoothstep(0.38, 0.78, max(sm.r, max(sm.g, sm.b)));
                    anam += (sp + sm) * (aw * 0.045);
                }
                result += anam * vec3(0.45, 0.78, 1.25);

                outFlare = vec4(result, 1.0);
            }
            """;

    // Dual-Kawase Downsample (SIGGRAPH 2015 Marius Bjorge - 5-tap anti-firefly bilinear downsample)
    private static final String KAWASE_DOWN_FRAG_SRC = """
            #version 330 core
            in vec2 vUv;
            out vec4 outDown;
            uniform sampler2D uSrcTex;
            uniform vec2 uHalfPixel;

            void main() {
                vec3 sum = texture(uSrcTex, vUv).rgb * 4.0;
                sum += texture(uSrcTex, clamp(vUv - uHalfPixel, 0.001, 0.999)).rgb;
                sum += texture(uSrcTex, clamp(vUv + uHalfPixel, 0.001, 0.999)).rgb;
                sum += texture(uSrcTex, clamp(vUv + vec2( uHalfPixel.x, -uHalfPixel.y), 0.001, 0.999)).rgb;
                sum += texture(uSrcTex, clamp(vUv + vec2(-uHalfPixel.x,  uHalfPixel.y), 0.001, 0.999)).rgb;
                outDown = vec4(sum * 0.125, 1.0);
            }
            """;

    // Dual-Kawase Upsample + Multi-Scale Pyramid Combine (crisp core + silky mid-bloom + wide dreamy mist!)
    private static final String KAWASE_UP_FRAG_SRC = """
            #version 330 core
            in vec2 vUv;
            out vec4 outUp;
            uniform sampler2D uLowTex;
            uniform sampler2D uHighTex;
            uniform vec2 uHalfPixel;
            uniform float uLowWeight;
            uniform float uHighWeight;

            void main() {
                vec2 hp = uHalfPixel;
                vec3 sum = texture(uLowTex, clamp(vUv + vec2(-hp.x * 2.0, 0.0), 0.001, 0.999)).rgb;
                sum += texture(uLowTex, clamp(vUv + vec2( hp.x * 2.0, 0.0), 0.001, 0.999)).rgb;
                sum += texture(uLowTex, clamp(vUv + vec2(0.0,  hp.y * 2.0), 0.001, 0.999)).rgb;
                sum += texture(uLowTex, clamp(vUv + vec2(0.0, -hp.y * 2.0), 0.001, 0.999)).rgb;
                sum += texture(uLowTex, clamp(vUv + vec2(-hp.x,  hp.y), 0.001, 0.999)).rgb * 2.0;
                sum += texture(uLowTex, clamp(vUv + vec2( hp.x,  hp.y), 0.001, 0.999)).rgb * 2.0;
                sum += texture(uLowTex, clamp(vUv + vec2(-hp.x, -hp.y), 0.001, 0.999)).rgb * 2.0;
                sum += texture(uLowTex, clamp(vUv + vec2( hp.x, -hp.y), 0.001, 0.999)).rgb * 2.0;
                vec3 up = sum / 12.0;
                vec3 hi = texture(uHighTex, vUv).rgb;
                outUp = vec4(up * uLowWeight + hi * uHighWeight, 1.0);
            }
            """;

    // Hybrid 360-Degree Volumetric Tyndall God Rays — Pass 1:
    //   A) Facing sun: Dense 48-Step Pre-Filtered 2D Radial March (covers far forests & horizon with zero leaf dotting!)
    //   B) All 360° angles (side-lit, back-lit & indoor windows): 16-Step 3D Voxel Volumetric Raymarch + Stained-Glass Colored Shafts!
    private static final String GOD_RAYS_FRAG_SRC = """
            #version 330 core
            in vec2 vUv;
            out vec4 outRays;
            uniform sampler2D uDepthTex;
            uniform sampler2D uBrightTex;
            uniform sampler3D uVoxelTex;
            uniform vec2 uSunPos;
            uniform vec2 uQuarterTexel;
            uniform vec3 uSunColor;
            uniform float uSunVis;
            uniform float uVolVis;
            uniform float uSunRayScale;
            uniform float uPtVolWeight;
            uniform vec3 uSunDir;
            uniform float uNear, uFar, uTanHalfH, uTanHalfV;
            uniform vec3 uCamPos, uCamRight, uCamUp, uCamFwd;
            uniform vec3 uVoxelOrigin, uVoxelSize;
            uniform int uLightCount;
            uniform vec4 uLightPos[24];
            uniform vec4 uLightCol[24];

            float ign(vec2 px) {
                vec3 magic = vec3(0.06711056, 0.00583715, 52.9829189);
                return fract(magic.z * fract(dot(px, magic.xy)));
            }

            float linearizeDepth(float d) {
                float z = d * 2.0 - 1.0;
                return (2.0 * uNear * uFar) / max(0.0001, (uFar + uNear - z * (uFar - uNear)));
            }

            vec3 srgbToLin(vec3 c) {
                return pow(max(c, vec3(0.0)), vec3(2.2));
            }

            // Soft 3-tap sky-opening estimator: strictly requires true sky depth (~1.0) so distant/Voxy LOD
            // skyscrapers at 150m..400m (non-linear depth 0.9997..0.99995) properly occlude Sun/Moon God Rays!
            float sampleSkyOpen(vec2 uv, vec2 perp) {
                float d0 = texture(uDepthTex, uv).r;
                float d1 = texture(uDepthTex, clamp(uv + perp, 0.001, 0.999)).r;
                float d2 = texture(uDepthTex, clamp(uv - perp, 0.001, 0.999)).r;
                float s0 = smoothstep(0.999975, 0.999999, d0);
                float s1 = smoothstep(0.999975, 0.999999, d1);
                float s2 = smoothstep(0.999975, 0.999999, d2);
                return s0 * 0.50 + (s1 + s2) * 0.25;
            }

            // Henyey-Greenstein Mie Phase Function with clean side/back volumetric visibility floor
            float miePhase(float cosTheta) {
                float g = 0.56;
                float g2 = g * g;
                float denom = max(0.08, 1.0 + g2 - 2.0 * g * cosTheta);
                float hg = (1.0 - g2) / (4.0 * 3.14159265 * pow(denom, 1.5));
                return clamp(0.32 + hg * 1.15, 0.32, 1.55);
            }

            void main() {
                vec3 totalRays = vec3(0.0);
                float jitter = ign(gl_FragCoord.xy);

                // ---- PART A: 2D Screen-Space Radial God Rays (when facing toward Sun/Moon) ----
                if (uSunVis > 0.005 && uSunRayScale > 0.002) {
                    const int STEPS = 48;
                    vec2 toSun = vUv - uSunPos;
                    float distToSun = length(toSun);
                    float marchLen = min(distToSun, 0.62);
                    vec2 dirNorm = toSun / max(1e-4, distToSun);
                    vec2 delta = dirNorm * (marchLen / float(STEPS));
                    vec2 perp = vec2(-dirNorm.y, dirNorm.x) * (uQuarterTexel * 0.65);

                    vec2 tc = vUv - delta * jitter;
                    float decay = 1.0;
                    vec3 acc2d = vec3(0.0);

                    for (int i = 0; i < STEPS; i++) {
                        tc -= delta;
                        if (tc.x >= 0.001 && tc.x <= 0.999 && tc.y >= 0.001 && tc.y <= 0.999) {
                            float skyOpen = sampleSkyOpen(tc, perp);
                            if (skyOpen > 0.01) {
                                vec3 br = texture(uBrightTex, tc).rgb;
                                // Concentrate radial emission around the Sun/Moon corona (ZERO flat sky-haze floor
                                // so dark night sky stays deep & starry without carving a black halo around skyscrapers!)
                                float radialMask = smoothstep(0.68, 0.0, length(tc - uSunPos));
                                float corona = radialMask * radialMask;
                                vec3 emitter = (uSunColor * (1.28 * corona) + br * (0.30 + 0.70 * radialMask)) * skyOpen;
                                acc2d += emitter * decay;
                            }
                        }
                        decay *= 0.952;
                    }
                    float cone = smoothstep(1.35, 0.05, distToSun);
                    totalRays += acc2d * (0.032 * uSunVis * uSunRayScale * (0.35 + 0.65 * cone));
                }

                // ---- PART B & C: 360° 3D Volumetric Sun Shafts + Indoor Point-Light Volumetric Beams ----
                bool doSunVol = (uVolVis > 0.005 && uSunRayScale > 0.002 && uVoxelSize.x > 1.0);
                bool doPtVol = (uPtVolWeight > 0.005 && uLightCount > 0 && uVoxelSize.x > 1.0);
                if (doSunVol || doPtVol) {
                    float rawD = texture(uDepthTex, vUv).r;
                    vec2 ndc = vUv * 2.0 - 1.0;
                    vec3 viewDir = normalize(vec3(ndc.x * uTanHalfH, ndc.y * uTanHalfV, -1.0));
                    float sceneZ = (rawD >= 0.99995 || rawD <= 0.00001) ? 28.0 : linearizeDepth(rawD);
                    // Convert view-space Z-depth to true Euclidean ray distance (fixes 10mm ultra-wide foreshortening!)
                    float sceneDist = min(sceneZ / max(0.25, -viewDir.z), 28.0);
                    if (sceneDist > 0.6) {
                        vec3 worldDir = normalize(uCamRight * viewDir.x + uCamUp * viewDir.y + uCamFwd * (-viewDir.z));

                        // PART B: 360° 3D Volumetric Sun/Moon Shafts
                        if (doSunVol) {
                            float cosTheta = dot(worldDir, uSunDir);
                            float phase = miePhase(cosTheta);
                            float sideBackBoost = mix(1.0, 0.42, clamp(uSunVis, 0.0, 1.0));

                            const int VSTEPS = 16;
                            float tStart = 0.65;
                            float tEnd = max(tStart + 0.2, sceneDist);
                            float dt = (tEnd - tStart) / float(VSTEPS);

                            vec3 acc3d = vec3(0.0);
                            float shadowHits = 0.0;
                            float validSteps = 0.0;
                            float tintedHits = 0.0;

                            for (int s = 0; s < VSTEPS; s++) {
                                float t = tStart + (float(s) + jitter) * dt;
                                vec3 p = uCamPos + worldDir * t;
                                vec3 rel = (p - uVoxelOrigin) / uVoxelSize;
                                if (any(lessThan(rel, vec3(0.01))) || any(greaterThan(rel, vec3(0.99)))) continue;

                                vec4 selfVox = texture(uVoxelTex, rel);
                                if (selfVox.a > 0.14 && selfVox.a < 0.45) continue;
                                validSteps += 1.0;

                                vec3 trans = vec3(1.0);
                                bool hitShadow = false;
                                bool hitGlass = false;
                                for (int k = 1; k <= 18; k++) {
                                    vec3 sp = p + uSunDir * (float(k) * 1.15);
                                    vec3 srel = (sp - uVoxelOrigin) / uVoxelSize;
                                    if (any(lessThan(srel, vec3(0.005))) || any(greaterThan(srel, vec3(0.995)))) break;
                                    vec4 sv = texture(uVoxelTex, srel);
                                    if (sv.a > 0.14 && sv.a < 0.45) {
                                        trans = vec3(0.0);
                                        hitShadow = true;
                                        break;
                                    } else if (sv.a >= 0.45 && sv.a < 0.80) {
                                        trans *= mix(vec3(0.06), srgbToLin(sv.rgb), 0.94);
                                        hitGlass = true;
                                    }
                                }
                                if (hitShadow) {
                                    shadowHits += 1.0;
                                } else {
                                    if (hitGlass) tintedHits += 1.0;
                                    float distWeight = smoothstep(0.65, 3.5, t) * exp(-t * 0.045);
                                    acc3d += trans * distWeight;
                                }
                            }

                            if (validSteps > 0.5) {
                                float shadowFrac = shadowHits / validSteps;
                                float glassBoost = (tintedHits > 0.5) ? 1.65 : 1.0;
                                float shaftContrast = max(
                                    mix(0.14, 1.0, smoothstep(0.04, 0.36, shadowFrac)),
                                    (tintedHits > 0.5) ? 1.0 : 0.0
                                );
                                vec3 volLight = (acc3d / float(VSTEPS)) * uSunColor * (uVolVis * uSunRayScale * phase * sideBackBoost * shaftContrast * glassBoost * 0.62);
                                totalRays += volLight;
                            }
                        }

                        // PART C: Indoor 3D Point-Light Volumetric Beams (cinematic light cones shooting through windows & stained glass!)
                        if (doPtVol) {
                            const int PSTEPS = 16;
                            float ptEnd = min(sceneDist, 20.0);
                            float ptStart = 0.55;
                            if (ptEnd > ptStart + 0.25) {
                                float pdt = (ptEnd - ptStart) / float(PSTEPS);
                                int maxPL = min(uLightCount, 8);
                                ivec3 volMax = ivec3(uVoxelSize) - ivec3(1);
                                vec3 ptAcc = vec3(0.0);
                                float ptShadowHits = 0.0;
                                float ptTotalTests = 0.0;
                                float ptGlassHits = 0.0;

                                for (int s = 0; s < PSTEPS; s++) {
                                    float t = ptStart + (float(s) + fract(jitter + 0.37)) * pdt;
                                    vec3 p = uCamPos + worldDir * t;
                                    vec3 relP = (p - uVoxelOrigin) / uVoxelSize;
                                    if (any(lessThan(relP, vec3(0.01))) || any(greaterThan(relP, vec3(0.99)))) continue;
                                    vec4 selfV = texture(uVoxelTex, relP);
                                    if (selfV.a > 0.14 && selfV.a < 0.45) continue;

                                    for (int i = 0; i < maxPL; i++) {
                                        vec3 lCenter = uLightPos[i].xyz;
                                        float lum = uLightPos[i].w;
                                        vec3 toL = lCenter - p;
                                        float dist = length(toL);
                                        if (dist > 13.0 || dist < 0.42) continue;

                                        ptTotalTests += 1.0;
                                        vec3 L = toL / dist;
                                        ivec3 targetCell = ivec3(floor(lCenter));
                                        vec3 relS = p - uVoxelOrigin;
                                        ivec3 cell = ivec3(floor(relS));
                                        ivec3 stepDir = ivec3(L.x >= 0.0 ? 1 : -1, L.y >= 0.0 ? 1 : -1, L.z >= 0.0 ? 1 : -1);
                                        vec3 invL = vec3(
                                            abs(L.x) > 1e-5 ? abs(1.0 / L.x) : 1e6,
                                            abs(L.y) > 1e-5 ? abs(1.0 / L.y) : 1e6,
                                            abs(L.z) > 1e-5 ? abs(1.0 / L.z) : 1e6
                                        );
                                        vec3 nextBound = vec3(
                                            (L.x >= 0.0) ? (float(cell.x + 1) - relS.x) : (relS.x - float(cell.x)),
                                            (L.y >= 0.0) ? (float(cell.y + 1) - relS.y) : (relS.y - float(cell.y)),
                                            (L.z >= 0.0) ? (float(cell.z + 1) - relS.z) : (relS.z - float(cell.z))
                                        );
                                        vec3 tMax = nextBound * invL;
                                        float maxT = max(0.0, dist - 0.50);

                                        vec3 trans = vec3(1.0);
                                        bool blocked = false;
                                        bool hitGlass = false;
                                        for (int dda = 0; dda < 18; dda++) {
                                            float tCur;
                                            if (tMax.x < tMax.y && tMax.x < tMax.z) {
                                                tCur = tMax.x; tMax.x += invL.x; cell.x += stepDir.x;
                                            } else if (tMax.y < tMax.z) {
                                                tCur = tMax.y; tMax.y += invL.y; cell.y += stepDir.y;
                                            } else {
                                                tCur = tMax.z; tMax.z += invL.z; cell.z += stepDir.z;
                                            }
                                            if (tCur >= maxT) break;
                                            if (cell.x < 0 || cell.y < 0 || cell.z < 0 || cell.x > volMax.x || cell.y > volMax.y || cell.z > volMax.z) break;
                                            if (cell + ivec3(uVoxelOrigin) == targetCell) break;

                                            vec4 vox = texture(uVoxelTex, (vec3(cell) + vec3(0.5)) / uVoxelSize);
                                            if (vox.a > 0.14 && vox.a < 0.45) {
                                                blocked = true;
                                                break;
                                            } else if (vox.a >= 0.45 && vox.a < 0.80) {
                                                trans *= mix(vec3(0.06), srgbToLin(vox.rgb), 0.94);
                                                hitGlass = true;
                                            }
                                        }

                                        if (blocked) {
                                            ptShadowHits += 1.0;
                                        } else {
                                            if (hitGlass) ptGlassHits += 1.0;
                                            vec3 lCol = srgbToLin(uLightCol[i].rgb);
                                            float atten = (lum * smoothstep(12.5, 1.5, dist) * exp(-dist * 0.16)) / (1.0 + dist * dist * 0.34);
                                            float nearCamFade = smoothstep(0.65, 2.2, t);
                                            ptAcc += lCol * trans * (atten * nearCamFade * (hitGlass ? 1.12 : 0.85));
                                        }
                                    }
                                }

                                if (ptTotalTests > 0.5) {
                                    float occRatio = ptShadowHits / ptTotalTests;
                                    // Crisp contrast gate: delicate translucent shafts through windows/pillars/glass,
                                    // virtually invisible in open shadowless outdoor streets!
                                    float beamGate = max(
                                        mix(0.03, 1.0, smoothstep(0.08, 0.38, occRatio)),
                                        (ptGlassHits > 0.5) ? 0.85 : 0.0
                                    );
                                    vec3 ptVol = (ptAcc * (pdt * 0.16)) * (uPtVolWeight * beamGate);
                                    // Filmic translucency cap so beams stay gossamer & see-through (never solid red/white cloud!)
                                    ptVol = ptVol / (vec3(1.0) + ptVol * 2.4);
                                    totalRays += ptVol;
                                }
                            }
                        }
                    }
                }

                outRays = vec4(totalRays, 1.0);
            }
            """;

    // Pass 2: Adaptive Radial Continuation (facing sun) + Depth-Aware 3D Volumetric Denoise (side/back-lit 360°!)
    private static final String GOD_RAYS_SMOOTH_FRAG_SRC = """
            #version 330 core
            in vec2 vUv;
            out vec4 outSmoothRays;
            uniform sampler2D uRawRaysTex;
            uniform sampler2D uDepthTex;
            uniform vec2 uSunPos;
            uniform vec2 uQuarterTexel;
            uniform float uSunVis;
            uniform float uNear, uFar;

            float linearizeDepth(float d) {
                float z = d * 2.0 - 1.0;
                return (2.0 * uNear * uFar) / max(0.0001, (uFar + uNear - z * (uFar - uNear)));
            }

            void main() {
                vec3 radialRes = vec3(0.0);
                if (uSunVis > 0.02) {
                    vec2 toSun = vUv - uSunPos;
                    float distToSun = length(toSun);
                    vec2 dirNorm = toSun / max(1e-4, distToSun);
                    vec2 perp = vec2(-dirNorm.y, dirNorm.x) * (uQuarterTexel * 0.85);
                    vec2 stepUv = dirNorm * (min(distToSun, 0.24) / 14.0);

                    vec3 acc = vec3(0.0);
                    float wSum = 0.0;
                    float w = 1.0;
                    vec2 tc = vUv;
                    for (int i = 0; i < 14; i++) {
                        vec3 c0 = texture(uRawRaysTex, clamp(tc, 0.001, 0.999)).rgb;
                        vec3 c1 = texture(uRawRaysTex, clamp(tc + perp, 0.001, 0.999)).rgb;
                        vec3 c2 = texture(uRawRaysTex, clamp(tc - perp, 0.001, 0.999)).rgb;
                        vec3 filtered = c0 * 0.56 + (c1 + c2) * 0.22;
                        acc += filtered * w;
                        wSum += w;
                        tc -= stepUv;
                        w *= 0.90;
                    }
                    radialRes = acc / max(1e-4, wSum);
                }

                // Depth-aware 5x5 volumetric filter removes IGN jitter from 360° 3D shafts cleanly!
                vec3 volRes = vec3(0.0);
                if (uSunVis < 0.98) {
                    float cRaw = texture(uDepthTex, vUv).r;
                    float cLin = (cRaw >= 0.99995) ? 60.0 : linearizeDepth(cRaw);
                    float invSigmaD = 1.0 / max(0.35, cLin * 0.08);
                    vec3 accB = vec3(0.0);
                    float wB = 0.0;
                    for (int dy = -2; dy <= 2; dy++) {
                        for (int dx = -2; dx <= 2; dx++) {
                            vec2 suv = clamp(vUv + vec2(float(dx), float(dy)) * (uQuarterTexel * 1.15), 0.001, 0.999);
                            float sRaw = texture(uDepthTex, suv).r;
                            float sLin = (sRaw >= 0.99995) ? 60.0 : linearizeDepth(sRaw);
                            float dd = abs(sLin - cLin) * invSigmaD;
                            float w = exp(-0.18 * float(dx * dx + dy * dy) - dd * dd);
                            accB += texture(uRawRaysTex, suv).rgb * w;
                            wB += w;
                        }
                    }
                    volRes = accB / max(1e-4, wB);
                }

                float blend = smoothstep(0.02, 0.35, uSunVis);
                outSmoothRays = vec4(mix(volRes, radialRes, blend), 1.0);
            }
            """;

    // ==== MODE 3 PRE-PASS: 512x512 (2x2 Tiles of 256x256) Omnidirectional Octahedral Reflective Shadow Map (RSM) Baker ====
    // Deterministic 360-degree shadow depth + exact sub-voxel wooden fence slat/post geometry + stained-glass tint + RSM flux!
    private static final String RSM_BAKE_FRAG_SRC = """
            #version 330 core
            in vec2 vUv;
            out vec4 outRsmDepth;
            out vec4 outRsmFlux;

            uniform sampler3D uVoxelTex;
            uniform vec3 uVoxelOrigin, uVoxelSize;
            uniform int uLightCount;
            uniform vec4 uLightPos[24];
            uniform vec4 uLightCol[24];

            vec3 srgbToLin(vec3 c) {
                return pow(max(c, vec3(0.0)), vec3(2.2));
            }

            // Cigolle et al. Octahedral [0..1]^2 -> unit sphere direction (continuous, zero polar seams!)
            vec3 octDecode(vec2 uv) {
                vec2 f = uv * 2.0 - 1.0;
                vec3 n = vec3(f.x, f.y, 1.0 - abs(f.x) - abs(f.y));
                float t = clamp(-n.z, 0.0, 1.0);
                n.x += (n.x >= 0.0) ? -t : t;
                n.y += (n.y >= 0.0) ? -t : t;
                return normalize(n);
            }

            // Exact Minecraft wooden fence / iron bar sub-voxel hit test inside a 1x1x1 voxel [0..1]^3:
            //   - Center vertical post (4x4 px = +/-0.135 around 0.5)
            //   - Two horizontal rails at exact MC heights y in [0.375..0.5625] and [0.75..0.9375] (width +/-0.085)
            bool hitFenceSubVoxel(vec3 p) {
                float dx = abs(p.x - 0.5);
                float dz = abs(p.z - 0.5);
                if (dx < 0.135 && dz < 0.135) return true; // Vertical fence post
                bool inRailY = (p.y >= 0.37 && p.y <= 0.57) || (p.y >= 0.74 && p.y <= 0.94);
                if (inRailY && (dx < 0.085 || dz < 0.085)) return true; // Horizontal wooden fence slats!
                return false;
            }

            void main() {
                // 2x2 tile atlas (512x512 -> 256x256 per light!): tile 0=(0,0), 1=(1,0), 2=(0,1), 3=(1,1)
                int tx = (vUv.x >= 0.5) ? 1 : 0;
                int ty = (vUv.y >= 0.5) ? 1 : 0;
                int tileIdx = ty * 2 + tx;
                if (tileIdx >= uLightCount || uVoxelSize.x <= 1.0) {
                    outRsmDepth = vec4(1.0, 1.0, 1.0, 24.0);
                    outRsmFlux = vec4(0.0, 0.0, 0.0, 0.0);
                    return;
                }

                vec2 localUv = fract(vUv * 2.0);
                vec3 dir = octDecode(localUv);
                vec3 lCenter = uLightPos[tileIdx].xyz;
                float lum = uLightPos[tileIdx].w;
                vec3 lCol = srgbToLin(uLightCol[tileIdx].rgb);

                // Exact Amanatides & Woo 3D Voxel DDA starting directly at lCenter (t = 0.0)!
                // Properly records hitDist = tEnter on the very first adjacent sealing wall -> ZERO leak when light is boxed in!
                vec3 relStart = lCenter - uVoxelOrigin;
                ivec3 cell = ivec3(floor(relStart));
                ivec3 volMax = ivec3(uVoxelSize) - ivec3(1);
                ivec3 stepDir = ivec3(dir.x >= 0.0 ? 1 : -1, dir.y >= 0.0 ? 1 : -1, dir.z >= 0.0 ? 1 : -1);
                vec3 invD = vec3(
                    abs(dir.x) > 1e-5 ? abs(1.0 / dir.x) : 1e6,
                    abs(dir.y) > 1e-5 ? abs(1.0 / dir.y) : 1e6,
                    abs(dir.z) > 1e-5 ? abs(1.0 / dir.z) : 1e6
                );
                vec3 nextBound = vec3(
                    (dir.x >= 0.0) ? (float(cell.x + 1) - relStart.x) : (relStart.x - float(cell.x)),
                    (dir.y >= 0.0) ? (float(cell.y + 1) - relStart.y) : (relStart.y - float(cell.y)),
                    (dir.z >= 0.0) ? (float(cell.z + 1) - relStart.z) : (relStart.z - float(cell.z))
                );
                vec3 tMax = nextBound * invD;

                vec3 trans = vec3(1.0);
                float hitDist = 22.0;
                vec3 hitAlbedo = vec3(0.0);
                float hitValid = 0.0;

                for (int s = 0; s < 28; s++) {
                    // Advance out of current cell into next cell (tEnter = exact ray distance entering the new cell!)
                    float tEnter;
                    if (tMax.x < tMax.y && tMax.x < tMax.z) {
                        tEnter = tMax.x; tMax.x += invD.x; cell.x += stepDir.x;
                    } else if (tMax.y < tMax.z) {
                        tEnter = tMax.y; tMax.y += invD.y; cell.y += stepDir.y;
                    } else {
                        tEnter = tMax.z; tMax.z += invD.z; cell.z += stepDir.z;
                    }
                    if (tEnter >= 22.0) break;
                    if (cell.x < 0 || cell.y < 0 || cell.z < 0 || cell.x > volMax.x || cell.y > volMax.y || cell.z > volMax.z) break;

                    vec4 vox = texture(uVoxelTex, (vec3(cell) + vec3(0.5)) / uVoxelSize);
                    if (vox.a > 0.14 && vox.a < 0.36) {
                        // Solid opaque wall -> exact hit distance tEnter (0.50m if boxed in -> ZERO light leak!)
                        hitDist = tEnter;
                        hitAlbedo = clamp(srgbToLin(vox.rgb), vec3(0.05), vec3(0.92));
                        hitValid = 1.0;
                        break;
                    } else if (vox.a >= 0.36 && vox.a < 0.52) {
                        // Sub-voxel wooden fence / iron bars (alpha=112): test 5 sub-steps across this cell for crisp slat & post shadows!
                        float tExit = min(tMax.x, min(tMax.y, tMax.z));
                        bool fenceHit = false;
                        for (int k = 0; k < 5; k++) {
                            float tk = mix(tEnter, tExit, (float(k) + 0.5) / 5.0);
                            vec3 localP = (relStart + dir * tk) - vec3(cell);
                            if (hitFenceSubVoxel(localP)) {
                                hitDist = tk;
                                hitAlbedo = clamp(srgbToLin(vox.rgb), vec3(0.05), vec3(0.85));
                                hitValid = 1.0;
                                fenceHit = true;
                                break;
                            }
                        }
                        if (fenceHit) break;
                    } else if (vox.a >= 0.52 && vox.a < 0.80) {
                        // Colored stained glass -> exact optical dye transmission!
                        trans *= mix(vec3(0.05), srgbToLin(vox.rgb), 0.95);
                    }
                }

                outRsmDepth = vec4(trans, hitDist);
                float fluxAtten = (lum * hitValid) / (1.0 + hitDist * hitDist * 0.25);
                outRsmFlux = vec4(lCol * trans * hitAlbedo * fluxAtten, hitDist);
            }
            """;

    // ==== UNIFIED 4-MODE DETERMINISTIC ZERO-FLICKER REALISTIC LIGHTING ENGINE ====
    //   Mode 1: Radiance Cascades (3-Cascade deterministic angular GI, ZERO noise, ZERO flicker!)
    //   Mode 2: 3D Colored Light Propagation Field (Hardware GL_LINEAR 3D RGB flood-fill + stained-glass dye!)
    //   Mode 3: Reflective Shadow Map (Octahedral 3x3 PCF Soft Shadows + 1-Bounce VPL Indirect GI!)
    //   Mode 4: Cinema PBR Relighting (Cook-Torrance GGX Specular + Schlick Fresnel + Filmic Local Contrast!)
    private static final String RTGI_FRAG_SRC = """
            #version 330 core
            in vec2 vUv;
            out vec4 outRtgi;

            uniform sampler2D uColorTex;
            uniform sampler2D uDepthTex;
            uniform sampler3D uVoxelTex;
            uniform sampler3D uLightFieldTex;
            uniform sampler3D uClipmapTex;
            uniform sampler2D uRsmDepthTex;
            uniform sampler2D uRsmFluxTex;
            uniform vec2 uHalfTexel;
            uniform float uNear, uFar, uTanHalfH, uTanHalfV, uRsmTexel;
            uniform int uRtMode; // 1=Radiance Cascades, 2=3D Light Field, 3=RSM Shadow Map, 4=GGX Cinema PBR
            uniform vec3 uCamPos, uCamRight, uCamUp, uCamFwd;
            uniform vec3 uVoxelOrigin, uVoxelSize;
            uniform vec3 uClipOrigin, uClipWorldSize;
            uniform vec3 uSunDir, uSunColor;
            uniform float uSunVis;
            uniform int uLightCount;
            uniform vec4 uLightPos[24];
            uniform vec4 uLightCol[24];

            float linearizeDepth(float d) {
                float z = d * 2.0 - 1.0;
                return (2.0 * uNear * uFar) / max(0.0001, (uFar + uNear - z * (uFar - uNear)));
            }

            vec3 getViewPos(vec2 uv, float rawD) {
                float z = linearizeDepth(rawD);
                vec2 ndc = uv * 2.0 - 1.0;
                return vec3(ndc.x * uTanHalfH * z, ndc.y * uTanHalfV * z, -z);
            }

            vec3 srgbToLin(vec3 c) {
                return pow(max(c, vec3(0.0)), vec3(2.2));
            }

            // Cigolle et al. unit sphere direction -> Octahedral [0..1]^2 UV
            vec2 octEncode(vec3 n) {
                n /= (abs(n.x) + abs(n.y) + abs(n.z) + 1e-6);
                if (n.z < 0.0) {
                    vec2 sgn = vec2(n.x >= 0.0 ? 1.0 : -1.0, n.y >= 0.0 ? 1.0 : -1.0);
                    n.xy = (1.0 - abs(n.yx)) * sgn;
                }
                return n.xy * 0.5 + 0.5;
            }

            // Manual Sub-Pixel Bilinear Shadow Comparison PCF (turns blocky 256/512 texels into straight smooth edges!)
            vec4 sampleRsmBilinear(vec2 uv, vec2 tileMin, vec2 tileMax, float tileTexel, float dist, float bias) {
                vec2 tc = uv / tileTexel - 0.5;
                vec2 f = fract(tc);
                vec2 base = (floor(tc) + 0.5) * tileTexel;
                vec2 u00 = clamp(base, tileMin, tileMax);
                vec2 u10 = clamp(base + vec2(tileTexel, 0.0), tileMin, tileMax);
                vec2 u01 = clamp(base + vec2(0.0, tileTexel), tileMin, tileMax);
                vec2 u11 = clamp(base + vec2(tileTexel, tileTexel), tileMin, tileMax);

                vec4 s00 = texture(uRsmDepthTex, u00);
                vec4 s10 = texture(uRsmDepthTex, u10);
                vec4 s01 = texture(uRsmDepthTex, u01);
                vec4 s11 = texture(uRsmDepthTex, u11);

                float lo = dist - bias - 0.05;
                float hi = dist - bias + 0.03;
                float v00 = smoothstep(lo, hi, s00.a);
                float v10 = smoothstep(lo, hi, s10.a);
                float v01 = smoothstep(lo, hi, s01.a);
                float v11 = smoothstep(lo, hi, s11.a);

                float vis = mix(mix(v00, v10, f.x), mix(v01, v11, f.x), f.y);
                vec3 col = mix(mix(s00.rgb * v00, s10.rgb * v10, f.x), mix(s01.rgb * v01, s11.rgb * v11, f.x), f.y);
                return vec4(col, vis);
            }

            // Cook-Torrance GGX Microfacet Specular BRDF (100% analytical, ZERO flicker!)
            vec3 evalGgxSpecular(vec3 N, vec3 V, vec3 L, float rough, vec3 F0) {
                vec3 H = normalize(V + L);
                float NdotL = max(dot(N, L), 0.0);
                float NdotV = max(dot(N, V), 0.001);
                float NdotH = max(dot(N, H), 0.0);
                float HdotV = max(dot(H, V), 0.0);
                if (NdotL <= 0.0) return vec3(0.0);

                float a = rough * rough;
                float a2 = a * a;
                float dDen = (NdotH * NdotH * (a2 - 1.0) + 1.0);
                float D = a2 / max(1e-4, 3.14159265 * dDen * dDen);
                vec3 F = F0 + (vec3(1.0) - F0) * pow(1.0 - HdotV, 5.0);
                float k = (rough + 1.0) * (rough + 1.0) * 0.125;
                float gV = NdotV / (NdotV * (1.0 - k) + k);
                float gL = NdotL / (NdotL * (1.0 - k) + k);
                return (D * F * (gV * gL)) / max(0.004, 4.0 * NdotV * NdotL) * NdotL;
            }

            void main() {
                float rawC = texture(uDepthTex, vUv).r;
                if (rawC >= 0.99995 || rawC <= 0.00001) {
                    outRtgi = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }
                vec3 pC = getViewPos(vUv, rawC);
                float distC = -pC.z;
                if (distC > 150.0) {
                    outRtgi = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }

                // Telephoto-safe Edge-Aware 3D Face Normal Reconstruction:
                // At 105mm-200mm telephoto & 30m-100m distance, 24-bit depth ULP (~z^2) approaches 1-pixel world spacing (dx),
                // which would make cross(dx,dy) flicker wildly! Widening the tap stride + snapping near-axis faces to exact
                // Minecraft block normals (+/-X, +/-Y, +/-Z) eliminates telephoto distance flicker 100%!
                float nStep = clamp(1.0 + (distC * 0.008) / max(0.05, uTanHalfV), 1.0, 4.5);
                vec2 uvL = clamp(vUv - vec2(uHalfTexel.x * nStep, 0.0), 0.001, 0.999);
                vec2 uvR = clamp(vUv + vec2(uHalfTexel.x * nStep, 0.0), 0.001, 0.999);
                vec2 uvD = clamp(vUv - vec2(0.0, uHalfTexel.y * nStep), 0.001, 0.999);
                vec2 uvU = clamp(vUv + vec2(0.0, uHalfTexel.y * nStep), 0.001, 0.999);
                vec3 pL = getViewPos(uvL, texture(uDepthTex, uvL).r);
                vec3 pR = getViewPos(uvR, texture(uDepthTex, uvR).r);
                vec3 pD = getViewPos(uvD, texture(uDepthTex, uvD).r);
                vec3 pU = getViewPos(uvU, texture(uDepthTex, uvU).r);
                vec3 dx = (abs(pR.z - pC.z) < abs(pC.z - pL.z)) ? (pR - pC) : (pC - pL);
                vec3 dy = (abs(pU.z - pC.z) < abs(pC.z - pD.z)) ? (pU - pC) : (pC - pD);
                vec3 N = normalize(cross(dx, dy) + vec3(0.0, 0.0, 1e-5));
                vec3 V = normalize(-pC);
                if (dot(N, V) < 0.0) N = -N;

                vec3 wPos = uCamPos + uCamRight * pC.x + uCamUp * pC.y + uCamFwd * (-pC.z);
                vec3 wN = normalize(uCamRight * N.x + uCamUp * N.y + uCamFwd * (-N.z));
                // Stabilize world normal against 24-bit far-depth quantization jitter on axis-aligned MC blocks!
                vec3 aN = abs(wN);
                float maxAxis = max(aN.x, max(aN.y, aN.z));
                if (maxAxis > 0.78) {
                    vec3 snappedN = (aN.x >= aN.y && aN.x >= aN.z) ? vec3(sign(wN.x), 0.0, 0.0)
                                  : (aN.y >= aN.z)                 ? vec3(0.0, sign(wN.y), 0.0)
                                                                   : vec3(0.0, 0.0, sign(wN.z));
                    wN = normalize(mix(wN, snappedN, smoothstep(0.78, 0.92, maxAxis)));
                    N = normalize(vec3(dot(wN, uCamRight), dot(wN, uCamUp), -dot(wN, uCamFwd)));
                }
                vec3 wV = normalize(uCamPos - wPos);

                // Exact 1x1x1 cube AABB emitter check (eliminates the 0.92m circular dark halo on walls behind the froglight!)
                int maxL = min(uLightCount, 16);
                float minLightDist = 99.0;
                bool isOnEmitter = false;
                for (int k = 0; k < maxL; k++) {
                    vec3 blockCenter = floor(uLightPos[k].xyz) + vec3(0.5);
                    vec3 dL = abs(blockCenter - wPos);
                    minLightDist = min(minLightDist, length(uLightPos[k].xyz - wPos));
                    if (dL.x < 0.535 && dL.y < 0.535 && dL.z < 0.535) {
                        isOnEmitter = true;
                    }
                }
                if (!isOnEmitter && uVoxelSize.x > 1.0) {
                    vec3 selfRel = (wPos - wN * 0.14 - uVoxelOrigin) / uVoxelSize;
                    if (!any(lessThan(selfRel, vec3(0.005))) && !any(greaterThan(selfRel, vec3(0.995)))) {
                        if (texture(uVoxelTex, selfRel).a >= 0.80) isOnEmitter = true;
                    }
                }

                // Deterministic 8-direction Contact AO (FIXED angles, ZERO random jitter -> 100% flicker-free!)
                // Match falloff radius to the screen-clamped world reach so close-up AO ALWAYS fades smoothly to 0.0
                // at its outer boundary instead of creating a hard knife-cut halo around nearby fences/walls!
                float asp = uTanHalfH / max(1e-4, uTanHalfV);
                float aoRadW = clamp(1.6 + distC * 0.07, 1.6, 4.8);
                float viewSpanY = max(0.20, distC * uTanHalfV * 2.0);
                float effectiveAoRadW = min(aoRadW, 0.22 * viewSpanY);
                float aoRadY = clamp(effectiveAoRadW / viewSpanY, 0.015, 0.22);
                float aoAcc = 0.0;
                if (!isOnEmitter) {
                    for (int d = 0; d < 8; d++) {
                        float ang = (float(d) + 0.5) * (6.2831853 / 8.0);
                        vec2 dirUv = vec2(cos(ang) / max(0.5, asp), sin(ang)) * aoRadY;
                        float maxSinH = 0.14;
                        for (int s = 1; s <= 5; s++) {
                            float frac = float(s) / 5.0;
                            vec2 suv = vUv + dirUv * (frac * frac);
                            if (suv.x < 0.002 || suv.x > 0.998 || suv.y < 0.002 || suv.y > 0.998) break;
                            float sRaw = texture(uDepthTex, suv).r;
                            if (sRaw >= 0.99995 || sRaw <= 0.00001) continue;
                            vec3 diff = getViewPos(suv, sRaw) - pC;
                            float d2 = dot(diff, diff);
                            if (d2 < 0.001) continue;
                            float dist = sqrt(d2);
                            float nDotL = dot(N, diff / dist);
                            float rf = clamp(1.0 - dist / max(0.05, effectiveAoRadW * 1.02), 0.0, 1.0);
                            float screenFade = 1.0 - smoothstep(0.55, 1.0, frac * frac);
                            rf = rf * rf * screenFade;
                            if (nDotL > maxSinH && rf > 0.001) {
                                aoAcc += (nDotL - maxSinH) * rf;
                                maxSinH = mix(maxSinH, nDotL, rf);
                            }
                        }
                    }
                }
                float finalAo = isOnEmitter ? 1.0 : clamp(1.0 - aoAcc * (1.10 / 8.0), 0.16, 1.0);
                vec3 outLight = vec3(0.0);

                vec3 volRel = (uVoxelSize.x > 1.0) ? ((wPos - uVoxelOrigin) / uVoxelSize) : vec3(-1.0);
                vec3 edgeD = min(volRel, vec3(1.0) - volRel);
                float volFade = (uVoxelSize.x > 1.0) ? smoothstep(0.02, 0.18, min(edgeD.x, min(edgeD.y, edgeD.z))) : 0.0;

                // ============================================================================================
                // MODE 1: HORIZON-AWARE RADIANCE CASCADES (8-Dir IGN x 3 Cascades = 24 Taps, -33% GPU, Zero Bleed!)
                // ============================================================================================
                if (uRtMode == 1 && !isOnEmitter) {
                    // Deterministic spatial IGN rotation (zero uTime -> 100% flicker-free!) + per-ray horizon
                    // tracking from Near (0..2.2m) -> Mid (2.2..6.5m) -> Far (6.5..15m) so walls physically
                    // block distant cascades instead of bleeding light through geometry!
                    float rcIgn = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
                    float spanY = max(0.5, distC * uTanHalfV * 2.0);
                    float radY0 = clamp(1.35 / spanY, 0.016, 0.11);
                    float radY1 = clamp(4.20 / spanY, 0.036, 0.24);
                    float radY2 = clamp(10.5 / spanY, 0.065, 0.42);
                    vec3 rcAcc = vec3(0.0);

                    for (int d = 0; d < 8; d++) {
                        float ang = (float(d) + rcIgn) * (6.2831853 / 8.0);
                        vec2 rayDir = vec2(cos(ang) / max(0.5, asp), sin(ang));
                        float rayMaxSinH = 0.02;
                        float rayVis = 1.0;

                        for (int c = 0; c < 3; c++) {
                            float rY = (c == 0) ? radY0 : ((c == 1) ? radY1 : radY2);
                            vec2 suv = vUv + rayDir * rY;
                            if (suv.x < 0.003 || suv.x > 0.997 || suv.y < 0.003 || suv.y > 0.997) break;
                            float sRaw = texture(uDepthTex, suv).r;
                            if (sRaw >= 0.99995 || sRaw <= 0.00001) continue;

                            vec3 diff = getViewPos(suv, sRaw) - pC;
                            float dLen = length(diff);
                            if (dLen < 0.02) continue;
                            float sinH = dot(N, diff / dLen);
                            float maxDistC = (c == 0) ? 3.2 : ((c == 1) ? 8.5 : 18.0);
                            if (dLen > maxDistC) continue;

                            // Only radiance strictly above the ray's current horizon is unoccluded!
                            if (sinH > rayMaxSinH + 0.015) {
                                vec3 sLin = srgbToLin(texture(uColorTex, suv).rgb);
                                float luma = dot(sLin, vec3(0.2126, 0.7152, 0.0722));
                                float gate = smoothstep(0.20, 0.68, luma);
                                if (gate > 0.01) {
                                    float fallK = (c == 0) ? 0.22 : ((c == 1) ? 0.11 : 0.06);
                                    vec3 vivid = mix(vec3(luma), sLin, 1.48);
                                    rcAcc += vivid * (sinH * gate * rayVis / (1.0 + dLen * dLen * fallK));
                                }
                                // Raise horizon & attenuate ray transmittance behind solid foreground walls
                                rayMaxSinH = max(rayMaxSinH, sinH);
                                rayVis *= mix(1.0, 0.26, smoothstep(0.08, 0.55, sinH));
                                if (rayVis < 0.06) break;
                            }
                        }
                    }
                    outLight = (rcAcc / 8.0) * 2.15;

                    // Merge Order-1 directional 3D voxel light field so off-screen lights bounce cleanly too
                    if (volFade > 0.01) {
                        vec3 invVol = 1.0 / max(vec3(1.0), uVoxelSize);
                        vec3 pBase = (wPos + wN * 0.60 - uVoxelOrigin) * invVol;
                        vec3 cBase = srgbToLin(texture(uLightFieldTex, clamp(pBase, vec3(0.01), vec3(0.99))).rgb);
                        vec3 cFwd  = srgbToLin(texture(uLightFieldTex, clamp(pBase + wN * (0.85 * invVol), vec3(0.01), vec3(0.99))).rgb);
                        vec3 vRad  = max(vec3(0.0), cBase * 0.65 + cFwd * 0.35);
                        outLight += vRad * (volFade * 0.95);
                    }
                }

                // ============================================================================================
                // MODE 2: 3D COLORED VOXEL LPV (Order-1 SH Directional Gradient Reconstruction!)
                // ============================================================================================
                else if (uRtMode == 2 && !isOnEmitter && volFade > 0.01) {
                    // Reconstruct Order-1 Spherical Harmonics (Crytek LPV-style) directional irradiance
                    // via 6 symmetric voxel neighbors (zero extra 3D textures!) so light-facing faces glow
                    // vibrantly while back-facing sides stay naturally shaded and 3D!
                    vec3 invVol = 1.0 / max(vec3(1.0), uVoxelSize);
                    vec3 p0 = (wPos + wN * 0.55 - uVoxelOrigin) * invVol;
                    vec3 st = 0.85 * invVol;

                    vec3 c0  = srgbToLin(texture(uLightFieldTex, clamp(p0, vec3(0.01), vec3(0.99))).rgb);
                    vec3 cPX = srgbToLin(texture(uLightFieldTex, clamp(p0 + vec3( st.x, 0.0, 0.0), vec3(0.01), vec3(0.99))).rgb);
                    vec3 cNX = srgbToLin(texture(uLightFieldTex, clamp(p0 + vec3(-st.x, 0.0, 0.0), vec3(0.01), vec3(0.99))).rgb);
                    vec3 cPY = srgbToLin(texture(uLightFieldTex, clamp(p0 + vec3(0.0,  st.y, 0.0), vec3(0.01), vec3(0.99))).rgb);
                    vec3 cNY = srgbToLin(texture(uLightFieldTex, clamp(p0 + vec3(0.0, -st.y, 0.0), vec3(0.01), vec3(0.99))).rgb);
                    vec3 cPZ = srgbToLin(texture(uLightFieldTex, clamp(p0 + vec3(0.0, 0.0,  st.z), vec3(0.01), vec3(0.99))).rgb);
                    vec3 cNZ = srgbToLin(texture(uLightFieldTex, clamp(p0 + vec3(0.0, 0.0, -st.z), vec3(0.01), vec3(0.99))).rgb);

                    // Isotropic L0 band + per-channel 3D light gradient projected onto surface normal wN
                    vec3 L0 = (c0 * 2.0 + cPX + cNX + cPY + cNY + cPZ + cNZ) * 0.125;
                    vec3 gX = cPX - cNX;
                    vec3 gY = cPY - cNY;
                    vec3 gZ = cPZ - cNZ;
                    vec3 shIrr = max(vec3(0.0), L0 + (gX * wN.x + gY * wN.y + gZ * wN.z) * 0.65);

                    // Scalar luminance-gradient directional relief for crisp 3D block-face separation
                    const vec3 lW = vec3(0.2126, 0.7152, 0.0722);
                    vec3 lumaGrad = vec3(dot(gX, lW), dot(gY, lW), dot(gZ, lW));
                    float gradLen = length(lumaGrad);
                    float dirAlign = (gradLen > 1e-4) ? dot(wN, lumaGrad / gradLen) : 0.0;
                    float dirBoost = mix(0.72, 1.28, clamp(dirAlign * 0.5 + 0.5, 0.0, 1.0));
                    vec3 irr = shIrr * dirBoost;

                    // Boost stained-glass chromaticity cleanly while keeping neutral white lights balanced
                    float cMax = max(irr.r, max(irr.g, irr.b));
                    float cMin = min(irr.r, min(irr.g, irr.b));
                    float sat = (cMax - cMin) / max(1e-4, cMax);
                    outLight = irr * (mix(0.88, 2.70, sat) * volFade);

                    // Subtle dark-room shadow contrast where flood-fill is blocked by solid walls
                    float irrLuma = dot(irr, lW);
                    float nearLight = clamp(1.0 - (minLightDist / 14.0), 0.0, 1.0) * smoothstep(0.92, 1.85, minLightDist);
                    float blockedDarken = mix(1.0, 0.35, clamp((1.0 - irrLuma * 4.5) * nearLight * volFade, 0.0, 1.0));
                    finalAo = clamp(finalAo * blockedDarken, 0.12, 1.0);
                }

                // ============================================================================================
                // MODE 3: 512x512 OCTAHEDRAL REFLECTIVE SHADOW MAP (RSM) + 3x3 PCF SOFT SHADOWS + FENCE SLATS!
                // ============================================================================================
                else if (uRtMode == 3 && !isOnEmitter && volFade > 0.01 && uLightCount > 0) {
                    int rsmLights = min(uLightCount, 4);
                    float totalPot = 0.0;
                    float totalVis = 0.0;
                    float tileTexel = max(1.0 / 2048.0, uRsmTexel);

                    for (int k = 0; k < rsmLights; k++) {
                        vec3 lCenter = uLightPos[k].xyz;
                        float lum = uLightPos[k].w;
                        vec3 lCol = srgbToLin(uLightCol[k].rgb);
                        // Physical emitter radius: 0.46m for full 1x1x1 glowing cubes, 0.24m lanterns, 0.13m torches
                        float lightRadius = clamp(uLightCol[k].a, 0.12, 0.48);

                        // Tight contact shadow offset (4cm) -> zero Peter-Panning gap on fence slats & wall corners!
                        vec3 fromL = (wPos + wN * 0.04) - lCenter;
                        float dist = length(fromL);
                        if (dist > 18.0 || dist < 0.14) continue;

                        vec3 dirFromL = fromL / dist;
                        float rawNdl = dot(wN, -dirFromL);
                        // Physically, a wall flush/parallel with a recessed lamp (rawNdl <= 0.04) cannot cast or receive
                        // direct sharp shadows from that lamp -> smoothly gate both shadow darkening & direct wrap!
                        // This eliminates 100% of grazing-angle comb-teeth acne while keeping ultra-tight 4cm fence contact!
                        float shadowFaceWeight = smoothstep(0.04, 0.24, rawNdl);
                        float pot = (lum * smoothstep(17.0, 2.5, dist) * shadowFaceWeight) / (1.0 + dist * dist * 0.24);
                        totalPot += pot;

                        vec2 octUv = octEncode(dirFromL);
                        vec2 tileOrigin = vec2(float(k & 1) * 0.5, float((k >> 1) & 1) * 0.5);
                        vec2 tileMin = tileOrigin + vec2(tileTexel * 1.5);
                        vec2 tileMax = tileOrigin + vec2(0.5 - tileTexel * 1.5);
                        vec2 baseUv = clamp(tileOrigin + octUv * 0.5, tileMin, tileMax);

                        float rotAng = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) * 6.2831853;
                        float baseBias = 0.045 + dist * 0.010 + distC * 0.002;

                        // Stage 1: Compact Blocker Search (keeps crisp umbra cores while softly feathering distant penumbras!)
                        float searchUv = clamp(tileTexel * (2.2 + lightRadius * 4.0), tileTexel * 2.2, tileTexel * 5.2);
                        float blockerSum = 0.0;
                        float blockerCount = 0.0;
                        float cDepth = texture(uRsmDepthTex, baseUv).a;
                        if (cDepth < dist - baseBias) {
                            blockerSum += cDepth;
                            blockerCount += 1.0;
                        }
                        for (int b = 0; b < 8; b++) {
                            float br = sqrt((float(b) + 0.5) / 8.0) * searchUv;
                            float bAng = float(b) * 2.3999632 + rotAng;
                            vec2 buv = clamp(baseUv + vec2(cos(bAng), sin(bAng)) * br, tileMin, tileMax);
                            float bd = texture(uRsmDepthTex, buv).a;
                            if (bd < dist - baseBias) {
                                blockerSum += bd;
                                blockerCount += 1.0;
                            }
                        }

                        // Stage 2: Refined Architectural Micro-Penumbra (1.45 texels crisp contact -> up to 4.5 texels soft far edge)
                        // Preserves rich fence/window shadow silhouettes & deep umbra contrast while avoiding wall-corner leaks!
                        float penumbraAng = 0.0;
                        float flushWallSeal = 1.0;
                        if (blockerCount > 0.5) {
                            float avgBlocker = max(0.45, blockerSum / blockerCount);
                            float gap = max(0.0, dist - avgBlocker);
                            float openBlocker = smoothstep(0.62, 0.95, avgBlocker);
                            flushWallSeal = (cDepth < 0.78 && dist > 0.92) ? smoothstep(0.55, 0.85, cDepth) : 1.0;
                            penumbraAng = (lightRadius * 0.30) * (gap / max(0.25, avgBlocker * dist)) * openBlocker * flushWallSeal;
                        }
                        float diskRad = clamp(tileTexel * 1.45 + penumbraAng * 0.085, tileTexel * 1.45, tileTexel * 4.5);
                        float bias = baseBias + penumbraAng * 0.06;

                        // Stage 3: 16-Tap Rotated Golden-Angle Vogel Disk PCF (silky micro-feathered edge, zero stair-stepping!)
                        vec3 pcfTrans = vec3(0.0);
                        float pcfVis = 0.0;
                        for (int p = 0; p < 16; p++) {
                            float pr = sqrt((float(p) + 0.5) / 16.0) * diskRad;
                            float pAng = float(p) * 2.3999632 + rotAng;
                            vec2 suv = clamp(baseUv + vec2(cos(pAng), sin(pAng)) * pr, tileMin, tileMax);
                            vec4 bRes = sampleRsmBilinear(suv, tileMin, tileMax, tileTexel, dist, bias);
                            pcfTrans += bRes.rgb;
                            pcfVis += bRes.a;
                        }
                        pcfTrans /= 16.0;
                        pcfVis /= 16.0;
                        // Strictly prevent back-facing & flush-parallel walls from drawing grazing comb-teeth streaks
                        float frontFaceMask = smoothstep(0.02, 0.18, rawNdl);
                        pcfVis *= mix(flushWallSeal, 1.0, smoothstep(0.85, 1.0, pcfVis));
                        totalVis += pot * pcfVis;

                        // Crisp architectural N·L wrap (keeps strong contrast while blocking back-face & flush-wall bleed)
                        float wrap = clamp(0.24 / max(0.55, dist), 0.02, 0.20);
                        float ndl = clamp((rawNdl + wrap) / (1.0 + wrap), 0.0, 1.0) * frontFaceMask;
                        if (pcfVis > 0.005 && ndl > 0.01) {
                            vec3 emitCol = lCol * pcfTrans;
                            float cMax = max(emitCol.r, max(emitCol.g, emitCol.b));
                            float cMin = min(emitCol.r, min(emitCol.g, emitCol.b));
                            float sat = (cMax - cMin) / max(1e-4, cMax);
                            float wCol = mix(0.45, 2.45, sat);
                            float atten = (lum * 2.15 * wCol * smoothstep(18.0, 4.0, dist) * volFade) / (1.0 + dist * dist * 0.22);
                            outLight += emitCol * (ndl * atten);
                        }

                        // 1-Bounce Reflective Shadow Map (RSM) VPL Indirect Color Bleeding
                        // Strictly skip sealed-box rays (flux.a < 0.72) so boxed-in lights NEVER leak indirect glow!
                        vec3 rsmBounce = vec3(0.0);
                        float openTaps = 0.0;
                        for (int v = 0; v < 8; v++) {
                            float ang = float(v) * (6.2831853 / 8.0);
                            vec2 vUv2 = clamp(baseUv + vec2(cos(ang), sin(ang)) * (tileTexel * 14.0), tileMin, tileMax);
                            vec4 flux = texture(uRsmFluxTex, vUv2);
                            if (flux.a > 0.78) {
                                rsmBounce += flux.rgb;
                                openTaps += 1.0;
                            }
                        }
                        if (openTaps > 0.5 && pcfVis > 0.02) {
                            vec3 avgBounce = rsmBounce / 8.0;
                            float bMax = max(avgBounce.r, max(avgBounce.g, avgBounce.b));
                            float bMin = min(avgBounce.r, min(avgBounce.g, avgBounce.b));
                            float bSat = (bMax - bMin) / max(1e-4, bMax);
                            // Keep colored GI bounce rich while suppressing flat neutral gray stone wash on dark wood/grass
                            float bounceGain = mix(0.16, 0.52, bSat) * mix(0.35, 1.0, ndl);
                            outLight += avgBounce * (bounceGain * volFade / (1.0 + dist * 0.28));
                        }
                    }

                    if (totalPot > 0.04) {
                        float occ = clamp(1.0 - (totalVis / max(1e-4, totalPot)), 0.0, 1.0);
                        float nearSafe = smoothstep(0.54, 1.10, minLightDist);
                        float shadowDark = mix(1.0, 0.16, occ * clamp(totalPot * 2.0, 0.0, 1.0) * volFade * nearSafe);
                        finalAo = clamp(finalAo * shadowDark, 0.08, 1.0);
                    }
                }

                // Seamless L1 Coarse Clipmap fallback (128x64x128 @ 2x2x2 blocks) for far-field buildings beyond L0!
                if (uRtMode >= 1 && uRtMode <= 3 && !isOnEmitter && volFade < 0.99 && uClipWorldSize.x > 1.0) {
                    vec3 cRel = (wPos + wN * 1.4 - uClipOrigin) / uClipWorldSize;
                    if (!any(lessThan(cRel, vec3(0.02))) && !any(greaterThan(cRel, vec3(0.98)))) {
                        vec3 cEdge = min(cRel, vec3(1.0) - cRel);
                        float clipFade = smoothstep(0.02, 0.16, min(cEdge.x, min(cEdge.y, cEdge.z)));
                        vec4 cv = texture(uClipmapTex, cRel);
                        float farGlow = smoothstep(0.55, 0.95, cv.a) * (1.0 - volFade) * clipFade;
                        outLight += srgbToLin(cv.rgb) * (farGlow * 0.55);
                    }
                }

                float distFade = smoothstep(145.0, 75.0, distC);
                outRtgi = vec4(outLight * distFade, mix(1.0, finalAo, distFade));
            }
            """;

    // Trick 3: Depth-Preserving In-Plane Shadow Softening Polish (stops strictly at geometric depth edges,
    // melts residual low-res shadow stair-steps on flat walls/ceilings into silky filmic shadows!)
    private static final String RTGI_DENOISE_FRAG_SRC = """
            #version 330 core
            in vec2 vUv;
            out vec4 outDenoised;
            uniform sampler2D uRtgiSrc;
            uniform sampler2D uDepthTex;
            uniform vec2 uDirTexel;
            uniform float uNear, uFar, uSoftShadow;

            float linearizeDepth(float d) {
                float z = d * 2.0 - 1.0;
                return (2.0 * uNear * uFar) / max(0.0001, (uFar + uNear - z * (uFar - uNear)));
            }

            void main() {
                float rawC = texture(uDepthTex, vUv).r;
                vec4 cVal = texture(uRtgiSrc, vUv);
                if (rawC >= 0.99995 || rawC <= 0.00001) {
                    outDenoised = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }
                float zC = linearizeDepth(rawC);
                float zTol = max(0.06, zC * 0.045);
                float cLuma = dot(cVal.rgb, vec3(0.3, 0.59, 0.11));

                vec4 acc = vec4(0.0);
                float wSum = 0.0;
                if (uSoftShadow > 0.5) {
                    // Mode 3 (RSM): 5x5 depth-only stopping in-plane shadow softener (zero object-edge bleeding!)
                    for (int dy = -2; dy <= 2; dy++) {
                        for (int dx = -2; dx <= 2; dx++) {
                            vec2 suv = clamp(vUv + vec2(float(dx), float(dy)) * (uDirTexel * 1.15), 0.001, 0.999);
                            float sRaw = texture(uDepthTex, suv).r;
                            if (sRaw >= 0.99995 || sRaw <= 0.00001) continue;
                            float zS = linearizeDepth(sRaw);
                            float wDepth = exp(-abs(zS - zC) / zTol);
                            float wSpatial = exp(-0.22 * float(dx * dx + dy * dy));
                            float w = wSpatial * wDepth;
                            acc += texture(uRtgiSrc, suv) * w;
                            wSum += w;
                        }
                    }
                } else {
                    for (int dy = -1; dy <= 1; dy++) {
                        float wy = (dy == 0) ? 0.5 : 0.25;
                        for (int dx = -1; dx <= 1; dx++) {
                            float wx = (dx == 0) ? 0.5 : 0.25;
                            vec2 suv = clamp(vUv + vec2(float(dx), float(dy)) * uDirTexel, 0.001, 0.999);
                            float sRaw = texture(uDepthTex, suv).r;
                            if (sRaw >= 0.99995 || sRaw <= 0.00001) continue;
                            float zS = linearizeDepth(sRaw);
                            vec4 sVal = texture(uRtgiSrc, suv);
                            float sLuma = dot(sVal.rgb, vec3(0.3, 0.59, 0.11));
                            float wDepth = exp(-abs(zS - zC) / zTol);
                            float wEdge = exp(-abs(sVal.a - cVal.a) * 10.0 - abs(sLuma - cLuma) * 3.5);
                            float w = wx * wy * wDepth * wEdge;
                            acc += sVal * w;
                            wSum += w;
                        }
                    }
                }
                outDenoised = (wSum > 1e-4) ? (acc / wSum) : cVal;
            }
            """;

    // Pre-DoF Full-Res Linear RTGI Composite: applies shadows & colored GI to the crisp world BEFORE Bokeh DoF
    // so shadows are physically blurred by the 61-tap bokeh kernel with ZERO focus-plane stripes or near-field cutoffs!
    private static final String RTGI_APPLY_FRAG_SRC = """
            #version 330 core
            in vec2 vUv;
            out vec4 outLit;
            uniform sampler2D uColorTex;
            uniform sampler2D uDepthTex;
            uniform sampler2D uRtgiTex;
            uniform float uRtMode, uRtGiStrength, uRtAoStrength;

            vec3 srgbToLin(vec3 c) {
                return pow(max(c, vec3(0.0)), vec3(2.2));
            }
            vec3 linToSrgb(vec3 c) {
                return pow(max(c, vec3(0.0)), vec3(1.0 / 2.2));
            }

            void main() {
                vec3 srgb = texture(uColorTex, vUv).rgb;
                float rawDepth = texture(uDepthTex, vUv).r;
                if (rawDepth <= 0.00001 || rawDepth >= 0.99995 || uRtMode < 0.5) {
                    outLit = vec4(srgb, 1.0);
                    return;
                }
                vec3 litLin = srgbToLin(srgb);
                vec4 rt = texture(uRtgiTex, vUv);
                float ao = clamp(rt.a, 0.08, 1.0);
                vec3 rtLight = max(vec3(0.0), rt.rgb);

                float aoDarken = pow(ao, 0.92 + uRtAoStrength * 1.10);
                litLin *= mix(1.0, aoDarken, clamp(0.42 + uRtAoStrength * 0.52, 0.0, 0.94));

                vec3 compressedRt = rtLight / (vec3(1.0) + rtLight * 0.85);
                if (uRtMode > 3.5) {
                    // Mode 4 (Cinema SSR + Contact Shadows): energy-conserving reflection blend without washing out blacks!
                    float reflGain = clamp(uRtGiStrength * 1.15, 0.0, 1.35);
                    litLin = litLin * (1.0 - clamp(dot(compressedRt, vec3(0.25)) * reflGain * 0.45, 0.0, 0.42))
                           + compressedRt * reflGain;
                } else {
                    vec3 baseLin = srgbToLin(clamp(srgb, 0.0, 1.0));
                    float bLuma = dot(baseLin, vec3(0.2126, 0.7152, 0.0722));
                    vec3 vividAlbedo = clamp(mix(vec3(bLuma), baseLin, 1.18) * 1.15, vec3(0.0), vec3(0.92));
                    float baseLuma = dot(litLin, vec3(0.2126, 0.7152, 0.0722));
                    float rtChroma = max(compressedRt.r, max(compressedRt.g, compressedRt.b))
                                   - min(compressedRt.r, min(compressedRt.g, compressedRt.b));
                    float chromaWeight = clamp(rtChroma * 2.5, 0.0, 1.0);
                    vec3 surfaceAlbedo = vividAlbedo + vec3(0.018 * chromaWeight);
                    float headroom = mix(1.0 / (1.0 + baseLuma * 2.4), 1.0 / (1.0 + baseLuma * 0.55), chromaWeight);
                    litLin += compressedRt * surfaceAlbedo * (uRtGiStrength * 1.50 * headroom);
                }
                outLit = vec4(linToSrgb(litLin), 1.0);
            }
            """;

    // GL Programs
    private int afProg, prepProg, dilateProg, gatherProg, tentProg, compProg;
    private int lightExtractProg, mistBlurProg, starProg, flareProg;
    private int kawaseDownProg, kawaseUpProg, godRaysProg, godRaysSmoothProg;
    private int rsmBakeProg, rtgiProg, rtgiDenoiseProg, rtgiApplyProg;
    private int vaoId;
    private boolean glInitFailed;

    // 3D Voxel & Colored Light Propagation Volume for Modes 1-4 (ZERO temporal ghosting!)
    private final VoxelVolumeUpdater voxelVolume = new VoxelVolumeUpdater();

    // Textures & FBOs
    private int copyTexId;
    private int afProbeTex, afProbeFbo;
    private int histTex, histFbo;
    private int liveCompTex, liveCompFbo, liveCompW, liveCompH;
    private ByteBuffer liveCompBuf;
    private int sceneCocTex, nearCocTex, dilateHTex, dilateVTex;
    private int farGatherTex, nearGatherTex, farTentTex, nearTentTex;
    private int brightTex, mistHTex, mistTex, starTex, flareTex;
    private int bloom1Tex, bloom2Tex, bloomUp1Tex, godRayTex;
    private int rtgiRawTex, rtgiTmpTex, rtgiTex, litSceneTex;
    private int rsmDepthTex, rsmFluxTex, rsmRes = 512;
    private int prepFbo, dilateHFbo, dilateVFbo, gatherFbo, tentFbo;
    private int brightFbo, mistHFbo, mistFbo, starFbo, flareFbo;
    private int bloom1Fbo, bloom2Fbo, bloomUp1Fbo, godRayFbo;
    private int rtgiRawFbo, rtgiTmpFbo, rtgiFbo, litSceneFbo, rsmFbo;
    private int fullW, fullH, halfW, halfH, quarterW, quarterH, eighthW, eighthH, sixteenthW, sixteenthH;

    // Cached uniform locations
    private int afDepth, afPoint, afNear, afFar;
    private int pColor, pDepth, pFullTexel, pNear, pFar, pFocal, pAperture, pFocus, pDofMult, pTiltShift, pTiltFocusY;
    private int dNearCoc, dDirTexel, dRadius;
    private int gaSceneCoc, gaDilNear, gaHalfTexel, gaMaxRad, gaBokehShape;
    private int tFarIn, tNearIn, tHalfTexel;
    private int leColor, leFullTexel;
    private int mbSrc, mbDirTexel;
    private int stBright, stQuarterTexel, stAspect, stAperture;
    private int flBright, flQuarterTexel, flAspect;
    private int kdSrc, kdHalfPixel;
    private int kuLow, kuHigh, kuHalfPixel, kuLowW, kuHighW;
    private int grDepth, grBright, grVoxel, grSunPos, grQuarterTexel, grSunColor, grSunVis, grVolVis, grSunRayScale, grPtVolWeight, grSunDir;
    private int grNear, grFar, grTanHalfH, grTanHalfV, grCamPos, grCamRight, grCamUp, grCamFwd, grVoxOrigin, grVoxSize;
    private int grLightCount, grLightPos, grLightCol;
    private int grsRaw, grsDepth, grsSunPos, grsQuarterTexel, grsSunVis, grsNear, grsFar;
    private int rsmVoxel, rsmVoxOrigin, rsmVoxSize, rsmLightCount, rsmLightPos, rsmLightCol;
    private int rtColor, rtDepth, rtVoxel, rtLightField, rtClipmap, rtRsmDepth, rtRsmFlux, rtHalfTexel, rtNear, rtFar, rtTanHalfH, rtTanHalfV, rtRsmTexel, rtModeLoc;
    private int rtCamPos, rtCamRight, rtCamUp, rtCamFwd, rtVoxOrigin, rtVoxSize, rtClipOrigin, rtClipWorldSize, rtSunDir, rtSunColor, rtSunVis;
    private int rtLightCount, rtLightPos, rtLightCol;
    private int rtdSrc, rtdDepth, rtdDirTexel, rtdNear, rtdFar, rtdSoftShadow;
    private int rtaColor, rtaDepth, rtaRtgi, rtaMode, rtaGiStr, rtaAoStr;
    private int cColor, cDepth, cFarTex, cNearTex, cMistTex, cStarTex, cFlareTex, cGodRayTex, cRtgiTex;
    private int cRes, cNear, cFar, cFocal, cAperture, cFocus, cDofEn, cDofMult, cTiltShift, cTiltFocusY;
    private int cEv, cTemp, cSat, cCon, cPreset, cVig, cGrain, cTime, cFlash, cCa, cDistort;
    private int cBlackMist, cHalation, cSunstar, cLensFlare, cGodRays, cLensDirt;
    private int cRtEn, cRtGiStr, cRtAoStr;
    private int cIsoGain, cIsoNoise, cShowAssists, cShowZebra, cPeakingMode;
    private int cPreviewZoom, cPreviewRoll, cCropScale;

    // Real-time 32-bin Luminance Histogram & Exposure Meter (-2.5 .. +2.5 EV)
    private static final int HIST_W = 32, HIST_H = 24;
    private final ByteBuffer histReadBuf = BufferUtils.createByteBuffer(HIST_W * HIST_H * 3);
    private final float[] histBins = new float[32];
    private float histClipPct = 0.0f;
    private float liveMeterEv = 0.0f;
    private int histCooldown = 0;

    // Smooth USM Stepper-Motor AF
    private float smoothFocusDist = 12.0f;
    private float liveFocalMm = -1.0f;
    private long lastFocusUpdateMs = 0L;

    public void setLiveFocalMm(float focalMm) {
        this.liveFocalMm = focalMm;
    }
    private int gpuDepthSampleCooldown = 0;
    private float lastGpuCenterDist = -1.0f;
    private final FloatBuffer depthProbeBuf = BufferUtils.createFloatBuffer(1);

    // Long exposure & Multi-Frame Shader Denoise Burst
    private boolean longExpActive = false;
    private boolean denoiseBurstActive = false;
    private int denoiseTargetFrames = 1;
    private boolean pendingSaveRawDng = false;
    private float pendingCaptureScale = 1.0f;
    private long longExpStartMs = 0L;
    private long longExpDurationMs = 1000L;
    private long longExpLastSampleMs = 0L;
    private int longExpMode = 1;
    private int longExpFrames = 0;
    private int longExpCropX, longExpCropY, longExpCropW, longExpCropH;
    private float[] longExpAccumR, longExpAccumG, longExpAccumB;
    private float[] longExpPeakR, longExpPeakG, longExpPeakB;
    private PhotoMetadata pendingLongExpMeta;
    private OnCaptureComplete pendingLongExpCallback;

    // Precomputed IEC sRGB -> Linear LUT for fast linear-light multi-frame shader denoise!
    private static final float[] SRGB_TO_LIN_LUT = new float[256];
    static {
        for (int i = 0; i < 256; i++) {
            double s = i / 255.0;
            SRGB_TO_LIN_LUT[i] = (float) ((s <= 0.04045) ? (s / 12.92) : Math.pow((s + 0.055) / 1.055, 2.4));
        }
    }

    public interface OnCaptureComplete {
        void onCaptured(PhotoMetadata meta, byte[] jpegBytes, Path localHdPng);
    }

    public float getEffectiveSmoothFocusDist() { return smoothFocusDist; }
    public boolean isLongExposureActive() { return longExpActive; }
    public boolean isDenoiseActive() { return denoiseBurstActive; }
    public int getDenoiseCurrentFrames() { return longExpFrames; }
    public int getDenoiseTargetFrames() { return denoiseTargetFrames; }
    public float[] getHistogramBins() { return histBins; }
    public float getHistogramClipPct() { return histClipPct; }
    public float getLiveMeterEv() { return liveMeterEv; }

    public float getLongExposureProgress() {
        if (!longExpActive || longExpDurationMs <= 0) return 0f;
        return Math.min(1.0f, (System.currentTimeMillis() - longExpStartMs) / (float) longExpDurationMs);
    }

    public float getLongExposureElapsedSec() {
        if (!longExpActive) return 0f;
        return Math.max(0f, (System.currentTimeMillis() - longExpStartMs) / 1000.0f);
    }

    public float getLongExposureTargetSec() { return longExpDurationMs / 1000.0f; }

    public void cancelLongExposure() {
        longExpActive = false;
        denoiseBurstActive = false;
        denoiseTargetFrames = 1;
        longExpAccumR = longExpAccumG = longExpAccumB = null;
        longExpPeakR = longExpPeakG = longExpPeakB = null;
        pendingLongExpMeta = null;
        pendingLongExpCallback = null;
    }

    private int maskFbo = 0, maskTex = 0, maskW = 0, maskH = 0;

    /**
     * Captures the player's current normal world framebuffer into an offscreen GPU texture
     * so background remote/timer tripod captures NEVER flash the tripod POV onto the player's screen!
     */
    public boolean snapshotPlayerFramebuffer() {
        class_310 mc = class_310.method_1551();
        if (mc == null) return false;
        class_276 fb = mc.method_1522();
        if (fb == null || fb.field_1482 <= 0 || fb.field_1481 <= 0) return false;
        int w = fb.field_1482, h = fb.field_1481;
        if (maskFbo <= 0 || maskTex <= 0 || maskW != w || maskH != h) {
            if (maskTex > 0) GL11.glDeleteTextures(maskTex);
            if (maskFbo > 0) GL30.glDeleteFramebuffers(maskFbo);
            maskTex = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, maskTex);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
            maskFbo = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, maskFbo);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, maskTex, 0);
            maskW = w;
            maskH = h;
        }
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, fb.field_1476);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, maskFbo);
        GL30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        fb.method_1235(false);
        return true;
    }

    /**
     * Restores the saved player POV over the main framebuffer after capturing a remote/timer tripod frame.
     */
    public void restorePlayerFramebuffer() {
        if (maskFbo <= 0 || maskW <= 0 || maskH <= 0) return;
        class_310 mc = class_310.method_1551();
        if (mc == null) return;
        class_276 fb = mc.method_1522();
        if (fb == null || fb.field_1482 <= 0 || fb.field_1481 <= 0) return;
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, maskFbo);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, fb.field_1476);
        GL30.glBlitFramebuffer(0, 0, maskW, maskH, 0, 0, fb.field_1482, fb.field_1481, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        fb.method_1235(false);
    }

    public void destroyGl() {
        class_310 mc = class_310.method_1551();
        if (mc == null) return;
        Runnable clean = () -> {
            voxelVolume.destroyGl();
            int[] progs = {afProg, prepProg, dilateProg, gatherProg, tentProg, compProg,
                    lightExtractProg, mistBlurProg, starProg, flareProg, kawaseDownProg, kawaseUpProg,
                    godRaysProg, godRaysSmoothProg, rsmBakeProg, rtgiProg, rtgiDenoiseProg, rtgiApplyProg};
            for (int p : progs) if (p > 0) GL20.glDeleteProgram(p);
            afProg = prepProg = dilateProg = gatherProg = tentProg = compProg = 0;
            lightExtractProg = mistBlurProg = starProg = flareProg = kawaseDownProg = kawaseUpProg = 0;
            godRaysProg = godRaysSmoothProg = rsmBakeProg = rtgiProg = rtgiDenoiseProg = rtgiApplyProg = 0;
            if (vaoId > 0) { GL30.glDeleteVertexArrays(vaoId); vaoId = 0; }
            int[] texs = {copyTexId, afProbeTex, histTex, liveCompTex, sceneCocTex, nearCocTex, dilateHTex, dilateVTex,
                    farGatherTex, nearGatherTex, farTentTex, nearTentTex, brightTex, mistHTex, mistTex, starTex, flareTex,
                    bloom1Tex, bloom2Tex, bloomUp1Tex, godRayTex, rtgiRawTex, rtgiTmpTex, rtgiTex, litSceneTex,
                    rsmDepthTex, rsmFluxTex};
            for (int t : texs) if (t > 0) GL11.glDeleteTextures(t);
            copyTexId = afProbeTex = histTex = liveCompTex = sceneCocTex = nearCocTex = dilateHTex = dilateVTex = 0;
            farGatherTex = nearGatherTex = farTentTex = nearTentTex = brightTex = mistHTex = mistTex = starTex = flareTex = 0;
            bloom1Tex = bloom2Tex = bloomUp1Tex = godRayTex = rtgiRawTex = rtgiTmpTex = rtgiTex = litSceneTex = 0;
            rsmDepthTex = rsmFluxTex = 0;
            int[] fbos = {afProbeFbo, histFbo, liveCompFbo, prepFbo, dilateHFbo, dilateVFbo, gatherFbo, tentFbo,
                    brightFbo, mistHFbo, mistFbo, starFbo, flareFbo, bloom1Fbo, bloom2Fbo, bloomUp1Fbo, godRayFbo,
                    rtgiRawFbo, rtgiTmpFbo, rtgiFbo, litSceneFbo, rsmFbo};
            for (int f : fbos) if (f > 0) GL30.glDeleteFramebuffers(f);
            afProbeFbo = histFbo = liveCompFbo = prepFbo = dilateHFbo = dilateVFbo = gatherFbo = tentFbo = 0;
            brightFbo = mistHFbo = mistFbo = starFbo = flareFbo = bloom1Fbo = bloom2Fbo = bloomUp1Fbo = godRayFbo = 0;
            rtgiRawFbo = rtgiTmpFbo = rtgiFbo = litSceneFbo = rsmFbo = 0;
            if (maskTex > 0) { GL11.glDeleteTextures(maskTex); maskTex = 0; }
            if (maskFbo > 0) { GL30.glDeleteFramebuffers(maskFbo); maskFbo = 0; }
            maskW = maskH = 0;
            fullW = fullH = halfW = halfH = quarterW = quarterH = eighthW = eighthH = sixteenthW = sixteenthH = liveCompW = liveCompH = 0;
        };
        if (RenderSystem.isOnRenderThread()) clean.run();
        else mc.execute(clean);
    }

    private boolean ensureGlReady(int fbW, int fbH) {
        if (glInitFailed) return false;
        if (compProg == 0) {
            try {
                afProg = linkProgram(VERT_SRC, AF_PROBE_FRAG_SRC, new String[]{"outDist"});
                prepProg = linkProgram(VERT_SRC, PREP_FRAG_SRC, new String[]{"outSceneCoc", "outNearCoc"});
                dilateProg = linkProgram(VERT_SRC, DILATE_FRAG_SRC, new String[]{"outDilated"});
                gatherProg = linkProgram(VERT_SRC, GATHER_FRAG_SRC, new String[]{"outFar", "outNear"});
                tentProg = linkProgram(VERT_SRC, TENT_FRAG_SRC, new String[]{"outFarSmooth", "outNearSmooth"});
                lightExtractProg = linkProgram(VERT_SRC, LIGHT_EXTRACT_FRAG_SRC, new String[]{"outBright"});
                mistBlurProg = linkProgram(VERT_SRC, MIST_BLUR_FRAG_SRC, new String[]{"outBlur"});
                starProg = linkProgram(VERT_SRC, STAR_STREAK_FRAG_SRC, new String[]{"outStar"});
                flareProg = linkProgram(VERT_SRC, LENS_FLARE_FRAG_SRC, new String[]{"outFlare"});
                kawaseDownProg = linkProgram(VERT_SRC, KAWASE_DOWN_FRAG_SRC, new String[]{"outDown"});
                kawaseUpProg = linkProgram(VERT_SRC, KAWASE_UP_FRAG_SRC, new String[]{"outUp"});
                godRaysProg = linkProgram(VERT_SRC, GOD_RAYS_FRAG_SRC, new String[]{"outRays"});
                godRaysSmoothProg = linkProgram(VERT_SRC, GOD_RAYS_SMOOTH_FRAG_SRC, new String[]{"outSmoothRays"});
                rsmBakeProg = linkProgram(VERT_SRC, RSM_BAKE_FRAG_SRC, new String[]{"outRsmDepth", "outRsmFlux"});
                rtgiProg = linkProgram(VERT_SRC, RTGI_FRAG_SRC, new String[]{"outRtgi"});
                rtgiDenoiseProg = linkProgram(VERT_SRC, RTGI_DENOISE_FRAG_SRC, new String[]{"outDenoised"});
                rtgiApplyProg = linkProgram(VERT_SRC, RTGI_APPLY_FRAG_SRC, new String[]{"outLit"});
                compProg = linkProgram(VERT_SRC, COMPOSITE_FRAG_SRC, new String[]{"fragColor"});
                vaoId = GL30.glGenVertexArrays();

                afDepth = GL20.glGetUniformLocation(afProg, "uDepthTex");
                afPoint = GL20.glGetUniformLocation(afProg, "uAfPoint");
                afNear = GL20.glGetUniformLocation(afProg, "uNear");
                afFar = GL20.glGetUniformLocation(afProg, "uFar");

                pColor = GL20.glGetUniformLocation(prepProg, "uColorTex");
                pDepth = GL20.glGetUniformLocation(prepProg, "uDepthTex");
                pFullTexel = GL20.glGetUniformLocation(prepProg, "uFullTexel");
                pNear = GL20.glGetUniformLocation(prepProg, "uNear");
                pFar = GL20.glGetUniformLocation(prepProg, "uFar");
                pFocal = GL20.glGetUniformLocation(prepProg, "uFocalMm");
                pAperture = GL20.glGetUniformLocation(prepProg, "uAperture");
                pFocus = GL20.glGetUniformLocation(prepProg, "uFocusDist");
                pDofMult = GL20.glGetUniformLocation(prepProg, "uDofMult");
                pTiltShift = GL20.glGetUniformLocation(prepProg, "uTiltShift");
                pTiltFocusY = GL20.glGetUniformLocation(prepProg, "uTiltFocusY");

                dNearCoc = GL20.glGetUniformLocation(dilateProg, "uNearCocTex");
                dDirTexel = GL20.glGetUniformLocation(dilateProg, "uDirTexel");
                dRadius = GL20.glGetUniformLocation(dilateProg, "uRadius");

                gaSceneCoc = GL20.glGetUniformLocation(gatherProg, "uSceneCocTex");
                gaDilNear = GL20.glGetUniformLocation(gatherProg, "uDilatedNearTex");
                gaHalfTexel = GL20.glGetUniformLocation(gatherProg, "uHalfTexel");
                gaMaxRad = GL20.glGetUniformLocation(gatherProg, "uMaxRadiusHalfPx");
                gaBokehShape = GL20.glGetUniformLocation(gatherProg, "uBokehShape");

                tFarIn = GL20.glGetUniformLocation(tentProg, "uFarIn");
                tNearIn = GL20.glGetUniformLocation(tentProg, "uNearIn");
                tHalfTexel = GL20.glGetUniformLocation(tentProg, "uHalfTexel");

                leColor = GL20.glGetUniformLocation(lightExtractProg, "uColorTex");
                leFullTexel = GL20.glGetUniformLocation(lightExtractProg, "uFullTexel");
                mbSrc = GL20.glGetUniformLocation(mistBlurProg, "uSrcTex");
                mbDirTexel = GL20.glGetUniformLocation(mistBlurProg, "uDirTexel");
                stBright = GL20.glGetUniformLocation(starProg, "uBrightTex");
                stQuarterTexel = GL20.glGetUniformLocation(starProg, "uQuarterTexel");
                stAspect = GL20.glGetUniformLocation(starProg, "uAspect");
                stAperture = GL20.glGetUniformLocation(starProg, "uAperture");
                flBright = GL20.glGetUniformLocation(flareProg, "uBrightTex");
                flQuarterTexel = GL20.glGetUniformLocation(flareProg, "uQuarterTexel");
                flAspect = GL20.glGetUniformLocation(flareProg, "uAspect");
                kdSrc = GL20.glGetUniformLocation(kawaseDownProg, "uSrcTex");
                kdHalfPixel = GL20.glGetUniformLocation(kawaseDownProg, "uHalfPixel");
                kuLow = GL20.glGetUniformLocation(kawaseUpProg, "uLowTex");
                kuHigh = GL20.glGetUniformLocation(kawaseUpProg, "uHighTex");
                kuHalfPixel = GL20.glGetUniformLocation(kawaseUpProg, "uHalfPixel");
                kuLowW = GL20.glGetUniformLocation(kawaseUpProg, "uLowWeight");
                kuHighW = GL20.glGetUniformLocation(kawaseUpProg, "uHighWeight");
                grDepth = GL20.glGetUniformLocation(godRaysProg, "uDepthTex");
                grBright = GL20.glGetUniformLocation(godRaysProg, "uBrightTex");
                grVoxel = GL20.glGetUniformLocation(godRaysProg, "uVoxelTex");
                grSunPos = GL20.glGetUniformLocation(godRaysProg, "uSunPos");
                grQuarterTexel = GL20.glGetUniformLocation(godRaysProg, "uQuarterTexel");
                grSunColor = GL20.glGetUniformLocation(godRaysProg, "uSunColor");
                grSunVis = GL20.glGetUniformLocation(godRaysProg, "uSunVis");
                grVolVis = GL20.glGetUniformLocation(godRaysProg, "uVolVis");
                grSunRayScale = GL20.glGetUniformLocation(godRaysProg, "uSunRayScale");
                grPtVolWeight = GL20.glGetUniformLocation(godRaysProg, "uPtVolWeight");
                grSunDir = GL20.glGetUniformLocation(godRaysProg, "uSunDir");
                grNear = GL20.glGetUniformLocation(godRaysProg, "uNear");
                grFar = GL20.glGetUniformLocation(godRaysProg, "uFar");
                grTanHalfH = GL20.glGetUniformLocation(godRaysProg, "uTanHalfH");
                grTanHalfV = GL20.glGetUniformLocation(godRaysProg, "uTanHalfV");
                grCamPos = GL20.glGetUniformLocation(godRaysProg, "uCamPos");
                grCamRight = GL20.glGetUniformLocation(godRaysProg, "uCamRight");
                grCamUp = GL20.glGetUniformLocation(godRaysProg, "uCamUp");
                grCamFwd = GL20.glGetUniformLocation(godRaysProg, "uCamFwd");
                grVoxOrigin = GL20.glGetUniformLocation(godRaysProg, "uVoxelOrigin");
                grVoxSize = GL20.glGetUniformLocation(godRaysProg, "uVoxelSize");
                grLightCount = GL20.glGetUniformLocation(godRaysProg, "uLightCount");
                grLightPos = GL20.glGetUniformLocation(godRaysProg, "uLightPos");
                grLightCol = GL20.glGetUniformLocation(godRaysProg, "uLightCol");
                grsRaw = GL20.glGetUniformLocation(godRaysSmoothProg, "uRawRaysTex");
                grsDepth = GL20.glGetUniformLocation(godRaysSmoothProg, "uDepthTex");
                grsSunPos = GL20.glGetUniformLocation(godRaysSmoothProg, "uSunPos");
                grsQuarterTexel = GL20.glGetUniformLocation(godRaysSmoothProg, "uQuarterTexel");
                grsSunVis = GL20.glGetUniformLocation(godRaysSmoothProg, "uSunVis");
                grsNear = GL20.glGetUniformLocation(godRaysSmoothProg, "uNear");
                grsFar = GL20.glGetUniformLocation(godRaysSmoothProg, "uFar");

                rsmVoxel = GL20.glGetUniformLocation(rsmBakeProg, "uVoxelTex");
                rsmVoxOrigin = GL20.glGetUniformLocation(rsmBakeProg, "uVoxelOrigin");
                rsmVoxSize = GL20.glGetUniformLocation(rsmBakeProg, "uVoxelSize");
                rsmLightCount = GL20.glGetUniformLocation(rsmBakeProg, "uLightCount");
                rsmLightPos = GL20.glGetUniformLocation(rsmBakeProg, "uLightPos");
                rsmLightCol = GL20.glGetUniformLocation(rsmBakeProg, "uLightCol");

                rtColor = GL20.glGetUniformLocation(rtgiProg, "uColorTex");
                rtDepth = GL20.glGetUniformLocation(rtgiProg, "uDepthTex");
                rtVoxel = GL20.glGetUniformLocation(rtgiProg, "uVoxelTex");
                rtLightField = GL20.glGetUniformLocation(rtgiProg, "uLightFieldTex");
                rtClipmap = GL20.glGetUniformLocation(rtgiProg, "uClipmapTex");
                rtRsmDepth = GL20.glGetUniformLocation(rtgiProg, "uRsmDepthTex");
                rtRsmFlux = GL20.glGetUniformLocation(rtgiProg, "uRsmFluxTex");
                rtHalfTexel = GL20.glGetUniformLocation(rtgiProg, "uHalfTexel");
                rtNear = GL20.glGetUniformLocation(rtgiProg, "uNear");
                rtFar = GL20.glGetUniformLocation(rtgiProg, "uFar");
                rtTanHalfH = GL20.glGetUniformLocation(rtgiProg, "uTanHalfH");
                rtTanHalfV = GL20.glGetUniformLocation(rtgiProg, "uTanHalfV");
                rtRsmTexel = GL20.glGetUniformLocation(rtgiProg, "uRsmTexel");
                rtModeLoc = GL20.glGetUniformLocation(rtgiProg, "uRtMode");
                rtCamPos = GL20.glGetUniformLocation(rtgiProg, "uCamPos");
                rtCamRight = GL20.glGetUniformLocation(rtgiProg, "uCamRight");
                rtCamUp = GL20.glGetUniformLocation(rtgiProg, "uCamUp");
                rtCamFwd = GL20.glGetUniformLocation(rtgiProg, "uCamFwd");
                rtVoxOrigin = GL20.glGetUniformLocation(rtgiProg, "uVoxelOrigin");
                rtVoxSize = GL20.glGetUniformLocation(rtgiProg, "uVoxelSize");
                rtClipOrigin = GL20.glGetUniformLocation(rtgiProg, "uClipOrigin");
                rtClipWorldSize = GL20.glGetUniformLocation(rtgiProg, "uClipWorldSize");
                rtSunDir = GL20.glGetUniformLocation(rtgiProg, "uSunDir");
                rtSunColor = GL20.glGetUniformLocation(rtgiProg, "uSunColor");
                rtSunVis = GL20.glGetUniformLocation(rtgiProg, "uSunVis");
                rtLightCount = GL20.glGetUniformLocation(rtgiProg, "uLightCount");
                rtLightPos = GL20.glGetUniformLocation(rtgiProg, "uLightPos");
                rtLightCol = GL20.glGetUniformLocation(rtgiProg, "uLightCol");

                rtdSrc = GL20.glGetUniformLocation(rtgiDenoiseProg, "uRtgiSrc");
                rtdDepth = GL20.glGetUniformLocation(rtgiDenoiseProg, "uDepthTex");
                rtdDirTexel = GL20.glGetUniformLocation(rtgiDenoiseProg, "uDirTexel");
                rtdNear = GL20.glGetUniformLocation(rtgiDenoiseProg, "uNear");
                rtdFar = GL20.glGetUniformLocation(rtgiDenoiseProg, "uFar");
                rtdSoftShadow = GL20.glGetUniformLocation(rtgiDenoiseProg, "uSoftShadow");
                rtaColor = GL20.glGetUniformLocation(rtgiApplyProg, "uColorTex");
                rtaDepth = GL20.glGetUniformLocation(rtgiApplyProg, "uDepthTex");
                rtaRtgi = GL20.glGetUniformLocation(rtgiApplyProg, "uRtgiTex");
                rtaMode = GL20.glGetUniformLocation(rtgiApplyProg, "uRtMode");
                rtaGiStr = GL20.glGetUniformLocation(rtgiApplyProg, "uRtGiStrength");
                rtaAoStr = GL20.glGetUniformLocation(rtgiApplyProg, "uRtAoStrength");

                cColor = GL20.glGetUniformLocation(compProg, "uColorTex");
                cDepth = GL20.glGetUniformLocation(compProg, "uDepthTex");
                cFarTex = GL20.glGetUniformLocation(compProg, "uFarTex");
                cNearTex = GL20.glGetUniformLocation(compProg, "uNearTex");
                cMistTex = GL20.glGetUniformLocation(compProg, "uMistTex");
                cStarTex = GL20.glGetUniformLocation(compProg, "uStarTex");
                cFlareTex = GL20.glGetUniformLocation(compProg, "uFlareTex");
                cGodRayTex = GL20.glGetUniformLocation(compProg, "uGodRayTex");
                cRtgiTex = GL20.glGetUniformLocation(compProg, "uRtgiTex");
                cRes = GL20.glGetUniformLocation(compProg, "uResolution");
                cNear = GL20.glGetUniformLocation(compProg, "uNear");
                cFar = GL20.glGetUniformLocation(compProg, "uFar");
                cFocal = GL20.glGetUniformLocation(compProg, "uFocalMm");
                cAperture = GL20.glGetUniformLocation(compProg, "uAperture");
                cFocus = GL20.glGetUniformLocation(compProg, "uFocusDist");
                cDofEn = GL20.glGetUniformLocation(compProg, "uDofEnabled");
                cDofMult = GL20.glGetUniformLocation(compProg, "uDofMult");
                cTiltShift = GL20.glGetUniformLocation(compProg, "uTiltShift");
                cTiltFocusY = GL20.glGetUniformLocation(compProg, "uTiltFocusY");
                cEv = GL20.glGetUniformLocation(compProg, "uExposureEv");
                cTemp = GL20.glGetUniformLocation(compProg, "uColorTemp");
                cSat = GL20.glGetUniformLocation(compProg, "uSaturation");
                cCon = GL20.glGetUniformLocation(compProg, "uContrast");
                cPreset = GL20.glGetUniformLocation(compProg, "uPreset");
                cVig = GL20.glGetUniformLocation(compProg, "uVignette");
                cGrain = GL20.glGetUniformLocation(compProg, "uGrain");
                cTime = GL20.glGetUniformLocation(compProg, "uTime");
                cFlash = GL20.glGetUniformLocation(compProg, "uFlashBoost");
                cCa = GL20.glGetUniformLocation(compProg, "uChromaticAberration");
                cDistort = GL20.glGetUniformLocation(compProg, "uLensDistortion");
                cBlackMist = GL20.glGetUniformLocation(compProg, "uBlackMist");
                cHalation = GL20.glGetUniformLocation(compProg, "uHalation");
                cSunstar = GL20.glGetUniformLocation(compProg, "uSunstar");
                cLensFlare = GL20.glGetUniformLocation(compProg, "uLensFlare");
                cGodRays = GL20.glGetUniformLocation(compProg, "uGodRays");
                cLensDirt = GL20.glGetUniformLocation(compProg, "uLensDirt");
                cRtEn = GL20.glGetUniformLocation(compProg, "uRtEnabled");
                cRtGiStr = GL20.glGetUniformLocation(compProg, "uRtGiStrength");
                cRtAoStr = GL20.glGetUniformLocation(compProg, "uRtAoStrength");
                cIsoGain = GL20.glGetUniformLocation(compProg, "uIsoGain");
                cIsoNoise = GL20.glGetUniformLocation(compProg, "uIsoNoise");
                cShowAssists = GL20.glGetUniformLocation(compProg, "uShowAssists");
                cShowZebra = GL20.glGetUniformLocation(compProg, "uShowZebra");
                cPeakingMode = GL20.glGetUniformLocation(compProg, "uPeakingMode");
                cPreviewZoom = GL20.glGetUniformLocation(compProg, "uPreviewZoom");
                cPreviewRoll = GL20.glGetUniformLocation(compProg, "uPreviewRoll");
                cCropScale = GL20.glGetUniformLocation(compProg, "uCropScale");
            } catch (Throwable t) {
                System.err.println("[CnCamera] 5-Stage Cinematic DoF GLSL init failed: " + t.getMessage());
                t.printStackTrace();
                glInitFailed = true;
                return false;
            }
        }

        if (copyTexId == 0 || fullW != fbW || fullH != fbH) {
            int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            int prevFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
            fullW = fbW;
            fullH = fbH;
            halfW = Math.max(16, fbW / 2);
            halfH = Math.max(16, fbH / 2);
            quarterW = Math.max(16, fbW / 4);
            quarterH = Math.max(16, fbH / 4);
            eighthW = Math.max(8, fbW / 8);
            eighthH = Math.max(8, fbH / 8);
            sixteenthW = Math.max(4, fbW / 16);
            sixteenthH = Math.max(4, fbH / 16);

            copyTexId = allocTex(copyTexId, fullW, fullH, GL11.GL_RGBA8, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE);
            afProbeTex = allocTex(afProbeTex, 1, 1, GL30.GL_R32F, GL11.GL_RED, GL11.GL_FLOAT);
            histTex = allocTex(histTex, HIST_W, HIST_H, GL11.GL_RGB8, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE);
            sceneCocTex = allocTex(sceneCocTex, halfW, halfH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            nearCocTex = allocTex(nearCocTex, halfW, halfH, GL30.GL_R16F, GL11.GL_RED, GL11.GL_FLOAT);
            dilateHTex = allocTex(dilateHTex, halfW, halfH, GL30.GL_R16F, GL11.GL_RED, GL11.GL_FLOAT);
            dilateVTex = allocTex(dilateVTex, halfW, halfH, GL30.GL_R16F, GL11.GL_RED, GL11.GL_FLOAT);
            farGatherTex = allocTex(farGatherTex, halfW, halfH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            nearGatherTex = allocTex(nearGatherTex, halfW, halfH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            farTentTex = allocTex(farTentTex, halfW, halfH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            nearTentTex = allocTex(nearTentTex, halfW, halfH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            brightTex = allocTex(brightTex, quarterW, quarterH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            mistHTex = allocTex(mistHTex, quarterW, quarterH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            mistTex = allocTex(mistTex, quarterW, quarterH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            starTex = allocTex(starTex, quarterW, quarterH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            flareTex = allocTex(flareTex, quarterW, quarterH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            bloom1Tex = allocTex(bloom1Tex, eighthW, eighthH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            bloom2Tex = allocTex(bloom2Tex, sixteenthW, sixteenthH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            bloomUp1Tex = allocTex(bloomUp1Tex, eighthW, eighthH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            godRayTex = allocTex(godRayTex, quarterW, quarterH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            rtgiRawTex = allocTex(rtgiRawTex, halfW, halfH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            rtgiTmpTex = allocTex(rtgiTmpTex, halfW, halfH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            rtgiTex = allocTex(rtgiTex, halfW, halfH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            litSceneTex = allocTex(litSceneTex, fullW, fullH, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            rsmDepthTex = allocTex(rsmDepthTex, rsmRes, rsmRes, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
            rsmFluxTex = allocTex(rsmFluxTex, rsmRes, rsmRes, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);

            afProbeFbo = bindFboSingle(afProbeFbo, afProbeTex);
            histFbo = bindFboSingle(histFbo, histTex);
            prepFbo = bindFboMrt(prepFbo, sceneCocTex, nearCocTex);
            dilateHFbo = bindFboSingle(dilateHFbo, dilateHTex);
            dilateVFbo = bindFboSingle(dilateVFbo, dilateVTex);
            gatherFbo = bindFboMrt(gatherFbo, farGatherTex, nearGatherTex);
            tentFbo = bindFboMrt(tentFbo, farTentTex, nearTentTex);
            brightFbo = bindFboSingle(brightFbo, brightTex);
            mistHFbo = bindFboSingle(mistHFbo, mistHTex);
            mistFbo = bindFboSingle(mistFbo, mistTex);
            starFbo = bindFboSingle(starFbo, starTex);
            flareFbo = bindFboSingle(flareFbo, flareTex);
            bloom1Fbo = bindFboSingle(bloom1Fbo, bloom1Tex);
            bloom2Fbo = bindFboSingle(bloom2Fbo, bloom2Tex);
            bloomUp1Fbo = bindFboSingle(bloomUp1Fbo, bloomUp1Tex);
            godRayFbo = bindFboSingle(godRayFbo, godRayTex);
            rtgiRawFbo = bindFboSingle(rtgiRawFbo, rtgiRawTex);
            rtgiTmpFbo = bindFboSingle(rtgiTmpFbo, rtgiTmpTex);
            rtgiFbo = bindFboSingle(rtgiFbo, rtgiTex);
            litSceneFbo = bindFboSingle(litSceneFbo, litSceneTex);
            rsmFbo = bindFboMrt(rsmFbo, rsmDepthTex, rsmFluxTex);

            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, prevFbo);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
        }
        return true;
    }

    private static int allocTex(int existingId, int w, int h, int internalFmt, int fmt, int type) {
        int id = existingId > 0 ? existingId : GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internalFmt, w, h, 0, fmt, type, (ByteBuffer) null);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        return id;
    }

    private static int bindFboSingle(int existingFbo, int tex0) {
        int fbo = existingFbo > 0 ? existingFbo : GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, tex0, 0);
        GL20.glDrawBuffers(new int[]{GL30.GL_COLOR_ATTACHMENT0});
        return fbo;
    }

    private static int bindFboMrt(int existingFbo, int tex0, int tex1) {
        int fbo = existingFbo > 0 ? existingFbo : GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, tex0, 0);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT1, GL11.GL_TEXTURE_2D, tex1, 0);
        GL20.glDrawBuffers(new int[]{GL30.GL_COLOR_ATTACHMENT0, GL30.GL_COLOR_ATTACHMENT1});
        return fbo;
    }

    private static int linkProgram(String vSrc, String fSrc, String[] fragOutputs) {
        int vs = compileShader(GL20.GL_VERTEX_SHADER, vSrc);
        int fs = compileShader(GL20.GL_FRAGMENT_SHADER, fSrc);
        int prog = GL20.glCreateProgram();
        GL20.glAttachShader(prog, vs);
        GL20.glAttachShader(prog, fs);
        if (fragOutputs != null) {
            for (int i = 0; i < fragOutputs.length; i++) {
                GL30.glBindFragDataLocation(prog, i, fragOutputs[i]);
            }
        }
        GL20.glLinkProgram(prog);
        GL20.glDeleteShader(vs);
        GL20.glDeleteShader(fs);
        if (GL20.glGetProgrami(prog, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
            String log = GL20.glGetProgramInfoLog(prog);
            GL20.glDeleteProgram(prog);
            throw new IllegalStateException("GLSL link error: " + log);
        }
        return prog;
    }

    private static int compileShader(int type, String src) {
        int id = GL20.glCreateShader(type);
        GL20.glShaderSource(id, src);
        GL20.glCompileShader(id);
        if (GL20.glGetShaderi(id, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
            String log = GL20.glGetShaderInfoLog(id);
            GL20.glDeleteShader(id);
            throw new IllegalStateException("GLSL compile error: " + log);
        }
        return id;
    }

    private static float linearizeCpuDepth(float raw, float near, float far) {
        float z = raw * 2.0f - 1.0f;
        return (2.0f * near * far) / Math.max(0.0001f, (far + near - z * (far - near)));
    }

    public void applyLivePostProcess(CameraSettings settings, CamConfig cfg, float raycastFocusDist,
                                     float flashBoost, float eyeAfDistOverride, boolean includeViewfinderAssists) {
        applyLivePostProcess(settings, cfg, raycastFocusDist, flashBoost, eyeAfDistOverride,
                includeViewfinderAssists, null, 1.0f, 0.0f, null);
    }

    public void applyLivePostProcess(CameraSettings settings, CamConfig cfg, float raycastFocusDist,
                                     float flashBoost, float eyeAfDistOverride, boolean includeViewfinderAssists,
                                     int[] lcdViewport, float previewZoom, float previewRollRad) {
        applyLivePostProcess(settings, cfg, raycastFocusDist, flashBoost, eyeAfDistOverride,
                includeViewfinderAssists, lcdViewport, previewZoom, previewRollRad, null);
    }

    /**
     * When {@code lcdViewport} ({vx, vy, vw, vh} in bottom-up GL pixels) is non-null, renders the camera's
     * own optical zoom ({@code previewZoom}), roll ({@code previewRollRad}), Bokeh DoF, exposure and LUT
     * STRICTLY inside the camera's rear LCD rectangle, leaving the outer normal player gameplay view 100% untouched!
     * {@code sunParams} optional float[6] = {sunUvX, sunUvY, sunVisibility, sunR, sunG, sunB} for volumetric God Rays.
     */
    public void applyLivePostProcess(CameraSettings settings, CamConfig cfg, float raycastFocusDist,
                                     float flashBoost, float eyeAfDistOverride, boolean includeViewfinderAssists,
                                     int[] lcdViewport, float previewZoom, float previewRollRad, float[] sunParams) {
        applyLivePostProcess(settings, cfg, raycastFocusDist, flashBoost, eyeAfDistOverride,
                includeViewfinderAssists, lcdViewport, previewZoom, previewRollRad, sunParams, null);
    }

    /**
     * Full live camera post-process pipeline.
     * {@code rtCamBasis} optional float[13] = {camX, camY, camZ, rx, ry, rz, ux, uy, uz, fx, fy, fz, vFovDeg}
     * for Hybrid Lumen-Style Screen-Space + 3D Voxel DDA Ray-Traced Indirect GI & Contact Shadows.
     */
    public void applyLivePostProcess(CameraSettings settings, CamConfig cfg, float raycastFocusDist,
                                     float flashBoost, float eyeAfDistOverride, boolean includeViewfinderAssists,
                                     int[] lcdViewport, float previewZoom, float previewRollRad,
                                     float[] sunParams, float[] rtCamBasis) {
        if (!RenderSystem.isOnRenderThread()) return;
        class_310 mc = class_310.method_1551();
        if (mc == null) return;
        class_276 fb = mc.method_1522();
        if (fb == null) return;
        int w = fb.field_1482;
        int h = fb.field_1481;
        if (w <= 0 || h <= 0) return;
        if (!ensureGlReady(w, h)) return;

        int depthTexId = -1;
        if (cfg.irisDepthCompat) {
            depthTexId = IrisDepthBridge.getIrisDepthTextureId();
        }
        if (depthTexId <= 0) {
            depthTexId = fb.method_30278();
        }

        float near = 0.05f;
        float far = (mc.field_1773 != null) ? Math.max(128.0f, mc.field_1773.method_32796()) : 512.0f;

        // Save OpenGL state cleanly
        int prevDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int[] prevViewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, prevViewport);
        int prevProg = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int prevActiveTex = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int[] prevTex = new int[9];
        for (int i = 0; i < 9; i++) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + i);
            prevTex[i] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        }
        int prevTex3D = GL11.glGetInteger(GL12.GL_TEXTURE_BINDING_3D);
        boolean prevDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);

        int prevCompare = GL11.GL_NONE;
        try {
            // Copy current world+Iris rendered color into copyTexId first
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fb.field_1476);
            GL11.glViewport(0, 0, w, h);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, copyTexId);
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);

            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, Math.max(0, depthTexId));
            if (depthTexId > 0) {
                prevCompare = GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE);
                if (prevCompare != GL11.GL_NONE) {
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
                }
            }

            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDepthMask(false);
            GL30.glBindVertexArray(vaoId);

            // ==== STAGE 0: 1x1 5-Point Custom AF Depth Probe (or Direct Selfie Eye-AF Lock!) ====
            if (settings.autoFocus && eyeAfDistOverride > 0.15f) {
                lastGpuCenterDist = eyeAfDistOverride;
            } else if (settings.autoFocus && depthTexId > 0 && (++gpuDepthSampleCooldown >= 2 || lastGpuCenterDist < 0f)) {
                gpuDepthSampleCooldown = 0;
                // Convert top-down screen AF point (afPointX, afPointY) to OpenGL bottom-up UV inside active crop!
                int[] crop = computeCropRect(w, h, settings.getAspectRatio());
                float afUvX = (crop[0] + settings.afPointX * crop[2]) / Math.max(1.0f, w);
                float afUvY = (crop[1] + (1.0f - settings.afPointY) * crop[3]) / Math.max(1.0f, h);
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, afProbeFbo);
                GL11.glViewport(0, 0, 1, 1);
                GL20.glUseProgram(afProg);
                GL20.glUniform1i(afDepth, 1);
                GL20.glUniform2f(afPoint, afUvX, afUvY);
                GL20.glUniform1f(afNear, near);
                GL20.glUniform1f(afFar, far);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
                depthProbeBuf.clear();
                int pPackBuf = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
                int pRowLen = GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH);
                int pSkipRow = GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS);
                int pSkipPix = GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS);
                if (pPackBuf != 0) GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
                if (pRowLen != 0) GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
                if (pSkipRow != 0) GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
                if (pSkipPix != 0) GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
                GL11.glReadPixels(0, 0, 1, 1, GL11.GL_RED, GL11.GL_FLOAT, depthProbeBuf);
                if (pSkipPix != 0) GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, pSkipPix);
                if (pSkipRow != 0) GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, pSkipRow);
                if (pRowLen != 0) GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, pRowLen);
                if (pPackBuf != 0) GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pPackBuf);
                float probed = depthProbeBuf.get(0);
                if (probed >= 0.4f && probed <= far * 1.05f) {
                    lastGpuCenterDist = probed;
                }
            }

            // Smooth USM stepper-motor rack focus (uses exact GPU 5-point AF distance all the way to infinity!)
            float targetFocus;
            if (!settings.autoFocus) {
                targetFocus = settings.manualFocusDist;
            } else if (lastGpuCenterDist >= 0.4f) {
                targetFocus = lastGpuCenterDist;
            } else if (raycastFocusDist > 0.4f) {
                targetFocus = raycastFocusDist;
            } else {
                targetFocus = far; // Distant horizon / infinity focus!
            }
            long nowMs = System.currentTimeMillis();
            float dt = (lastFocusUpdateMs == 0L) ? 0.05f : Math.min(0.15f, Math.max(0.001f, (nowMs - lastFocusUpdateMs) / 1000.0f));
            lastFocusUpdateMs = nowMs;
            // Smooth in inverse-distance (diopter) space — matches real optical focus ring travel speed!
            float curInv = 1.0f / Math.max(0.45f, smoothFocusDist);
            float tgtInv = 1.0f / Math.max(0.45f, targetFocus);
            float speed = settings.autoFocus ? 10.0f : 24.0f;
            float nextInv = curInv + (tgtInv - curInv) * (1.0f - (float) Math.exp(-dt * speed));
            smoothFocusDist = Math.max(0.45f, Math.min(far, 1.0f / Math.max(1e-5f, nextInv)));

            float effFocalMm = (liveFocalMm >= 6.0f && liveFocalMm <= 200.0f) ? liveFocalMm : settings.focalLengthMm;

            // ==== STAGE 0.5 (PRE-DOF): 4-Mode Deterministic Zero-Flicker Realistic Lighting Engine ====
            // Runs BEFORE Bokeh DoF so all shadows & colored GI are baked into litSceneTex and physically blurred
            // by the 61-tap optical bokeh kernel -> ZERO focus-plane stripes or near-field shadow knife-cuts!
            boolean runRtgi = (settings.rtMode >= 1 && settings.rtMode <= 3) && depthTexId > 0
                    && (settings.rtGiStrength > 0.005f || settings.rtAoStrength > 0.005f)
                    && rtCamBasis != null && rtCamBasis.length >= 13;
            if (runRtgi) {
                int mode = settings.rtMode;
                int vIdx = Math.max(0, Math.min(CameraSettings.VOXEL_RANGE_XZ.length - 1, settings.voxelRangeIndex));
                int targetVoxXZ = CameraSettings.VOXEL_RANGE_XZ[vIdx];
                int targetVoxY = CameraSettings.VOXEL_RANGE_Y[vIdx];
                boolean needVoxel = (mc.field_1687 != null);
                boolean needLightField = needVoxel && (mode == 1 || mode == 2);
                if (needVoxel) {
                    float teleFactor = Math.max(0.0f, Math.min(1.0f, (effFocalMm - 60.0f) / 70.0f));
                    float focusTargetDist = Math.max(6.0f, Math.min(110.0f, smoothFocusDist));
                    float fwdPush = (targetVoxXZ * 0.16f) * (1.0f - teleFactor) + focusTargetDist * teleFactor;
                    double vcx = rtCamBasis[0] + rtCamBasis[9] * fwdPush;
                    double vcy = rtCamBasis[1] + rtCamBasis[10] * fwdPush;
                    double vcz = rtCamBasis[2] + rtCamBasis[11] * fwdPush;
                    voxelVolume.updateAroundCamera(mc.field_1687, vcx, vcy, vcz, needLightField, targetVoxXZ, targetVoxY);
                }
                boolean voxReady = needVoxel && voxelVolume.isReady();
                boolean lfReady = needLightField && voxelVolume.isLightFieldReady();
                boolean clipReady = needVoxel && voxelVolume.isClipmapReady();
                int lc = voxReady ? voxelVolume.getActiveLightCount() : 0;

                int rIdx = Math.max(0, Math.min(CameraSettings.RSM_RES_VALUES.length - 1, settings.rsmResIndex));
                int targetRsmRes = CameraSettings.RSM_RES_VALUES[rIdx];
                boolean rsmResChanged = (mode == 3 && targetRsmRes != rsmRes);
                if (rsmResChanged) {
                    rsmRes = targetRsmRes;
                    rsmDepthTex = allocTex(rsmDepthTex, rsmRes, rsmRes, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
                    rsmFluxTex = allocTex(rsmFluxTex, rsmRes, rsmRes, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT);
                    rsmFbo = bindFboMrt(rsmFbo, rsmDepthTex, rsmFluxTex);
                    voxelVolume.markRsmDirty();
                }
                if (mode == 3 && voxReady && lc > 0 && voxelVolume.consumeRsmDirty()) {
                    GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, rsmFbo);
                    GL11.glViewport(0, 0, rsmRes, rsmRes);
                    GL13.glActiveTexture(GL13.GL_TEXTURE0);
                    GL11.glBindTexture(GL12.GL_TEXTURE_3D, voxelVolume.getTexture3D());
                    GL20.glUseProgram(rsmBakeProg);
                    GL20.glUniform1i(rsmVoxel, 0);
                    GL20.glUniform3f(rsmVoxOrigin, voxelVolume.getOriginX(), voxelVolume.getOriginY(), voxelVolume.getOriginZ());
                    GL20.glUniform3f(rsmVoxSize, voxelVolume.getVolX(), voxelVolume.getVolY(), voxelVolume.getVolZ());
                    GL20.glUniform1i(rsmLightCount, lc);
                    GL20.glUniform4fv(rsmLightPos, voxelVolume.getPackedLightPos());
                    GL20.glUniform4fv(rsmLightCol, voxelVolume.getPackedLightCol());
                    GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
                }

                float vFovDeg = Math.max(5.0f, Math.min(135.0f, rtCamBasis[12]));
                float aspect = w / Math.max(1.0f, (float) h);
                float tanHalfV = (float) Math.tan(Math.toRadians(vFovDeg * 0.5));
                float tanHalfH = tanHalfV * aspect;

                float sdx = (sunParams != null && sunParams.length >= 10) ? sunParams[6] : 0.0f;
                float sdy = (sunParams != null && sunParams.length >= 10) ? sunParams[7] : 1.0f;
                float sdz = (sunParams != null && sunParams.length >= 10) ? sunParams[8] : 0.0f;
                float svis = (sunParams != null && sunParams.length >= 10) ? sunParams[9] : 0.0f;
                float sr = (sunParams != null && sunParams.length >= 6) ? sunParams[3] : 1.0f;
                float sg = (sunParams != null && sunParams.length >= 6) ? sunParams[4] : 0.92f;
                float sb = (sunParams != null && sunParams.length >= 6) ? sunParams[5] : 0.78f;

                GL11.glViewport(0, 0, halfW, halfH);

                // Pass L1: Main Deterministic Lighting Evaluation
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, rtgiRawFbo);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, copyTexId);
                GL13.glActiveTexture(GL13.GL_TEXTURE1);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexId);
                GL13.glActiveTexture(GL13.GL_TEXTURE2);
                GL11.glBindTexture(GL12.GL_TEXTURE_3D, voxReady ? voxelVolume.getTexture3D() : 0);
                GL13.glActiveTexture(GL13.GL_TEXTURE3);
                GL11.glBindTexture(GL12.GL_TEXTURE_3D, lfReady ? voxelVolume.getLightFieldTexture3D() : 0);
                GL13.glActiveTexture(GL13.GL_TEXTURE4);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, rsmDepthTex);
                GL13.glActiveTexture(GL13.GL_TEXTURE5);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, rsmFluxTex);
                GL13.glActiveTexture(GL13.GL_TEXTURE6);
                GL11.glBindTexture(GL12.GL_TEXTURE_3D, clipReady ? voxelVolume.getClipmapTexture3D() : 0);

                GL20.glUseProgram(rtgiProg);
                GL20.glUniform1i(rtColor, 0);
                GL20.glUniform1i(rtDepth, 1);
                GL20.glUniform1i(rtVoxel, 2);
                GL20.glUniform1i(rtLightField, 3);
                GL20.glUniform1i(rtRsmDepth, 4);
                GL20.glUniform1i(rtRsmFlux, 5);
                GL20.glUniform1i(rtClipmap, 6);
                GL20.glUniform2f(rtHalfTexel, 1.0f / halfW, 1.0f / halfH);
                GL20.glUniform1f(rtNear, near);
                GL20.glUniform1f(rtFar, far);
                GL20.glUniform1f(rtTanHalfH, tanHalfH);
                GL20.glUniform1f(rtTanHalfV, tanHalfV);
                GL20.glUniform1f(rtRsmTexel, 1.0f / Math.max(256, rsmRes));
                GL20.glUniform1i(rtModeLoc, mode);
                GL20.glUniform3f(rtCamPos, rtCamBasis[0], rtCamBasis[1], rtCamBasis[2]);
                GL20.glUniform3f(rtCamRight, rtCamBasis[3], rtCamBasis[4], rtCamBasis[5]);
                GL20.glUniform3f(rtCamUp, rtCamBasis[6], rtCamBasis[7], rtCamBasis[8]);
                GL20.glUniform3f(rtCamFwd, rtCamBasis[9], rtCamBasis[10], rtCamBasis[11]);
                GL20.glUniform3f(rtSunDir, sdx, sdy, sdz);
                GL20.glUniform3f(rtSunColor, sr, sg, sb);
                GL20.glUniform1f(rtSunVis, svis);
                if (voxReady) {
                    GL20.glUniform3f(rtVoxOrigin, voxelVolume.getOriginX(), voxelVolume.getOriginY(), voxelVolume.getOriginZ());
                    GL20.glUniform3f(rtVoxSize, voxelVolume.getVolX(), voxelVolume.getVolY(), voxelVolume.getVolZ());
                    GL20.glUniform1i(rtLightCount, lc);
                    if (lc > 0) {
                        GL20.glUniform4fv(rtLightPos, voxelVolume.getPackedLightPos());
                        GL20.glUniform4fv(rtLightCol, voxelVolume.getPackedLightCol());
                    }
                } else {
                    GL20.glUniform3f(rtVoxOrigin, 0.0f, 0.0f, 0.0f);
                    GL20.glUniform3f(rtVoxSize, 0.0f, 0.0f, 0.0f);
                    GL20.glUniform1i(rtLightCount, 0);
                }
                if (clipReady) {
                    GL20.glUniform3f(rtClipOrigin, voxelVolume.getClipOriginX(), voxelVolume.getClipOriginY(), voxelVolume.getClipOriginZ());
                    GL20.glUniform3f(rtClipWorldSize,
                            VoxelVolumeUpdater.CLIP_X * VoxelVolumeUpdater.CLIP_SCALE,
                            VoxelVolumeUpdater.CLIP_Y * VoxelVolumeUpdater.CLIP_SCALE,
                            VoxelVolumeUpdater.CLIP_Z * VoxelVolumeUpdater.CLIP_SCALE);
                } else {
                    GL20.glUniform3f(rtClipOrigin, 0.0f, 0.0f, 0.0f);
                    GL20.glUniform3f(rtClipWorldSize, 0.0f, 0.0f, 0.0f);
                }
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                // Pass L2: Edge-Stopping Bilateral Polish into rtgiFbo
                GL20.glUseProgram(rtgiDenoiseProg);
                GL20.glUniform1i(rtdSrc, 0);
                GL20.glUniform1i(rtdDepth, 1);
                GL20.glUniform1f(rtdNear, near);
                GL20.glUniform1f(rtdFar, far);
                GL20.glUniform1f(rtdSoftShadow, (mode == 3) ? 1.0f : 0.0f);
                GL13.glActiveTexture(GL13.GL_TEXTURE1);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexId);
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, rtgiFbo);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, rtgiRawTex);
                GL20.glUniform2f(rtdDirTexel, 1.0f / halfW, 1.0f / halfH);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                // Pass L3: Full-Res Pre-DoF Linear Composite into litSceneFbo (shadows baked BEFORE DoF!)
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, litSceneFbo);
                GL11.glViewport(0, 0, w, h);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, copyTexId);
                GL13.glActiveTexture(GL13.GL_TEXTURE1);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexId);
                GL13.glActiveTexture(GL13.GL_TEXTURE2);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, rtgiTex);
                GL20.glUseProgram(rtgiApplyProg);
                GL20.glUniform1i(rtaColor, 0);
                GL20.glUniform1i(rtaDepth, 1);
                GL20.glUniform1i(rtaRtgi, 2);
                GL20.glUniform1f(rtaMode, (float) mode);
                GL20.glUniform1f(rtaGiStr, settings.rtGiStrength);
                GL20.glUniform1f(rtaAoStr, settings.rtAoStrength);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
            }
            int activeSceneTex = runRtgi ? litSceneTex : copyTexId;

            boolean runTilt = settings.tiltShift > 0.004f;
            float tiltFocusY = 1.0f - settings.afPointY; // Bottom-up GL UV matching Touch-to-Focus AF point!
            boolean runDof = (cfg.liveDofPreview && depthTexId > 0 && cfg.dofStrengthMult > 0.01f) || runTilt;
            if (runDof) {
                float resScale = Math.max(0.75f, Math.min(2.0f, h / 720.0f));
                float maxHalfRadiusPx = 14.0f * resScale; // = 28px full-res cinema bokeh radius at f/0.95!
                int dilateRad = Math.max(4, Math.min(24, Math.round(maxHalfRadiusPx)));

                // ==== STAGE 1: Half-Res Karis Downsample + Signed CoC & Near/Far Split (+ Scheimpflug Tilt-Shift) ====
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, prepFbo);
                GL11.glViewport(0, 0, halfW, halfH);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, activeSceneTex);
                GL13.glActiveTexture(GL13.GL_TEXTURE1);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, Math.max(0, depthTexId));
                GL20.glUseProgram(prepProg);
                GL20.glUniform1i(pColor, 0);
                GL20.glUniform1i(pDepth, 1);
                GL20.glUniform2f(pFullTexel, 1.0f / w, 1.0f / h);
                GL20.glUniform1f(pNear, near);
                GL20.glUniform1f(pFar, far);
                GL20.glUniform1f(pFocal, effFocalMm);
                GL20.glUniform1f(pAperture, settings.apertureFStop);
                GL20.glUniform1f(pFocus, smoothFocusDist);
                GL20.glUniform1f(pDofMult, cfg.dofStrengthMult);
                GL20.glUniform1f(pTiltShift, settings.tiltShift);
                GL20.glUniform1f(pTiltFocusY, tiltFocusY);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                // ==== STAGE 2A & 2B: Separable Near-Field CoC Max-Dilation (H -> V) ====
                GL20.glUseProgram(dilateProg);
                GL20.glUniform1i(dNearCoc, 0);
                GL20.glUniform1i(dRadius, dilateRad);

                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, dilateHFbo);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, nearCocTex);
                GL20.glUniform2f(dDirTexel, 1.0f / halfW, 0.0f);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, dilateVFbo);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, dilateHTex);
                GL20.glUniform2f(dDirTexel, 0.0f, 1.0f / halfH);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                // ==== STAGE 3: Half-Res 61-Tap Multi-Shape Aperture Gather (Circular / Hex / Oct / Helios Swirly!) ====
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, gatherFbo);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, sceneCocTex);
                GL13.glActiveTexture(GL13.GL_TEXTURE1);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, dilateVTex);
                GL20.glUseProgram(gatherProg);
                GL20.glUniform1i(gaSceneCoc, 0);
                GL20.glUniform1i(gaDilNear, 1);
                GL20.glUniform2f(gaHalfTexel, 1.0f / halfW, 1.0f / halfH);
                GL20.glUniform1f(gaMaxRad, maxHalfRadiusPx);
                GL20.glUniform1i(gaBokehShape, settings.bokehShape);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                // ==== STAGE 4: Jimenez 3x3 Tent Post-Filter on Far + Near Bokeh Layers ====
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, tentFbo);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, farGatherTex);
                GL13.glActiveTexture(GL13.GL_TEXTURE1);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, nearGatherTex);
                GL20.glUseProgram(tentProg);
                GL20.glUniform1i(tFarIn, 0);
                GL20.glUniform1i(tNearIn, 1);
                GL20.glUniform2f(tHalfTexel, 1.0f / halfW, 1.0f / halfH);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
            }

            // ==== STAGE 4B: 3-Level Dual-Kawase Pyramid Bloom + God Rays (Sun + Indoor 3D Point-Light Shafts) + Sunstars + Lens Flare ====
            boolean runMist = (settings.blackMist > 0.004f) || (settings.halation > 0.004f) || (settings.lensDirt > 0.004f);
            boolean runStar = (settings.sunstar > 0.004f);
            boolean runFlare = (settings.lensFlare > 0.004f);
            // Keep God Rays purely 360° Sun/Moon Tyndall shafts (zero floating indoor point-light fog blobs!)
            boolean runPtVol = false;
            boolean runGodRays = (settings.godRays > 0.004f) && depthTexId > 0;
            if (runMist || runStar || runFlare || runGodRays) {
                GL11.glViewport(0, 0, quarterW, quarterH);
                float aspect = w / Math.max(1.0f, (float) h);

                // Pass L1: Soft quadratic knee highlight extraction into linear RGBA16F (1/4 res)
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, brightFbo);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, activeSceneTex);
                GL20.glUseProgram(lightExtractProg);
                GL20.glUniform1i(leColor, 0);
                GL20.glUniform2f(leFullTexel, 1.0f / w, 1.0f / h);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                // Pass L2: 3-Level Dual-Kawase Pyramid (1/4 -> 1/8 -> 1/16 -> 1/8 -> 1/4 silky multi-scale bloom!)
                if (runMist) {
                    GL20.glUseProgram(kawaseDownProg);
                    GL20.glUniform1i(kdSrc, 0);

                    // Down 1/4 -> 1/8
                    GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, bloom1Fbo);
                    GL11.glViewport(0, 0, eighthW, eighthH);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, brightTex);
                    GL20.glUniform2f(kdHalfPixel, 0.5f / quarterW, 0.5f / quarterH);
                    GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                    // Down 1/8 -> 1/16
                    GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, bloom2Fbo);
                    GL11.glViewport(0, 0, sixteenthW, sixteenthH);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, bloom1Tex);
                    GL20.glUniform2f(kdHalfPixel, 0.5f / eighthW, 0.5f / eighthH);
                    GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                    // Up 1/16 + 1/8 -> bloomUp1 (1/8)
                    GL20.glUseProgram(kawaseUpProg);
                    GL20.glUniform1i(kuLow, 0);
                    GL20.glUniform1i(kuHigh, 1);
                    GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, bloomUp1Fbo);
                    GL11.glViewport(0, 0, eighthW, eighthH);
                    GL13.glActiveTexture(GL13.GL_TEXTURE0);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, bloom2Tex);
                    GL13.glActiveTexture(GL13.GL_TEXTURE1);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, bloom1Tex);
                    GL20.glUniform2f(kuHalfPixel, 0.5f / sixteenthW, 0.5f / sixteenthH);
                    GL20.glUniform1f(kuLowW, 0.55f);
                    GL20.glUniform1f(kuHighW, 0.50f);
                    GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                    // Up 1/8 + 1/4 -> mistTex (1/4): combines wide haze + mid glow + crisp core!
                    GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, mistFbo);
                    GL11.glViewport(0, 0, quarterW, quarterH);
                    GL13.glActiveTexture(GL13.GL_TEXTURE0);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, bloomUp1Tex);
                    GL13.glActiveTexture(GL13.GL_TEXTURE1);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, brightTex);
                    GL20.glUniform2f(kuHalfPixel, 0.5f / eighthW, 0.5f / eighthH);
                    GL20.glUniform1f(kuLowW, 0.68f);
                    GL20.glUniform1f(kuHighW, 0.36f);
                    GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
                }

                GL11.glViewport(0, 0, quarterW, quarterH);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);

                // Pass L3: Kawase 8-point aperture-coupled spectral diffraction sunstars
                if (runStar) {
                    GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, starFbo);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, brightTex);
                    GL20.glUseProgram(starProg);
                    GL20.glUniform1i(stBright, 0);
                    GL20.glUniform2f(stQuarterTexel, 1.0f / quarterW, 1.0f / quarterH);
                    GL20.glUniform1f(stAspect, aspect);
                    GL20.glUniform1f(stAperture, settings.apertureFStop);
                    GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
                }

                // Pass L4: John Chapman multi-coated diagonal ghosting + chromatic halo + anamorphic streak
                if (runFlare) {
                    GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, flareFbo);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, brightTex);
                    GL20.glUseProgram(flareProg);
                    GL20.glUniform1i(flBright, 0);
                    GL20.glUniform2f(flQuarterTexel, 1.0f / quarterW, 1.0f / quarterH);
                    GL20.glUniform1f(flAspect, aspect);
                    GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
                }

                // Pass L5A + L5B: Hybrid 360-Degree Volumetric Tyndall God Rays (2D Forward + 3D Voxel Side/Back/Stained-Glass!)
                if (runGodRays) {
                    float sx = (sunParams != null && sunParams.length >= 6) ? sunParams[0] : 0.5f;
                    float sy = (sunParams != null && sunParams.length >= 6) ? sunParams[1] : 0.8f;
                    float sv = (sunParams != null && sunParams.length >= 6) ? sunParams[2] : 0.0f;
                    float sr = (sunParams != null && sunParams.length >= 6) ? sunParams[3] : 1.0f;
                    float sg = (sunParams != null && sunParams.length >= 6) ? sunParams[4] : 0.92f;
                    float sb = (sunParams != null && sunParams.length >= 6) ? sunParams[5] : 0.78f;
                    float sdx = (sunParams != null && sunParams.length >= 10) ? sunParams[6] : 0.0f;
                    float sdy = (sunParams != null && sunParams.length >= 10) ? sunParams[7] : 1.0f;
                    float sdz = (sunParams != null && sunParams.length >= 10) ? sunParams[8] : 0.0f;
                    float volVis = (sunParams != null && sunParams.length >= 10) ? sunParams[9] : 0.0f;

                    boolean useVol3d = (volVis > 0.005f && settings.godRays > 0.004f)
                            && mc.field_1687 != null && rtCamBasis != null && rtCamBasis.length >= 13;
                    // Only update voxel volume here if Stage 4C (Realistic Lighting) is OFF;
                    // otherwise Stage 4C owns the single unified voxelVolume update (eliminates 0m <-> 73m ping-pong flicker!).
                    if (useVol3d && settings.rtMode <= 0) {
                        int vIdxGr = Math.max(0, Math.min(CameraSettings.VOXEL_RANGE_XZ.length - 1, settings.voxelRangeIndex));
                        voxelVolume.updateAroundCamera(mc.field_1687, rtCamBasis[0], rtCamBasis[1], rtCamBasis[2],
                                false, CameraSettings.VOXEL_RANGE_XZ[vIdxGr], CameraSettings.VOXEL_RANGE_Y[vIdxGr]);
                    }
                    boolean volReady = useVol3d && voxelVolume.isReady();
                    float vFovDegGr = volReady ? Math.max(5.0f, Math.min(135.0f, rtCamBasis[12])) : 70.0f;
                    float tanHalfVGr = (float) Math.tan(Math.toRadians(vFovDegGr * 0.5));
                    float tanHalfHGr = tanHalfVGr * aspect;
                    float sunRayScale = settings.godRays * 0.88f;
                    float ptVolWeight = 0.0f;

                    // L5A: Hybrid 2D + 3D volumetric raymarch (Sun + Indoor Point-Light Shafts!) into mistHFbo
                    GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, mistHFbo);
                    GL13.glActiveTexture(GL13.GL_TEXTURE0);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexId);
                    GL13.glActiveTexture(GL13.GL_TEXTURE1);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, brightTex);
                    GL13.glActiveTexture(GL13.GL_TEXTURE2);
                    GL11.glBindTexture(GL12.GL_TEXTURE_3D, volReady ? voxelVolume.getTexture3D() : 0);
                    GL20.glUseProgram(godRaysProg);
                    GL20.glUniform1i(grDepth, 0);
                    GL20.glUniform1i(grBright, 1);
                    GL20.glUniform1i(grVoxel, 2);
                    GL20.glUniform2f(grSunPos, sx, sy);
                    GL20.glUniform2f(grQuarterTexel, 1.0f / quarterW, 1.0f / quarterH);
                    GL20.glUniform3f(grSunColor, sr, sg, sb);
                    GL20.glUniform1f(grSunVis, sv);
                    GL20.glUniform1f(grVolVis, volReady ? volVis : 0.0f);
                    GL20.glUniform1f(grSunRayScale, sunRayScale);
                    GL20.glUniform1f(grPtVolWeight, volReady ? ptVolWeight : 0.0f);
                    GL20.glUniform3f(grSunDir, sdx, sdy, sdz);
                    GL20.glUniform1f(grNear, near);
                    GL20.glUniform1f(grFar, far);
                    GL20.glUniform1f(grTanHalfH, tanHalfHGr);
                    GL20.glUniform1f(grTanHalfV, tanHalfVGr);
                    if (volReady) {
                        GL20.glUniform3f(grCamPos, rtCamBasis[0], rtCamBasis[1], rtCamBasis[2]);
                        GL20.glUniform3f(grCamRight, rtCamBasis[3], rtCamBasis[4], rtCamBasis[5]);
                        GL20.glUniform3f(grCamUp, rtCamBasis[6], rtCamBasis[7], rtCamBasis[8]);
                        GL20.glUniform3f(grCamFwd, rtCamBasis[9], rtCamBasis[10], rtCamBasis[11]);
                        GL20.glUniform3f(grVoxOrigin, voxelVolume.getOriginX(), voxelVolume.getOriginY(), voxelVolume.getOriginZ());
                        GL20.glUniform3f(grVoxSize, voxelVolume.getVolX(), voxelVolume.getVolY(), voxelVolume.getVolZ());
                        int lcGr = voxelVolume.getActiveLightCount();
                        GL20.glUniform1i(grLightCount, lcGr);
                        if (lcGr > 0) {
                            GL20.glUniform4fv(grLightPos, voxelVolume.getPackedLightPos());
                            GL20.glUniform4fv(grLightCol, voxelVolume.getPackedLightCol());
                        }
                    } else {
                        GL20.glUniform3f(grVoxSize, 0.0f, 0.0f, 0.0f);
                        GL20.glUniform1i(grLightCount, 0);
                    }
                    GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                    // L5B: Adaptive Radial Continuation (facing sun) + Depth-Aware 5x5 Volumetric Denoise (indoor point-light & 360°!)
                    GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, godRayFbo);
                    GL13.glActiveTexture(GL13.GL_TEXTURE0);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, mistHTex);
                    GL13.glActiveTexture(GL13.GL_TEXTURE1);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexId);
                    GL20.glUseProgram(godRaysSmoothProg);
                    GL20.glUniform1i(grsRaw, 0);
                    GL20.glUniform1i(grsDepth, 1);
                    GL20.glUniform2f(grsSunPos, sx, sy);
                    GL20.glUniform2f(grsQuarterTexel, 1.0f / quarterW, 1.0f / quarterH);
                    GL20.glUniform1f(grsSunVis, runPtVol ? (sv * settings.godRays * 0.45f) : sv);
                    GL20.glUniform1f(grsNear, near);
                    GL20.glUniform1f(grsFar, far);
                    GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
                }
            }

            // ==== STAGE 5: Full-Res 3-Layer Premultiplied Composite + Color Grading ====
            // When raising/lowering (lcdViewport != null), draw STRICTLY inside the camera's rear LCD viewport so
            // the normal player gameplay world outside the camera body stays 100% untouched at normal FOV!
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fb.field_1476);
            boolean inLcdPip = (lcdViewport != null && lcdViewport.length >= 4 && lcdViewport[2] > 0 && lcdViewport[3] > 0);
            float cropScaleX = 1.0f, cropScaleY = 1.0f;
            if (inLcdPip) {
                int[] fullCrop = computeCropRect(w, h, settings.getAspectRatio());
                cropScaleX = fullCrop[2] / Math.max(1.0f, (float) w);
                cropScaleY = fullCrop[3] / Math.max(1.0f, (float) h);
                GL11.glViewport(lcdViewport[0], lcdViewport[1], lcdViewport[2], lcdViewport[3]);
            } else {
                GL11.glViewport(0, 0, w, h);
            }
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, activeSceneTex);
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, Math.max(0, depthTexId));
            GL13.glActiveTexture(GL13.GL_TEXTURE2);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, farTentTex);
            GL13.glActiveTexture(GL13.GL_TEXTURE3);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, nearTentTex);
            GL13.glActiveTexture(GL13.GL_TEXTURE4);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, mistTex);
            GL13.glActiveTexture(GL13.GL_TEXTURE5);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, starTex);
            GL13.glActiveTexture(GL13.GL_TEXTURE6);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, flareTex);
            GL13.glActiveTexture(GL13.GL_TEXTURE7);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, godRayTex);
            GL13.glActiveTexture(GL13.GL_TEXTURE8);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, rtgiTex);

            GL20.glUseProgram(compProg);
            GL20.glUniform1i(cColor, 0);
            GL20.glUniform1i(cDepth, 1);
            GL20.glUniform1i(cFarTex, 2);
            GL20.glUniform1i(cNearTex, 3);
            GL20.glUniform1i(cMistTex, 4);
            GL20.glUniform1i(cStarTex, 5);
            GL20.glUniform1i(cFlareTex, 6);
            GL20.glUniform1i(cGodRayTex, 7);
            GL20.glUniform1i(cRtgiTex, 8);
            GL20.glUniform2f(cRes, (float) w, (float) h);
            GL20.glUniform1f(cNear, near);
            GL20.glUniform1f(cFar, far);
            GL20.glUniform1f(cFocal, effFocalMm);
            GL20.glUniform1f(cAperture, settings.apertureFStop);
            GL20.glUniform1f(cFocus, smoothFocusDist);
            GL20.glUniform1f(cDofEn, runDof ? 1.0f : 0.0f);
            GL20.glUniform1f(cDofMult, cfg.dofStrengthMult);
            GL20.glUniform1f(cTiltShift, settings.tiltShift);
            GL20.glUniform1f(cTiltFocusY, tiltFocusY);
            GL20.glUniform1f(cEv, settings.computeEffectiveExposureEv());
            GL20.glUniform1f(cTemp, settings.colorTemp);
            GL20.glUniform1f(cSat, settings.saturation);
            GL20.glUniform1f(cCon, settings.contrast);
            GL20.glUniform1i(cPreset, settings.colorPreset);
            GL20.glUniform1f(cVig, settings.vignette);
            GL20.glUniform1f(cGrain, settings.filmGrain);
            GL20.glUniform1f(cTime, (nowMs % 100000L) / 1000.0f);
            GL20.glUniform1f(cFlash, Math.max(0.0f, Math.min(1.0f, flashBoost)));
            GL20.glUniform1f(cCa, settings.chromaticAberration);
            GL20.glUniform1f(cDistort, settings.lensDistortion);
            GL20.glUniform1f(cBlackMist, settings.blackMist);
            GL20.glUniform1f(cHalation, settings.halation);
            GL20.glUniform1f(cSunstar, settings.sunstar);
            GL20.glUniform1f(cLensFlare, settings.lensFlare);
            GL20.glUniform1f(cGodRays, runGodRays ? 1.0f : 0.0f);
            GL20.glUniform1f(cLensDirt, settings.lensDirt);
            GL20.glUniform1f(cRtEn, 0.0f); // Already baked pre-DoF into litSceneTex for 100% optical bokeh accuracy!
            GL20.glUniform1f(cRtGiStr, settings.rtGiStrength);
            GL20.glUniform1f(cRtAoStr, settings.rtAoStrength);
            // High-ISO shadow-weighted CMOS readout noise (brightness gain is handled cleanly in linear exposure triangle!)
            float isoStops = (float) (Math.log(Math.max(100, settings.getIsoValue()) / 100.0) / Math.log(2.0));
            float isoNoise = Math.max(0.0f, (isoStops - 1.5f) / 6.5f); // Clean at ISO 100-200, authentic texture at 800-25600
            GL20.glUniform1f(cIsoGain, 0.0f);
            GL20.glUniform1f(cIsoNoise, isoNoise);
            GL20.glUniform1f(cShowAssists, (includeViewfinderAssists && !inLcdPip) ? 1.0f : 0.0f);
            GL20.glUniform1f(cShowZebra, settings.showZebra ? 1.0f : 0.0f);
            GL20.glUniform1i(cPeakingMode, settings.focusPeakingMode);
            GL20.glUniform1f(cPreviewZoom, inLcdPip ? Math.max(1.0f, previewZoom) : 1.0f);
            GL20.glUniform1f(cPreviewRoll, inLcdPip ? previewRollRad : 0.0f);
            GL20.glUniform2f(cCropScale, cropScaleX, cropScaleY);
            GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
            if (inLcdPip) {
                GL11.glViewport(0, 0, w, h);
            }

            // ==== STAGE 6 (15 Hz Live Histogram + Center-Weighted Light Meter): Blit crop to 32x24 FBO (< 0.03ms!) ====
            if (!inLcdPip && (settings.showHistogram || settings.showParamBar) && histFbo > 0 && --histCooldown <= 0) {
                histCooldown = 4;
                int[] crop = computeCropRect(w, h, settings.getAspectRatio());
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, fb.field_1476);
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, histFbo);
                GL30.glBlitFramebuffer(
                        crop[0], crop[1], crop[0] + crop[2], crop[1] + crop[3],
                        0, 0, HIST_W, HIST_H,
                        GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR
                );
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, histFbo);
                int prevPack = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
                int prevPackRow = GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH);
                int prevPackSkipR = GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS);
                int prevPackSkipP = GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS);
                int prevPackBuf = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
                if (prevPackBuf != 0) GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
                GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
                GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
                GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
                GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
                histReadBuf.rewind();
                GL11.glReadPixels(0, 0, HIST_W, HIST_H, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, histReadBuf);
                GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, prevPack);
                GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, prevPackRow);
                GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, prevPackSkipR);
                GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, prevPackSkipP);
                if (prevPackBuf != 0) GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prevPackBuf);

                int[] counts = new int[32];
                int clipped = 0;
                int total = HIST_W * HIST_H;
                double wLumaSum = 0.0;
                double wSum = 0.0;
                for (int py = 0; py < HIST_H; py++) {
                    double dy = (py + 0.5) / HIST_H - 0.5;
                    for (int px = 0; px < HIST_W; px++) {
                        double dx = (px + 0.5) / HIST_W - 0.5;
                        int i = py * HIST_W + px;
                        int off = i * 3;
                        int r = histReadBuf.get(off) & 0xFF;
                        int g = histReadBuf.get(off + 1) & 0xFF;
                        int b = histReadBuf.get(off + 2) & 0xFF;
                        float luma = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255.0f;
                        int bin = Math.max(0, Math.min(31, (int) (luma * 31.99f)));
                        counts[bin]++;
                        if (r >= 251 || g >= 251 || b >= 251) clipped++;
                        // Center-weighted metering kernel
                        double wt = Math.exp(-(dx * dx + dy * dy) * 3.5);
                        wLumaSum += luma * wt;
                        wSum += wt;
                    }
                }
                int maxC = 1;
                for (int c : counts) if (c > maxC) maxC = c;
                for (int i = 0; i < 32; i++) {
                    float target = counts[i] / (float) maxC;
                    histBins[i] += (target - histBins[i]) * 0.45f;
                }
                histClipPct = clipped / (float) total;
                double avgLuma = Math.max(0.02, wLumaSum / Math.max(1e-4, wSum));
                float targetEv = (float) Math.max(-2.5, Math.min(2.5, Math.log(avgLuma / 0.42) / Math.log(2.0)));
                liveMeterEv += (targetEv - liveMeterEv) * 0.35f;
            }
        } finally {
            GL11.glDepthMask(true);
            GL30.glBindVertexArray(prevVao);
            GL20.glUseProgram(prevProg);
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            if (depthTexId > 0 && prevCompare != GL11.GL_NONE) {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexId);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, prevCompare);
            }
            GL13.glActiveTexture(GL13.GL_TEXTURE2);
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, prevTex3D);
            for (int i = 8; i >= 0; i--) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + i);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex[i]);
            }
            GL13.glActiveTexture(prevActiveTex);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
            GL11.glViewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3]);
            if (prevDepth) GL11.glEnable(GL11.GL_DEPTH_TEST); else GL11.glDisable(GL11.GL_DEPTH_TEST);
            if (prevBlend) GL11.glEnable(GL11.GL_BLEND); else GL11.glDisable(GL11.GL_BLEND);
            if (prevCull) GL11.glEnable(GL11.GL_CULL_FACE); else GL11.glDisable(GL11.GL_CULL_FACE);
        }
    }

    public static int[] computeCropRect(int fbW, int fbH, float targetAspect) {
        float curAspect = (float) fbW / Math.max(1.0f, fbH);
        int cropW = fbW;
        int cropH = fbH;
        if (curAspect > targetAspect) {
            cropW = Math.max(16, Math.round(fbH * targetAspect));
        } else {
            cropH = Math.max(16, Math.round(fbW / targetAspect));
        }
        int cropX = Math.max(0, (fbW - cropW) / 2);
        int cropY = Math.max(0, (fbH - cropH) / 2);
        return new int[]{cropX, cropY, cropW, cropH};
    }

    public void captureInstantFrame(CameraSettings settings, CamConfig cfg, PhotoStorageManager storage, PhotoMetadata meta, OnCaptureComplete cb) {
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.method_1522() == null) return;
        class_276 fb = mc.method_1522();
        int[] crop = computeCropRect(fb.field_1482, fb.field_1481, settings.getAspectRatio());
        ByteBuffer raw = readFramebufferRegionRgb(crop[0], crop[1], crop[2], crop[3]);
        dispatchAsyncEncode(raw, crop[2], crop[3], settings.saveRawDng, settings.getCaptureScale(), cfg, storage, meta, cb);
    }

    /**
     * Multi-frame linear-light still denoising for shaderpacks (Rethinking Voxels / Photon / TAA / Volumetric Clouds).
     * Accumulates N consecutive frames in linear light to eliminate shadow noise & fireflies, and preserves true >8-bit
     * tonal precision when exporting 16-bit LinearRaw DNG!
     */
    public void beginDenoiseCapture(CameraSettings settings, CamConfig cfg, PhotoMetadata meta, int targetFrames, OnCaptureComplete cb) {
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.method_1522() == null) return;
        class_276 fb = mc.method_1522();
        int[] crop = computeCropRect(fb.field_1482, fb.field_1481, settings.getAspectRatio());
        this.longExpCropX = crop[0];
        this.longExpCropY = crop[1];
        this.longExpCropW = crop[2];
        this.longExpCropH = crop[3];
        int pixels = crop[2] * crop[3];
        this.longExpAccumR = new float[pixels];
        this.longExpAccumG = new float[pixels];
        this.longExpAccumB = new float[pixels];
        this.longExpPeakR = this.longExpPeakG = this.longExpPeakB = null;
        this.longExpFrames = 0;
        this.denoiseTargetFrames = Math.max(2, Math.min(64, targetFrames));
        this.pendingSaveRawDng = settings.saveRawDng;
        this.pendingCaptureScale = settings.getCaptureScale();
        this.pendingLongExpMeta = meta;
        this.pendingLongExpCallback = cb;
        this.longExpActive = false;
        this.denoiseBurstActive = true;
    }

    public void stepDenoiseFrame(CamConfig cfg, PhotoStorageManager storage) {
        if (!denoiseBurstActive) return;
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.method_1522() == null) {
            cancelLongExposure();
            return;
        }
        class_276 fb = mc.method_1522();
        if (longExpCropX + longExpCropW > fb.field_1482 || longExpCropY + longExpCropH > fb.field_1481) {
            cancelLongExposure();
            return;
        }
        ByteBuffer raw = readFramebufferRegionRgb(longExpCropX, longExpCropY, longExpCropW, longExpCropH);
        int pixels = longExpCropW * longExpCropH;
        for (int i = 0; i < pixels; i++) {
            int off = i * 3;
            longExpAccumR[i] += SRGB_TO_LIN_LUT[raw.get(off) & 0xFF];
            longExpAccumG[i] += SRGB_TO_LIN_LUT[raw.get(off + 1) & 0xFF];
            longExpAccumB[i] += SRGB_TO_LIN_LUT[raw.get(off + 2) & 0xFF];
        }
        longExpFrames++;

        if (longExpFrames >= denoiseTargetFrames) {
            float inv = 1.0f / Math.max(1, longExpFrames);
            float[] accR = longExpAccumR, accG = longExpAccumG, accB = longExpAccumB;
            boolean saveDng = pendingSaveRawDng;
            float capScale = pendingCaptureScale;
            PhotoMetadata meta = pendingLongExpMeta;
            OnCaptureComplete cb = pendingLongExpCallback;
            int w = longExpCropW, h = longExpCropH;
            cancelLongExposure();
            dispatchAsyncLinearEncode(accR, accG, accB, inv, w, h, saveDng, capScale, cfg, storage, meta, cb);
        }
    }

    public void beginLongExposure(CameraSettings settings, CamConfig cfg, PhotoMetadata meta, OnCaptureComplete cb) {
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.method_1522() == null) return;
        class_276 fb = mc.method_1522();
        int[] crop = computeCropRect(fb.field_1482, fb.field_1481, settings.getAspectRatio());
        this.longExpCropX = crop[0];
        this.longExpCropY = crop[1];
        this.longExpCropW = crop[2];
        this.longExpCropH = crop[3];
        int pixels = crop[2] * crop[3];
        this.longExpAccumR = new float[pixels];
        this.longExpAccumG = new float[pixels];
        this.longExpAccumB = new float[pixels];
        this.longExpPeakR = new float[pixels];
        this.longExpPeakG = new float[pixels];
        this.longExpPeakB = new float[pixels];
        this.longExpFrames = 0;
        this.longExpMode = settings.longExposureMode;
        this.pendingSaveRawDng = settings.saveRawDng;
        this.pendingCaptureScale = settings.getCaptureScale();
        this.longExpStartMs = System.currentTimeMillis();
        this.longExpLastSampleMs = 0L;
        this.longExpDurationMs = Math.max(450L, Math.round(settings.getShutterSeconds() * 1000.0f));
        this.pendingLongExpMeta = meta;
        this.pendingLongExpCallback = cb;
        this.denoiseBurstActive = false;
        this.longExpActive = true;
    }

    /**
     * Allows finishing a Live Composite long exposure early (Left-Click while shooting!) and saving the result immediately.
     */
    public void finishLongExposureEarly(CamConfig cfg, PhotoStorageManager storage) {
        if (!longExpActive) return;
        if (longExpFrames < 2) {
            cancelLongExposure();
            return;
        }
        finalizeAndEncodeLongExposure(cfg, storage);
    }

    public void stepLongExposureFrame(CamConfig cfg, PhotoStorageManager storage) {
        if (!longExpActive) return;
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.method_1522() == null) {
            cancelLongExposure();
            return;
        }
        class_276 fb = mc.method_1522();
        if (longExpCropX + longExpCropW > fb.field_1482 || longExpCropY + longExpCropH > fb.field_1481) {
            cancelLongExposure();
            return;
        }
        long now = System.currentTimeMillis();
        long elapsed = now - longExpStartMs;
        // Time-paced sampling so long 15s-30s exposures run for the FULL duration evenly instead of hitting frame cap early!
        int maxSamples = Math.max(40, cfg.maxLongExposureFrames);
        long minIntervalMs = (longExpDurationMs > 2500L) ? Math.max(25L, longExpDurationMs / maxSamples) : 0L;
        boolean shouldSampleNow = (longExpFrames == 0) || (now - longExpLastSampleMs >= minIntervalMs) || (elapsed >= longExpDurationMs);

        if (shouldSampleNow) {
            longExpLastSampleMs = now;
            ByteBuffer raw = readFramebufferRegionRgb(longExpCropX, longExpCropY, longExpCropW, longExpCropH);
            int pixels = longExpCropW * longExpCropH;
            for (int i = 0; i < pixels; i++) {
                int off = i * 3;
                float r = (raw.get(off) & 0xFF) / 255.0f;
                float g = (raw.get(off + 1) & 0xFF) / 255.0f;
                float b = (raw.get(off + 2) & 0xFF) / 255.0f;
                longExpAccumR[i] += r;
                longExpAccumG[i] += g;
                longExpAccumB[i] += b;
                if (r > longExpPeakR[i]) longExpPeakR[i] = r;
                if (g > longExpPeakG[i]) longExpPeakG[i] = g;
                if (b > longExpPeakB[i]) longExpPeakB[i] = b;
            }
            longExpFrames++;
        }

        if (elapsed >= longExpDurationMs) {
            finalizeAndEncodeLongExposure(cfg, storage);
        } else if (longExpFrames > 0) {
            // Live Composite Real-Time Preview! Watch light trails / silky water form right in the viewfinder!
            blitLiveCompositePreview(fb);
        }
    }

    private void finalizeAndEncodeLongExposure(CamConfig cfg, PhotoStorageManager storage) {
        int pixels = longExpCropW * longExpCropH;
        ByteBuffer out = BufferUtils.createByteBuffer(pixels * 3);
        float inv = 1.0f / Math.max(1, longExpFrames);
        boolean peakBlend = (longExpMode == 1);
        for (int i = 0; i < pixels; i++) {
            float ar = longExpAccumR[i] * inv;
            float ag = longExpAccumG[i] * inv;
            float ab = longExpAccumB[i] * inv;
            float fr = ar, fg = ag, fbC = ab;
            if (peakBlend) {
                float peakL = 0.2126f * longExpPeakR[i] + 0.7152f * longExpPeakG[i] + 0.0722f * longExpPeakB[i];
                float avgL = 0.2126f * ar + 0.7152f * ag + 0.0722f * ab;
                float trailMix = Math.min(1.0f, Math.max(0.0f, (peakL - avgL) * 2.2f));
                fr = ar * (1.0f - trailMix) + longExpPeakR[i] * trailMix;
                fg = ag * (1.0f - trailMix) + longExpPeakG[i] * trailMix;
                fbC = ab * (1.0f - trailMix) + longExpPeakB[i] * trailMix;
            }
            out.put((byte) Math.min(255, Math.max(0, Math.round(fr * 255.0f))));
            out.put((byte) Math.min(255, Math.max(0, Math.round(fg * 255.0f))));
            out.put((byte) Math.min(255, Math.max(0, Math.round(fbC * 255.0f))));
        }
        out.flip();
        PhotoMetadata meta = pendingLongExpMeta;
        OnCaptureComplete cb = pendingLongExpCallback;
        boolean saveDng = pendingSaveRawDng;
        float capScale = pendingCaptureScale;
        int w = longExpCropW, h = longExpCropH;
        cancelLongExposure();
        dispatchAsyncEncode(out, w, h, saveDng, capScale, cfg, storage, meta, cb);
    }

    /**
     * Streams a fast 1/2-res preview of the ongoing long-exposure composite straight onto the main FBO crop rect
     * AFTER the raw frame has been read (zero feedback loop!).
     * Uses 4-byte aligned RGBA8 and saves/resets ALL GL pixel unpack states (ROW_LENGTH, SKIP_ROWS, SKIP_PIXELS, PBO)
     * so dirty font/atlas unpack states from Minecraft/Sodium/Iris can NEVER cause a driver access violation!
     */
    private void blitLiveCompositePreview(class_276 fb) {
        if (fb == null || longExpAccumR == null || longExpCropW <= 0 || longExpCropH <= 0) return;
        if (longExpAccumR.length < longExpCropW * longExpCropH) return;
        int pw = Math.max(16, longExpCropW / 2);
        int ph = Math.max(16, longExpCropH / 2);
        int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int prevUnpackAlign = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
        int prevUnpackRow = GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH);
        int prevUnpackSkipR = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_ROWS);
        int prevUnpackSkipP = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_PIXELS);
        int prevUnpackBuf = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        try {
            if (prevUnpackBuf != 0) GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);

            if (liveCompTex == 0 || liveCompW != pw || liveCompH != ph || liveCompBuf == null || liveCompBuf.capacity() < pw * ph * 4) {
                liveCompW = pw;
                liveCompH = ph;
                liveCompTex = allocTex(liveCompTex, pw, ph, GL11.GL_RGBA8, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE);
                liveCompFbo = bindFboSingle(liveCompFbo, liveCompTex);
                liveCompBuf = BufferUtils.createByteBuffer(pw * ph * 4);
            }
            liveCompBuf.clear();
            float inv = 1.0f / Math.max(1, longExpFrames);
            boolean peakBlend = (longExpMode == 1);
            for (int y = 0; y < ph; y++) {
                int sy = Math.min(longExpCropH - 1, y * 2);
                int rowOff = sy * longExpCropW;
                for (int x = 0; x < pw; x++) {
                    int idx = rowOff + Math.min(longExpCropW - 1, x * 2);
                    float ar = longExpAccumR[idx] * inv;
                    float ag = longExpAccumG[idx] * inv;
                    float ab = longExpAccumB[idx] * inv;
                    float fr = ar, fg = ag, fbC = ab;
                    if (peakBlend) {
                        float peakL = 0.2126f * longExpPeakR[idx] + 0.7152f * longExpPeakG[idx] + 0.0722f * longExpPeakB[idx];
                        float avgL = 0.2126f * ar + 0.7152f * ag + 0.0722f * ab;
                        float trailMix = Math.min(1.0f, Math.max(0.0f, (peakL - avgL) * 2.2f));
                        fr = ar * (1.0f - trailMix) + longExpPeakR[idx] * trailMix;
                        fg = ag * (1.0f - trailMix) + longExpPeakG[idx] * trailMix;
                        fbC = ab * (1.0f - trailMix) + longExpPeakB[idx] * trailMix;
                    }
                    liveCompBuf.put((byte) Math.min(255, Math.max(0, Math.round(fr * 255.0f))));
                    liveCompBuf.put((byte) Math.min(255, Math.max(0, Math.round(fg * 255.0f))));
                    liveCompBuf.put((byte) Math.min(255, Math.max(0, Math.round(fbC * 255.0f))));
                    liveCompBuf.put((byte) 255);
                }
            }
            liveCompBuf.flip();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, liveCompTex);
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, pw, ph, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, liveCompBuf);

            int dstX0 = Math.max(0, Math.min(fb.field_1482, longExpCropX));
            int dstY0 = Math.max(0, Math.min(fb.field_1481, longExpCropY));
            int dstX1 = Math.max(dstX0, Math.min(fb.field_1482, longExpCropX + longExpCropW));
            int dstY1 = Math.max(dstY0, Math.min(fb.field_1481, longExpCropY + longExpCropH));
            if (dstX1 > dstX0 && dstY1 > dstY0) {
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, liveCompFbo);
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, fb.field_1476);
                GL30.glBlitFramebuffer(
                        0, 0, pw, ph,
                        dstX0, dstY0, dstX1, dstY1,
                        GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR
                );
            }
        } finally {
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, prevUnpackAlign);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, prevUnpackRow);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, prevUnpackSkipR);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, prevUnpackSkipP);
            if (prevUnpackBuf != 0) GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, prevUnpackBuf);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
        }
    }

    private ByteBuffer readFramebufferRegionRgb(int x, int y, int w, int h) {
        ByteBuffer buf = BufferUtils.createByteBuffer(w * h * 3);
        int prevAlign = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
        int prevRow = GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH);
        int prevSkipR = GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS);
        int prevSkipP = GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS);
        int prevBuf = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        if (prevBuf != 0) GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
        GL11.glReadPixels(x, y, w, h, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, buf);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, prevAlign);
        GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, prevRow);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, prevSkipR);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, prevSkipP);
        if (prevBuf != 0) GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prevBuf);
        return buf;
    }

    private static int linToSrgbByte(float lin) {
        double c = Math.max(0.0, Math.min(1.0, lin));
        double s = (c <= 0.0031308) ? (c * 12.92) : (1.055 * Math.pow(c, 1.0 / 2.4) - 0.055);
        return Math.max(0, Math.min(255, (int) Math.round(s * 255.0)));
    }

    /**
     * High-quality Super-Resolution Upscale (1.5x / 2x up to 4K!) with subtle micro-detail unsharp pass.
     */
    private static BufferedImage superResUpscale(BufferedImage src, float scale) {
        if (scale <= 1.02f) return src;
        int ow = Math.min(4096, Math.max(src.getWidth(), Math.round(src.getWidth() * scale)));
        int oh = Math.min(4096, Math.max(src.getHeight(), Math.round(src.getHeight() * scale)));
        BufferedImage up = new BufferedImage(ow, oh, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = up.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.drawImage(src, 0, 0, ow, oh, null);
        g2.dispose();

        // Crisp subtle 5-tap luminance unsharp mask (+0.28 strength) to keep architecture edges razor sharp at 4K!
        int[] in = up.getRGB(0, 0, ow, oh, null, 0, ow);
        int[] out = new int[ow * oh];
        System.arraycopy(in, 0, out, 0, in.length);
        for (int y = 1; y < oh - 1; y++) {
            int row = y * ow;
            for (int x = 1; x < ow - 1; x++) {
                int i = row + x;
                int c = in[i], l = in[i - 1], r = in[i + 1], u = in[i - ow], d = in[i + ow];
                int cr = (c >> 16) & 0xFF, cg = (c >> 8) & 0xFF, cb = c & 0xFF;
                int br = (((l >> 16) & 0xFF) + ((r >> 16) & 0xFF) + ((u >> 16) & 0xFF) + ((d >> 16) & 0xFF)) >> 2;
                int bg = (((l >> 8) & 0xFF) + ((r >> 8) & 0xFF) + ((u >> 8) & 0xFF) + ((d >> 8) & 0xFF)) >> 2;
                int bb = ((l & 0xFF) + (r & 0xFF) + (u & 0xFF) + (d & 0xFF)) >> 2;
                int nr = Math.max(0, Math.min(255, cr + ((cr - br) * 7) / 25));
                int ng = Math.max(0, Math.min(255, cg + ((cg - bg) * 7) / 25));
                int nb = Math.max(0, Math.min(255, cb + ((cb - bb) * 7) / 25));
                out[i] = (nr << 16) | (ng << 8) | nb;
            }
        }
        up.setRGB(0, 0, ow, oh, out, 0, ow);
        return up;
    }

    private void dispatchAsyncLinearEncode(float[] linR, float[] linG, float[] linB, float scale,
                                           int w, int h, boolean saveRawDng, float captureScale, CamConfig cfg,
                                           PhotoStorageManager storage, PhotoMetadata meta, OnCaptureComplete cb) {
        if (meta.photoId == null || meta.photoId.isBlank()) {
            meta.photoId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        }
        if (meta.dateText == null || meta.dateText.isBlank()) {
            meta.dateText = HUMAN_TS.format(LocalDateTime.now());
        }
        storage.submitIo(() -> {
            try {
                BufferedImage base = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                int[] pixels = new int[w * h];
                for (int y = 0; y < h; y++) {
                    int srcRow = (h - 1 - y) * w;
                    int dstRow = y * w;
                    for (int x = 0; x < w; x++) {
                        int si = srcRow + x;
                        int r = linToSrgbByte(linR[si] * scale);
                        int g = linToSrgbByte(linG[si] * scale);
                        int b = linToSrgbByte(linB[si] * scale);
                        pixels[dstRow + x] = (r << 16) | (g << 8) | b;
                    }
                }
                base.setRGB(0, 0, w, h, pixels, 0, w);
                BufferedImage exportImg = superResUpscale(base, captureScale);

                Path dir = storage.getLocalHdScreenshotDir();
                String baseName = FILE_TS.format(LocalDateTime.now()) + "_" + Math.round(meta.focalMm) + "mm_" + meta.photoId.substring(0, 6);
                Path savedPng = null;
                if (cfg.saveLocalHdPng) {
                    Files.createDirectories(dir);
                    savedPng = dir.resolve(baseName + ".png");
                    BufferedImage pngOut = cfg.exportExifWatermark
                            ? PhotoWatermarkRenderer.applyExifFrame(exportImg, meta, cfg)
                            : exportImg;
                    ImageIO.write(pngOut, "png", savedPng.toFile());
                    meta.localHdPath = savedPng.toAbsolutePath().toString();
                }
                if (saveRawDng) {
                    Files.createDirectories(dir);
                    Path dngPath = dir.resolve(baseName + ".dng");
                    DngRawWriter.writeFromBottomUpLinearFloats(dngPath, w, h, linR, linG, linB, scale);
                    if (meta.localHdPath == null || meta.localHdPath.isBlank()) {
                        meta.localHdPath = dngPath.toAbsolutePath().toString();
                    }
                }
                finishScaledJpegCallback(base, w, h, savedPng, cfg, meta, cb);
            } catch (Throwable t) {
                System.err.println("[CnCamera] Async linear denoised photo encode failed: " + t.getMessage());
                t.printStackTrace();
            }
        });
    }

    private void dispatchAsyncEncode(ByteBuffer rgbBottomUp, int w, int h, boolean saveRawDng, float captureScale, CamConfig cfg,
                                     PhotoStorageManager storage, PhotoMetadata meta, OnCaptureComplete cb) {
        if (meta.photoId == null || meta.photoId.isBlank()) {
            meta.photoId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        }
        if (meta.dateText == null || meta.dateText.isBlank()) {
            meta.dateText = HUMAN_TS.format(LocalDateTime.now());
        }
        byte[] rawCopy = new byte[w * h * 3];
        rgbBottomUp.rewind();
        rgbBottomUp.get(rawCopy);

        storage.submitIo(() -> {
            try {
                BufferedImage base = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                int[] pixels = new int[w * h];
                for (int y = 0; y < h; y++) {
                    int srcRow = (h - 1 - y) * w * 3;
                    int dstRow = y * w;
                    for (int x = 0; x < w; x++) {
                        int off = srcRow + x * 3;
                        int r = rawCopy[off] & 0xFF;
                        int g = rawCopy[off + 1] & 0xFF;
                        int b = rawCopy[off + 2] & 0xFF;
                        pixels[dstRow + x] = (r << 16) | (g << 8) | b;
                    }
                }
                base.setRGB(0, 0, w, h, pixels, 0, w);
                BufferedImage exportImg = superResUpscale(base, captureScale);

                Path dir = storage.getLocalHdScreenshotDir();
                String baseName = FILE_TS.format(LocalDateTime.now()) + "_" + Math.round(meta.focalMm) + "mm_" + meta.photoId.substring(0, 6);
                Path savedPng = null;
                if (cfg.saveLocalHdPng) {
                    Files.createDirectories(dir);
                    savedPng = dir.resolve(baseName + ".png");
                    BufferedImage pngOut = cfg.exportExifWatermark
                            ? PhotoWatermarkRenderer.applyExifFrame(exportImg, meta, cfg)
                            : exportImg;
                    ImageIO.write(pngOut, "png", savedPng.toFile());
                    meta.localHdPath = savedPng.toAbsolutePath().toString();
                }
                if (saveRawDng) {
                    Files.createDirectories(dir);
                    Path dngPath = dir.resolve(baseName + ".dng");
                    DngRawWriter.writeFromBottomUpSrgb(dngPath, w, h, rawCopy);
                    if (meta.localHdPath == null || meta.localHdPath.isBlank()) {
                        meta.localHdPath = dngPath.toAbsolutePath().toString();
                    }
                }
                finishScaledJpegCallback(base, w, h, savedPng, cfg, meta, cb);
            } catch (Throwable t) {
                System.err.println("[CnCamera] Async photo encode failed: " + t.getMessage());
                t.printStackTrace();
            }
        });
    }

    private static void finishScaledJpegCallback(BufferedImage full, int w, int h, Path savedPng,
                                                 CamConfig cfg, PhotoMetadata meta, OnCaptureComplete cb) throws Exception {
        int maxEdge = cfg.syncMaxEdgePx;
        int sw = w, sh = h;
        if (Math.max(w, h) > maxEdge) {
            double scale = (double) maxEdge / Math.max(w, h);
            sw = Math.max(16, (int) Math.round(w * scale));
            sh = Math.max(16, (int) Math.round(h * scale));
        }
        BufferedImage scaled = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = scaled.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.drawImage(full, 0, 0, sw, sh, null);
        g2.dispose();

        byte[] jpegBytes = encodeJpeg(scaled, cfg.syncJpegQuality / 100.0f);
        class_310 mc = class_310.method_1551();
        if (mc != null && cb != null) {
            mc.execute(() -> cb.onCaptured(meta, jpegBytes, savedPng));
        }
    }

    public static byte[] encodeJpeg(BufferedImage img, float quality) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (writers.hasNext()) {
            ImageWriter writer = writers.next();
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(Math.max(0.4f, Math.min(0.98f, quality)));
            }
            try (MemoryCacheImageOutputStream mos = new MemoryCacheImageOutputStream(baos)) {
                writer.setOutput(mos);
                writer.write(null, new IIOImage(img, null, null), param);
            } finally {
                writer.dispose();
            }
        } else {
            ImageIO.write(img, "jpg", baos);
        }
        return baos.toByteArray();
    }
}
