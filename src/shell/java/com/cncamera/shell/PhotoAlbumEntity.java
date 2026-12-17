package com.cncamera.shell;

import net.minecraft.class_1268;
import net.minecraft.class_1269;
import net.minecraft.class_1282;
import net.minecraft.class_1297;
import net.minecraft.class_1299;
import net.minecraft.class_1657;
import net.minecraft.class_1799;
import net.minecraft.class_1937;
import net.minecraft.class_2487;
import net.minecraft.class_2940;
import net.minecraft.class_2943;
import net.minecraft.class_2945;

/**
 * Placeable Hardcover Travel Photo Album Entity.
 * Placed via Shift + Right-Click on any surface; ANY player can right-click to open & browse photos!
 */
public class PhotoAlbumEntity extends class_1297 {
    public static final class_2940<class_1799> ALBUM_STACK =
            class_2945.method_12791(PhotoAlbumEntity.class, class_2943.field_13322);
    public static final class_2940<Float> PLACED_YAW =
            class_2945.method_12791(PhotoAlbumEntity.class, class_2943.field_13320);

    public PhotoAlbumEntity(class_1299<? extends PhotoAlbumEntity> type, class_1937 world) {
        super(type, world);
    }

    @Override
    protected void method_5693() {
        this.field_6011.method_12784(ALBUM_STACK, class_1799.field_8037);
        this.field_6011.method_12784(PLACED_YAW, 0.0f);
    }

    public class_1799 getAlbumStack() {
        return this.field_6011.method_12789(ALBUM_STACK);
    }

    public void setAlbumStack(class_1799 stack) {
        this.field_6011.method_12778(ALBUM_STACK, stack == null ? class_1799.field_8037 : stack.method_7972());
    }

    public float getPlacedYaw() {
        return this.field_6011.method_12789(PLACED_YAW);
    }

    public void setPlacedYaw(float yaw) {
        this.field_6011.method_12778(PLACED_YAW, yaw);
        this.method_36456(yaw);
    }

    @Override
    public boolean method_5863() {
        return !this.method_31481();
    }

    @Override
    public class_1269 method_5688(class_1657 player, class_1268 hand) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return class_1269.field_5811;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            return e.onPhotoAlbumInteract(this, player, hand);
        }
        return class_1269.field_5811;
    }

    @Override
    public boolean method_5643(class_1282 source, float amount) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return false;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            return e.onPhotoAlbumDamage(this, source, amount);
        }
        return false;
    }

    @Override
    protected void method_5749(class_2487 nbt) {
        if (nbt.method_10545("Album")) {
            setAlbumStack(class_1799.method_7915(nbt.method_10562("Album")));
        }
        if (nbt.method_10545("PlacedYaw")) {
            setPlacedYaw(nbt.method_10583("PlacedYaw"));
        }
    }

    @Override
    protected void method_5652(class_2487 nbt) {
        class_1799 s = getAlbumStack();
        if (!s.method_7960()) {
            nbt.method_10566("Album", s.method_7953(new class_2487()));
        }
        nbt.method_10548("PlacedYaw", getPlacedYaw());
    }
}
