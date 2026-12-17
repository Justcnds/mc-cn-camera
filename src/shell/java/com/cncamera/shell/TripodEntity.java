package com.cncamera.shell;

import com.cncamera.shell.CnHubCompat;
import net.minecraft.class_1268;
import net.minecraft.class_1269;
import net.minecraft.class_1282;
import net.minecraft.class_1297;
import net.minecraft.class_1299;
import net.minecraft.class_1657;
import net.minecraft.class_1799;
import net.minecraft.class_1937;
import net.minecraft.class_2487;
import net.minecraft.class_2940;
import net.minecraft.class_2943;
import net.minecraft.class_2945;

import java.util.Optional;
import java.util.UUID;

/**
 * Placeable Carbon-Fiber Photography Tripod Entity.
 * Holds a mirrorless camera, stores exact yaw/pitch & owner UUID for remote/timed group selfies.
 */
public class TripodEntity extends class_1297 {
    public static final class_2940<class_1799> CAMERA_STACK =
            class_2945.method_12791(TripodEntity.class, class_2943.field_13322);
    public static final class_2940<Float> CAM_YAW =
            class_2945.method_12791(TripodEntity.class, class_2943.field_13320);
    public static final class_2940<Float> CAM_PITCH =
            class_2945.method_12791(TripodEntity.class, class_2943.field_13320);
    public static final class_2940<Optional<UUID>> OWNER_UUID =
            class_2945.method_12791(TripodEntity.class, class_2943.field_13313);
    public static final class_2940<Boolean> ACTIVE_BLINK =
            class_2945.method_12791(TripodEntity.class, class_2943.field_13323);

    public TripodEntity(class_1299<? extends TripodEntity> type, class_1937 world) {
        super(type, world);
    }

    @Override
    protected void method_5693() {
        this.field_6011.method_12784(CAMERA_STACK, class_1799.field_8037);
        this.field_6011.method_12784(CAM_YAW, 0.0f);
        this.field_6011.method_12784(CAM_PITCH, 0.0f);
        this.field_6011.method_12784(OWNER_UUID, Optional.empty());
        this.field_6011.method_12784(ACTIVE_BLINK, false);
    }

    public class_1799 getCameraStack() {
        return this.field_6011.method_12789(CAMERA_STACK);
    }

    public void setCameraStack(class_1799 stack) {
        this.field_6011.method_12778(CAMERA_STACK, stack == null ? class_1799.field_8037 : stack.method_7972());
    }

    public float getCamYaw() {
        return this.field_6011.method_12789(CAM_YAW);
    }

    public void setCamYaw(float yaw) {
        this.field_6011.method_12778(CAM_YAW, yaw);
        this.method_36456(yaw);
    }

    public float getCamPitch() {
        return this.field_6011.method_12789(CAM_PITCH);
    }

    public void setCamPitch(float pitch) {
        float clamped = Math.max(-85.0f, Math.min(85.0f, pitch));
        this.field_6011.method_12778(CAM_PITCH, clamped);
        this.method_36457(clamped);
    }

    public Optional<UUID> getOwnerUuid() {
        return this.field_6011.method_12789(OWNER_UUID);
    }

    public void setOwnerUuid(UUID uuid) {
        this.field_6011.method_12778(OWNER_UUID, Optional.ofNullable(uuid));
    }

    public boolean isActiveBlink() {
        return this.field_6011.method_12789(ACTIVE_BLINK);
    }

    public void setActiveBlink(boolean v) {
        this.field_6011.method_12778(ACTIVE_BLINK, v);
    }

    @Override
    public boolean method_5863() {
        return !this.method_31481();
    }

    @Override
    public class_1269 method_5688(class_1657 player, class_1268 hand) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return class_1269.field_5811;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            return e.onTripodInteract(this, player, hand);
        }
        return class_1269.field_5811;
    }

    @Override
    public boolean method_5643(class_1282 source, float amount) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return false;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            return e.onTripodDamage(this, source, amount);
        }
        return false;
    }

    @Override
    protected void method_5749(class_2487 nbt) {
        if (nbt.method_10545("Camera")) {
            setCameraStack(class_1799.method_7915(nbt.method_10562("Camera")));
        }
        setCamYaw(nbt.method_10583("CamYaw"));
        setCamPitch(nbt.method_10583("CamPitch"));
        if (nbt.method_25928("Owner")) {
            setOwnerUuid(nbt.method_25926("Owner"));
        }
    }

    @Override
    protected void method_5652(class_2487 nbt) {
        class_1799 cam = getCameraStack();
        if (!cam.method_7960()) {
            class_2487 camTag = new class_2487();
            cam.method_7953(camTag);
            nbt.method_10566("Camera", camTag);
        }
        nbt.method_10548("CamYaw", getCamYaw());
        nbt.method_10548("CamPitch", getCamPitch());
        getOwnerUuid().ifPresent(id -> nbt.method_25927("Owner", id));
    }
}
