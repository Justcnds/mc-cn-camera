package com.cncamera.shell.mixin;

import com.cncamera.shell.CamBridge;
import com.cncamera.shell.CamHotEngine;
import com.cncamera.shell.CnHubCompat;
import net.minecraft.class_310;
import net.minecraft.class_312;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = class_312.class, remap = false)
public abstract class MouseCameraMixin {

    @Shadow @Final private class_310 field_1779;

    @Inject(method = "method_1598(JDD)V", at = @At("HEAD"), cancellable = true)
    private void cncam$onMouseScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        class_310 mc = this.field_1779;
        if (mc == null || mc.field_1724 == null || mc.field_1755 != null) return;
        if (mc.method_22683() == null || window != mc.method_22683().method_4490()) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null && e.onMouseScroll(horizontal, vertical)) {
            ci.cancel();
        }
    }

    @Inject(method = "method_1601(JIII)V", at = @At("HEAD"), cancellable = true)
    private void cncam$onMouseButton(long window, int button, int action, int mods, CallbackInfo ci) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        class_310 mc = this.field_1779;
        if (mc == null || mc.field_1724 == null || mc.field_1755 != null) return;
        if (mc.method_22683() == null || window != mc.method_22683().method_4490()) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null && e.onMouseButton(button, action, mods)) {
            ci.cancel();
        }
    }
}
