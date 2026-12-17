package com.cncamera.shell.mixin;

import com.cncamera.shell.CamBridge;
import com.cncamera.shell.CamHotEngine;
import com.cncamera.shell.CnHubCompat;
import net.minecraft.class_329;
import net.minecraft.class_332;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = class_329.class, remap = false)
public abstract class InGameHudHideMixin {

    @Inject(method = "method_1753(Lnet/minecraft/class_332;F)V", at = @At("HEAD"), cancellable = true)
    private void cncam$hideVanillaHudInViewfinder(class_332 context, float tickDelta, CallbackInfo ci) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null && e.shouldHideVanillaHud()) {
            e.onHudRender(context, tickDelta);
            ci.cancel();
        }
    }
}
