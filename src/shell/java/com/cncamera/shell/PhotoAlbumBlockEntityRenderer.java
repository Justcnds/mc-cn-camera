package com.cncamera.shell;

import net.minecraft.class_4587;
import net.minecraft.class_4597;
import net.minecraft.class_5614;
import net.minecraft.class_827;

/**
 * Shell BlockEntityRenderer delegating 3D Hardcover Photo Album block rendering to Hot Engine.
 */
public class PhotoAlbumBlockEntityRenderer implements class_827<PhotoAlbumBlockEntity> {
    public PhotoAlbumBlockEntityRenderer(class_5614.class_5615 ctx) {}

    @Override
    public void method_3569(PhotoAlbumBlockEntity entity, float tickDelta,
                            class_4587 matrices, class_4597 vertexConsumers, int light, int overlay) {
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            e.renderPhotoAlbumBlock(entity, tickDelta, matrices, vertexConsumers, light, overlay);
        }
    }
}
