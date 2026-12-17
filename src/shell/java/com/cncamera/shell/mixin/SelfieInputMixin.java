package com.cncamera.shell.mixin;

import com.cncamera.shell.CamBridge;
import com.cncamera.shell.CamHotEngine;
import com.cncamera.shell.CnHubCompat;
import net.minecraft.class_743;
import net.minecraft.class_744;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Screen-aligned WASD movement while in Selfie Mode (where the camera faces the player 180 deg reversed):
 * pressing W+A walks toward the top-left of the viewfinder screen instead of bottom-right!
 */
@Mixin(value = class_743.class, remap = false)
public abstract class SelfieInputMixin extends class_744 {

    @Inject(method = "method_3129(ZF)V", at = @At("TAIL"))
    private void cncam$invertSelfieMovement(boolean slowDown, float slowDownFactor, CallbackInfo ci) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null && e.isTripodViewActive()) {
            // Lock player walking/jumping while operating a placed Tripod so they stay behind & pivot with the tripod!
            this.field_3910 = false;
            this.field_3909 = false;
            this.field_3908 = false;
            this.field_3906 = false;
            this.field_3904 = false;
            this.field_3905 = 0.0f;
            this.field_3907 = 0.0f;
            return;
        }
        if (e != null && e.isSelfieModeActive()) {
            // Exact camera-aligned 2D rotation (respects arrow-key selfieOffsetYawDeg & shoulder angle!)
            // Pressing W ALWAYS walks straight into the camera's live view direction!
            float rawF = this.field_3905;
            float rawS = this.field_3907;
            double d = e.getSelfieInputYawDeltaRad();
            float cos = (float) Math.cos(d);
            float sin = (float) Math.sin(d);
            float newF = rawF * cos + rawS * sin;
            float newS = rawS * cos - rawF * sin;

            this.field_3905 = newF;
            this.field_3907 = newS;
            this.field_3910 = newF > 0.1f;
            this.field_3909 = newF < -0.1f;
            this.field_3908 = newS > 0.1f;
            this.field_3906 = newS < -0.1f;
        }
    }
}
