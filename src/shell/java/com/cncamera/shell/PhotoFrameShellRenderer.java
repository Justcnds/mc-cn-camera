package com.cncamera.shell;

import net.minecraft.class_2960;
import net.minecraft.class_4587;
import net.minecraft.class_4597;
import net.minecraft.class_5617;
import net.minecraft.class_897;

public class PhotoFrameShellRenderer extends class_897<PhotoFrameEntity> {
    private static final class_2960 TEX = new class_2960(CamBridge.MOD_ID, "textures/entity/placeholder_photo.png");

    public PhotoFrameShellRenderer(class_5617.class_5618 ctx) {
        super(ctx);
    }

    @Override
    public void method_3936(PhotoFrameEntity entity, float yaw, float tickDelta, class_4587 matrices, class_4597 vertexConsumers, int light) {
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            e.renderPhotoFrameEntity(entity, yaw, tickDelta, matrices, vertexConsumers, light);
        }
        super.method_3936(entity, yaw, tickDelta, matrices, vertexConsumers, light);
    }

    @Override
    public class_2960 method_3931(PhotoFrameEntity entity) {
        return TEX;
    }
}
