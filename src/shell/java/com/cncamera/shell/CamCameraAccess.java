package com.cncamera.shell;

import org.joml.Quaternionf;

/**
 * Implemented via Mixin on net.minecraft.class_4184 (Camera) so Hot Engine can cleanly
 * drive Selfie mode, Tripod live view, wall-collision clipping, and camera roll.
 */
public interface CamCameraAccess {
    void cncam$setPos(double x, double y, double z);
    void cncam$setRotation(float yaw, float pitch);
    void cncam$moveBy(double x, double y, double z);
    double cncam$clipToSpace(double desiredDist);
    void cncam$setThirdPerson(boolean thirdPerson);
    Quaternionf cncam$getRotationQuat();
}
