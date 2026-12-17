package com.cncamera.shell.mixin;

import com.cncamera.shell.CamBridge;
import com.cncamera.shell.CamHotEngine;
import com.cncamera.shell.CnHubCompat;
import net.minecraft.class_1306;
import net.minecraft.class_1309;
import net.minecraft.class_1799;
import net.minecraft.class_310;
import net.minecraft.class_4587;
import net.minecraft.class_4597;
import net.minecraft.class_811;
import net.minecraft.class_989;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hides the local player's own 3D camera item while in Selfie Mode (a camera cannot photograph itself!),
 * while keeping the player's arm visible gripping the bottom of the viewfinder and letting other
 * multiplayer players continue seeing the camera normally.
 */
@Mixin(value = class_989.class, remap = false)
public abstract class HeldItemCameraMixin {

    @Inject(
            method = "method_4192(Lnet/minecraft/class_1309;Lnet/minecraft/class_1799;Lnet/minecraft/class_811;Lnet/minecraft/class_1306;Lnet/minecraft/class_4587;Lnet/minecraft/class_4597;I)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void cncam$hideSelfieCameraItem(class_1309 entity, class_1799 stack, class_811 mode, class_1306 arm,
                                            class_4587 matrices, class_4597 vertexConsumers, int light, CallbackInfo ci) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        if (stack == null || stack.method_7909() != CamBridge.ITEM_CAMERA) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e == null) return;
        class_310 mc = class_310.method_1551();
        if (mc != null && mc.field_1724 != null && entity == mc.field_1724
                && (e.isSelfieModeActive() || (e.isViewfinderActive() && e.getPlayerPoseMode(mc.field_1724.method_5667()) == CamBridge.POSE_VIEWFINDER))) {
            ci.cancel();
            return;
        }
        // Hide camera inside fist for remote players in Selfie Mode too (rendered mounted at the tip of their 3D selfie stick!)
        if (entity instanceof net.minecraft.class_1657 p && e.getPlayerPoseMode(p.method_5667()) == CamBridge.POSE_SELFIE) {
            ci.cancel();
        }
    }

    @Inject(
            method = "method_4192(Lnet/minecraft/class_1309;Lnet/minecraft/class_1799;Lnet/minecraft/class_811;Lnet/minecraft/class_1306;Lnet/minecraft/class_4587;Lnet/minecraft/class_4597;I)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/class_759;method_3233(Lnet/minecraft/class_1309;Lnet/minecraft/class_1799;Lnet/minecraft/class_811;ZLnet/minecraft/class_4587;Lnet/minecraft/class_4597;I)V"
            ),
            cancellable = true
    )
    private void cncam$renderCameraInPalm3D(class_1309 entity, class_1799 stack, class_811 mode, class_1306 arm,
                                            class_4587 matrices, class_4597 vertexConsumers, int light, CallbackInfo ci) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        if (stack == null || stack.method_7909() != CamBridge.ITEM_CAMERA) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null && e.renderHeldCameraInHand3D(entity, stack, mode, arm, matrices, vertexConsumers, light)) {
            // method_4192 pushed matrices at entry; pop cleanly before cancelling!
            matrices.method_22909();
            ci.cancel();
        }
    }
}
