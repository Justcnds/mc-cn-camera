package com.cncamera.hot;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.class_1297;
import net.minecraft.class_1657;
import net.minecraft.class_4587;
import net.minecraft.class_572;
import net.minecraft.class_583;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Non-destructive reflective compatibility bridge for Entity Model Features (EMF) + Fresh Animations Player (FA+Player).
 *
 * Instead of pausing/detaching head or arms from EMF (which breaks body.tx/ty/tz shoulder & neck welds!),
 * we let EMF run its FULL animation pass first via triggerManualAnimation(), stamping EMF's per-render counter
 * so EMF will not overwrite us during render(), and then apply pure ADDITIVE rotation deltas on top of FA+Player's
 * live welded pose!
 */
public final class EmfCameraPoseBridge {
    private static boolean initialized = false;
    private static boolean available = false;
    private static Method mEmfEntityOf;
    private static Method mResumeAll;
    private static Method mIsModelAnimated;
    private static Class<?> clsIEmfModel;
    private static Method mIsEmfModel;
    private static Method mGetEmfRootModel;
    private static Method mTriggerManualAnim;

    private static final Set<UUID> resumedOnce = ConcurrentHashMap.newKeySet();

    private EmfCameraPoseBridge() {}

    private static void ensureInit() {
        if (initialized) return;
        initialized = true;
        if (!FabricLoader.getInstance().isModLoaded("entity_model_features")) {
            return;
        }
        try {
            Class<?> apiCls = Class.forName("traben.entity_model_features.EMFAnimationApi");
            Class<?> emfEntityCls = Class.forName("traben.entity_model_features.utils.EMFEntity");
            mEmfEntityOf = apiCls.getMethod("emfEntityOf", class_1297.class);
            mResumeAll = apiCls.getMethod("resumeAllCustomAnimationsForEntity", emfEntityCls);
            mIsModelAnimated = apiCls.getMethod("isModelAnimatedByEMF", class_583.class);

            clsIEmfModel = Class.forName("traben.entity_model_features.models.IEMFModel");
            mIsEmfModel = clsIEmfModel.getMethod("emf$isEMFModel");
            mGetEmfRootModel = clsIEmfModel.getMethod("emf$getEMFRootModel");
            Class<?> rootCls = Class.forName("traben.entity_model_features.models.parts.EMFModelPartRoot");
            mTriggerManualAnim = rootCls.getMethod("triggerManualAnimation", class_4587.class);
            available = true;
        } catch (Throwable t) {
            System.err.println("[CnCamera] EMF bridge init skipped: " + t.getMessage());
            available = false;
        }
    }

    /**
     * Ensures no parts remain paused from older builds or external pauses so body/head/arms always stay welded.
     */
    public static void ensureAllPartsConnected(class_1657 player) {
        if (player == null) return;
        ensureInit();
        if (!available) return;
        UUID uuid = player.method_5667();
        if (resumedOnce.add(uuid)) {
            resumePlayer(player);
        }
    }

    /**
     * Returns true if this player model is actively animated by an EMF pack (e.g. FA+Player).
     */
    public static boolean isModelAnimatedByEmf(class_572<?> model) {
        if (model == null) return false;
        ensureInit();
        if (!available) return false;
        try {
            Object res = mIsModelAnimated.invoke(null, model);
            return Boolean.TRUE.equals(res);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Runs EMF's full animation pass (body, head, blinking face, arms, sleeves, legs) right now for this render
     * iteration, stamping EMF's lastMobCountAnimatedOn so subsequent additive rotations are preserved intact.
     */
    public static boolean runEmfAnimationPassNow(class_572<?> model) {
        if (model == null) return false;
        ensureInit();
        if (!available || !clsIEmfModel.isInstance(model)) return false;
        try {
            if (!Boolean.TRUE.equals(mIsEmfModel.invoke(model))) return false;
            Object root = mGetEmfRootModel.invoke(model);
            if (root == null) return false;
            mTriggerManualAnim.invoke(root, new class_4587());
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void resumePlayer(class_1657 player) {
        if (player == null) return;
        ensureInit();
        if (!available) return;
        try {
            Object emfEnt = mEmfEntityOf.invoke(null, player);
            if (emfEnt != null) mResumeAll.invoke(null, emfEnt);
        } catch (Throwable ignored) {}
    }
}
