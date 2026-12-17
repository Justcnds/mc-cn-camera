package com.cncamera.shell.mixin;

import com.cncamera.shell.CamBridge;
import com.cncamera.shell.CamHotEngine;
import com.cncamera.shell.CnHubCompat;
import net.minecraft.class_309;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts ALT keys at priority 500 (before Axiom and vanilla KeyBinding dispatch) while inside the
 * mirrorless camera viewfinder so holding ALT opens only the camera Fn dial without triggering Axiom!
 */
@Mixin(value = class_309.class, priority = 500, remap = false)
public abstract class KeyboardCameraMixin {

    @Inject(method = "method_1466(JIIII)V", at = @At("HEAD"), cancellable = true)
    private void cncam$interceptViewfinderAlt(long window, int key, int scancode, int action, int modifiers, CallbackInfo ci) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null && e.onViewfinderKey(key, action)) {
            ci.cancel();
        }
    }
}
