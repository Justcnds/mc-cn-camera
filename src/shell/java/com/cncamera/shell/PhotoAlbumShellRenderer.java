package com.cncamera.shell;

import net.minecraft.class_2960;
import net.minecraft.class_4587;
import net.minecraft.class_4597;
import net.minecraft.class_5617;
import net.minecraft.class_897;

public class PhotoAlbumShellRenderer extends class_897<PhotoAlbumEntity> {
    private static final class_2960 TEX = new class_2960(CamBridge.MOD_ID, "textures/entity/tripod.png");

    public PhotoAlbumShellRenderer(class_5617.class_5618 ctx) {
        super(ctx);
    }

    @Override
    public void method_3936(PhotoAlbumEntity entity, float yaw, float tickDelta, class_4587 matrices, class_4597 vertexConsumers, int light) {
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            e.renderPhotoAlbumEntity(entity, yaw, tickDelta, matrices, vertexConsumers, light);
        }
        super.method_3936(entity, yaw, tickDelta, matrices, vertexConsumers, light);
    }

    @Override
    public class_2960 method_3931(PhotoAlbumEntity entity) {
        return TEX;
    }
}
