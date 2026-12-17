package com.cncamera.shell;

import com.cncamera.shell.CnHubCompat;
import net.minecraft.class_1268;
import net.minecraft.class_1269;
import net.minecraft.class_1282;
import net.minecraft.class_1297;
import net.minecraft.class_1299;
import net.minecraft.class_1657;
import net.minecraft.class_1799;
import net.minecraft.class_1937;
import net.minecraft.class_2350;
import net.minecraft.class_238;
import net.minecraft.class_2487;
import net.minecraft.class_2940;
import net.minecraft.class_2943;
import net.minecraft.class_2945;

/**
 * Multi-block resizable wall photo frame (1x1 up to 4x4, wood/dark/gold/frameless styles).
 */
public class PhotoFrameEntity extends class_1297 {
    public static final class_2940<class_2350> FACING =
            class_2945.method_12791(PhotoFrameEntity.class, class_2943.field_13321);
    public static final class_2940<Integer> FRAME_W =
            class_2945.method_12791(PhotoFrameEntity.class, class_2943.field_13327);
    public static final class_2940<Integer> FRAME_H =
            class_2945.method_12791(PhotoFrameEntity.class, class_2943.field_13327);
    public static final class_2940<Integer> FRAME_STYLE =
            class_2945.method_12791(PhotoFrameEntity.class, class_2943.field_13327);
    public static final class_2940<class_1799> PHOTO_STACK =
            class_2945.method_12791(PhotoFrameEntity.class, class_2943.field_13322);
    public static final class_2940<Integer> ROTATION_QUARTER =
            class_2945.method_12791(PhotoFrameEntity.class, class_2943.field_13327);
    public static final class_2940<Boolean> GALLERY_GLOW =
            class_2945.method_12791(PhotoFrameEntity.class, class_2943.field_13323);

    public PhotoFrameEntity(class_1299<? extends PhotoFrameEntity> type, class_1937 world) {
        super(type, world);
    }

    @Override
    protected void method_5693() {
        this.field_6011.method_12784(FACING, class_2350.field_11043);
        this.field_6011.method_12784(FRAME_W, 1);
        this.field_6011.method_12784(FRAME_H, 1);
        this.field_6011.method_12784(FRAME_STYLE, 0);
        this.field_6011.method_12784(PHOTO_STACK, class_1799.field_8037);
        this.field_6011.method_12784(ROTATION_QUARTER, 0);
        this.field_6011.method_12784(GALLERY_GLOW, false);
    }

    public class_2350 getFacingDir() {
        return this.field_6011.method_12789(FACING);
    }

    public void setFacingDir(class_2350 dir) {
        if (dir == null) dir = class_2350.field_11043;
        this.field_6011.method_12778(FACING, dir);
        refreshFrameBox();
    }

    public int getFrameWidth() {
        return Math.max(1, Math.min(4, this.field_6011.method_12789(FRAME_W)));
    }

    public void setFrameWidth(int w) {
        this.field_6011.method_12778(FRAME_W, Math.max(1, Math.min(4, w)));
        refreshFrameBox();
    }

    public int getFrameHeight() {
        return Math.max(1, Math.min(4, this.field_6011.method_12789(FRAME_H)));
    }

    public void setFrameHeight(int h) {
        this.field_6011.method_12778(FRAME_H, Math.max(1, Math.min(4, h)));
        refreshFrameBox();
    }

    public int getFrameStyle() {
        return Math.max(0, Math.min(3, this.field_6011.method_12789(FRAME_STYLE)));
    }

    public void setFrameStyle(int style) {
        this.field_6011.method_12778(FRAME_STYLE, ((style % 4) + 4) % 4);
    }

    public class_1799 getPhotoStack() {
        return this.field_6011.method_12789(PHOTO_STACK);
    }

    public void setPhotoStack(class_1799 stack) {
        this.field_6011.method_12778(PHOTO_STACK, stack == null ? class_1799.field_8037 : stack.method_7972());
    }

    public int getRotationQuarter() {
        return ((this.field_6011.method_12789(ROTATION_QUARTER) % 4) + 4) % 4;
    }

    public void setRotationQuarter(int q) {
        this.field_6011.method_12778(ROTATION_QUARTER, ((q % 4) + 4) % 4);
    }

    public boolean isGalleryGlow() {
        return Boolean.TRUE.equals(this.field_6011.method_12789(GALLERY_GLOW));
    }

    public void setGalleryGlow(boolean glow) {
        this.field_6011.method_12778(GALLERY_GLOW, glow);
    }

    public void refreshFrameBox() {
        this.method_5857(computeFrameBox(this.method_23317(), this.method_23318(), this.method_23321()));
    }

    @Override
    public void method_5674(class_2940<?> data) {
        super.method_5674(data);
        if (FACING.equals(data) || FRAME_W.equals(data) || FRAME_H.equals(data)) {
            refreshFrameBox();
        }
    }

    @Override
    protected class_238 method_33332() {
        return computeFrameBox(this.method_23317(), this.method_23318(), this.method_23321());
    }

    private class_238 computeFrameBox(double cx, double cy, double cz) {
        double hw = getFrameWidth() * 0.5;
        double hh = getFrameHeight() * 0.5;
        double thick = 0.06;
        class_2350 dir = getFacingDir();
        if (dir == class_2350.field_11043 || dir == class_2350.field_11035) { // NORTH / SOUTH
            return new class_238(cx - hw, cy - hh, cz - thick, cx + hw, cy + hh, cz + thick);
        } else if (dir == class_2350.field_11034 || dir == class_2350.field_11039) { // EAST / WEST
            return new class_238(cx - thick, cy - hh, cz - hw, cx + thick, cy + hh, cz + hw);
        } else { // UP / DOWN
            return new class_238(cx - hw, cy - thick, cz - hh, cx + hw, cy + thick, cz + hh);
        }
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
            return e.onPhotoFrameInteract(this, player, hand);
        }
        return class_1269.field_5811;
    }

    @Override
    public boolean method_5643(class_1282 source, float amount) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return false;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            return e.onPhotoFrameDamage(this, source, amount);
        }
        return false;
    }

    @Override
    protected void method_5749(class_2487 nbt) {
        int dirId = nbt.method_10550("Facing");
        class_2350 d = class_2350.method_10143(dirId);
        setFacingDir(d);
        setFrameWidth(nbt.method_10545("FrameW") ? nbt.method_10550("FrameW") : 1);
        setFrameHeight(nbt.method_10545("FrameH") ? nbt.method_10550("FrameH") : 1);
        setFrameStyle(nbt.method_10550("FrameStyle"));
        setRotationQuarter(nbt.method_10550("RotQ"));
        setGalleryGlow(nbt.method_10577("GalleryGlow"));
        if (nbt.method_10545("Photo")) {
            setPhotoStack(class_1799.method_7915(nbt.method_10562("Photo")));
        }
        refreshFrameBox();
    }

    @Override
    protected void method_5652(class_2487 nbt) {
        nbt.method_10569("Facing", getFacingDir().method_10146());
        nbt.method_10569("FrameW", getFrameWidth());
        nbt.method_10569("FrameH", getFrameHeight());
        nbt.method_10569("FrameStyle", getFrameStyle());
        nbt.method_10569("RotQ", getRotationQuarter());
        nbt.method_10556("GalleryGlow", isGalleryGlow());
        class_1799 photo = getPhotoStack();
        if (!photo.method_7960()) {
            class_2487 pt = new class_2487();
            photo.method_7953(pt);
            nbt.method_10566("Photo", pt);
        }
    }
}
