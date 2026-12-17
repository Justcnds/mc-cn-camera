package com.cncamera.shell.mixin;

import com.cncamera.shell.CamBridge;
import com.cncamera.shell.CamHotEngine;
import com.cncamera.shell.CnHubCompat;
import net.minecraft.class_4184;
import net.minecraft.class_4587;
import net.minecraft.class_757;
import net.minecraft.class_7833;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = class_757.class, remap = false)
public abstract class GameRendererCameraMixin {

    @Inject(method = "method_3196(Lnet/minecraft/class_4184;FZ)D", at = @At("RETURN"), cancellable = true)
    private void cncam$modifyFov(class_4184 camera, float tickDelta, boolean changingFov, CallbackInfoReturnable<Double> cir) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null && e.isViewfinderActive()) {
            double fov = e.modifyCameraFov(cir.getReturnValueD(), tickDelta);
            cir.setReturnValue(fov);
        }
    }

    @Inject(method = "method_3172(Lnet/minecraft/class_4587;Lnet/minecraft/class_4184;F)V", at = @At("HEAD"), cancellable = true)
    private void cncam$hideFirstPersonHand(class_4587 matrices, class_4184 camera, float tickDelta, CallbackInfo ci) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null && e.shouldHideFirstPersonHand()) {
            ci.cancel();
        }
    }

    @Inject(
            method = "method_3172(Lnet/minecraft/class_4587;Lnet/minecraft/class_4184;F)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/class_759;method_22976(FLnet/minecraft/class_4587;Lnet/minecraft/class_4597$class_4598;Lnet/minecraft/class_746;I)V")
    )
    private void cncam$transformFirstPersonHand(class_4587 matrices, class_4184 camera, float tickDelta, CallbackInfo ci) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            e.transformFirstPersonHand(matrices, tickDelta);
        }
    }

    @Inject(
            method = "method_3188(FJLnet/minecraft/class_4587;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/class_757;method_22709(Lorg/joml/Matrix4f;)V", shift = At.Shift.AFTER)
    )
    private void cncam$applyCameraRollToWorld(float tickDelta, long limitTime, class_4587 matrices, CallbackInfo ci) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null && e.isViewfinderActive()) {
            float rollDeg = e.getActiveCameraRollDeg();
            if (Math.abs(rollDeg) > 0.01f) {
                matrices.method_22907(class_7833.field_40718.rotationDegrees(rollDeg));
            }
        }
    }

    @Inject(method = "method_3188(FJLnet/minecraft/class_4587;)V", at = @At("TAIL"))
    private void cncam$afterWorldRender(float tickDelta, long limitTime, class_4587 matrices, CallbackInfo ci) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            e.onAfterWorldRender(tickDelta);
        }
    }
}
