package com.cncamera.hot;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;

/**
 * Zero-dependency reflective bridge to Iris 1.7.x (including 05_Rethinking_Voxels_r0.1_beta9_zh).
 * Safely retrieves the active shaderpack name and Iris's true scene depth texture (depthtex0)
 * so optical DoF works identically whether Iris shaders are enabled or disabled.
 */
public final class IrisDepthBridge {
    private static boolean initialized = false;
    private static boolean irisPresent = false;
    private static Method mGetPipelineManager;
    private static Method mGetCurrentPackName;
    private static Method mGetPipelineNullable;
    private static Method mGetRenderTargets;
    private static Method mGetDepthTexture;
    private static Field fRenderTargets;

    private IrisDepthBridge() {}

    private static void ensureInit() {
        if (initialized) return;
        initialized = true;
        try {
            Class<?> irisCls = Class.forName("net.irisshaders.iris.Iris");
            mGetPipelineManager = irisCls.getMethod("getPipelineManager");
            mGetCurrentPackName = irisCls.getMethod("getCurrentPackName");
            Class<?> pmCls = Class.forName("net.irisshaders.iris.pipeline.PipelineManager");
            mGetPipelineNullable = pmCls.getMethod("getPipelineNullable");
            irisPresent = true;
        } catch (Throwable ignored) {
            irisPresent = false;
        }
    }

    public static boolean isIrisLoaded() {
        ensureInit();
        return irisPresent;
    }

    public static String getActiveShaderName() {
        ensureInit();
        if (!irisPresent) return "原版";
        try {
            Object pm = mGetPipelineManager.invoke(null);
            if (pm == null) return "原版";
            Object pipe = mGetPipelineNullable.invoke(pm);
            if (pipe == null || !pipe.getClass().getName().contains("IrisRenderingPipeline")) {
                return "原版";
            }
            Object nameObj = mGetCurrentPackName.invoke(null);
            if (nameObj instanceof String s && !s.isBlank()) {
                return s;
            }
            return "Iris光影";
        } catch (Throwable ignored) {
            return "原版";
        }
    }

    /**
     * Returns Iris's depth texture GL id when an Iris shaderpack is actively rendering,
     * or -1 to fall back to Minecraft's default framebuffer depth attachment.
     */
    public static int getIrisDepthTextureId() {
        ensureInit();
        if (!irisPresent) return -1;
        try {
            Object pm = mGetPipelineManager.invoke(null);
            if (pm == null) return -1;
            Object pipe = mGetPipelineNullable.invoke(pm);
            if (pipe == null) return -1;
            String clsName = pipe.getClass().getName();
            if (!clsName.contains("IrisRenderingPipeline")) return -1;

            Object rt = null;
            if (mGetRenderTargets != null) {
                rt = mGetRenderTargets.invoke(pipe);
            } else if (fRenderTargets != null) {
                rt = fRenderTargets.get(pipe);
            } else {
                // Discover RenderTargets accessor once
                for (Method m : pipe.getClass().getDeclaredMethods()) {
                    if (m.getParameterCount() == 0 && m.getReturnType().getName().endsWith("RenderTargets")) {
                        m.setAccessible(true);
                        mGetRenderTargets = m;
                        rt = m.invoke(pipe);
                        break;
                    }
                }
                if (rt == null) {
                    for (Field f : pipe.getClass().getDeclaredFields()) {
                        if (f.getType().getName().endsWith("RenderTargets")) {
                            f.setAccessible(true);
                            fRenderTargets = f;
                            rt = f.get(pipe);
                            break;
                        }
                    }
                }
            }
            if (rt == null) return -1;
            if (mGetDepthTexture == null) {
                mGetDepthTexture = rt.getClass().getMethod("getDepthTexture");
            }
            Object texObj = mGetDepthTexture.invoke(rt);
            if (texObj instanceof Integer id && id > 0) {
                return id;
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    public static Optional<String> describeDepthSource(int vanillaDepthId, boolean allowIris) {
        if (allowIris) {
            int irisDepth = getIrisDepthTextureId();
            if (irisDepth > 0) {
                return Optional.of("Iris(" + getActiveShaderName() + ") #" + irisDepth);
            }
        }
        return Optional.of("Vanilla #" + vanillaDepthId);
    }
}
