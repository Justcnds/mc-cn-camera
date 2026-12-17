package com.cncamera.shell.mixin;

import com.cncamera.shell.CamBridge;
import com.cncamera.shell.CamCameraAccess;
import com.cncamera.shell.CamHotEngine;
import com.cncamera.shell.CnHubCompat;
import net.minecraft.class_1297;
import net.minecraft.class_1922;
import net.minecraft.class_4184;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = class_4184.class, remap = false)
public abstract class CameraViewMixin implements CamCameraAccess {

    @Shadow private boolean field_18719;
    @Shadow @Final private Quaternionf field_21518;

    @Shadow protected abstract void method_19327(double x, double y, double z);
    @Shadow protected abstract void method_19325(float yaw, float pitch);
    @Shadow protected abstract void method_19324(double x, double y, double z);
    @Shadow private double method_19318(double desiredDist) { return desiredDist; }

    @Override
    public void cncam$setPos(double x, double y, double z) {
        method_19327(x, y, z);
    }

    @Override
    public void cncam$setRotation(float yaw, float pitch) {
        method_19325(yaw, pitch);
    }

    @Override
    public void cncam$moveBy(double x, double y, double z) {
        method_19324(x, y, z);
    }

    @Override
    public double cncam$clipToSpace(double desiredDist) {
        return method_19318(desiredDist);
    }

    @Override
    public void cncam$setThirdPerson(boolean thirdPerson) {
        this.field_18719 = thirdPerson;
    }

    @Override
    public Quaternionf cncam$getRotationQuat() {
        return this.field_21518;
    }

    @Inject(method = "method_19321(Lnet/minecraft/class_1922;Lnet/minecraft/class_1297;ZZF)V", at = @At("TAIL"))
    private void cncam$onCameraUpdateTail(class_1922 area, class_1297 focusedEntity, boolean thirdPerson, boolean inverseView, float tickDelta, CallbackInfo ci) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            e.onCameraUpdateTail((class_4184) (Object) this, tickDelta);
        }
    }
}
