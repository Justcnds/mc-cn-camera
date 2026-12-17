package com.cncamera.shell.mixin;

import com.cncamera.shell.CamBridge;
import com.cncamera.shell.CamHotEngine;
import com.cncamera.shell.CnHubCompat;
import net.minecraft.class_1309;
import net.minecraft.class_1657;
import net.minecraft.class_572;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = class_572.class, remap = false)
public abstract class BipedCameraPoseMixin<T extends class_1309> {

    @Inject(method = "method_17087(Lnet/minecraft/class_1309;FFFFF)V", at = @At("TAIL"))
    private void cncam$applyCameraPose(T entity, float limbAngle, float limbDistance, float animationProgress, float headYaw, float headPitch, CallbackInfo ci) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        if (!(entity instanceof class_1657 player)) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            e.applyBipedCameraPose(player, (class_572<?>) (Object) this);
        }
    }
}
