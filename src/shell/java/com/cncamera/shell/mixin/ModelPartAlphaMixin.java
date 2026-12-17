package com.cncamera.shell.mixin;

import com.cncamera.shell.CamBridge;
import com.cncamera.shell.CamHotEngine;
import com.cncamera.shell.CnHubCompat;
import net.minecraft.class_4587;
import net.minecraft.class_4588;
import net.minecraft.class_630;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies smooth per-limb alpha fading for the local player during selfie swivel transitions.
 */
@Mixin(value = class_630.class, remap = false)
public abstract class ModelPartAlphaMixin {

    @Inject(
            method = "method_22699(Lnet/minecraft/class_4587;Lnet/minecraft/class_4588;IIFFFF)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void cncam$skipZeroAlphaPart(class_4587 matrices, class_4588 vertices, int light, int overlay,
                                         float red, float green, float blue, float alpha, CallbackInfo ci) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null && e.getModelPartAlpha(this) <= 0.01f) {
            ci.cancel();
        }
    }

    @ModifyVariable(
            method = "method_22699(Lnet/minecraft/class_4587;Lnet/minecraft/class_4588;IIFFFF)V",
            at = @At("HEAD"),
            ordinal = 3,
            argsOnly = true
    )
    private float cncam$scalePartAlpha(float alpha) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return alpha;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            float mult = e.getModelPartAlpha(this);
            if (mult < 0.999f) {
                return alpha * Math.max(0.0f, Math.min(1.0f, mult));
            }
        }
        return alpha;
    }
}
