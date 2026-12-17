package com.cncamera.shell;

import net.minecraft.class_1268;
import net.minecraft.class_1269;
import net.minecraft.class_1657;
import net.minecraft.class_1922;
import net.minecraft.class_1937;
import net.minecraft.class_2248;
import net.minecraft.class_2338;
import net.minecraft.class_2343;
import net.minecraft.class_2350;
import net.minecraft.class_2383;
import net.minecraft.class_2464;
import net.minecraft.class_2586;
import net.minecraft.class_265;
import net.minecraft.class_2680;
import net.minecraft.class_2689;
import net.minecraft.class_2753;
import net.minecraft.class_3726;
import net.minecraft.class_3965;
import net.minecraft.class_4970;

/**
 * Placeable Hardcover Travel Photo Album Block (centered on the block grid!).
 * Any player can right-click to open and browse its photos; breaking or Shift+Right-Clicking
 * returns the album with all photos intact.
 */
public class PhotoAlbumBlock extends class_2248 implements class_2343 {
    public static final class_2753 FACING = class_2383.field_11177;

    private static final class_265 SHAPE_NS = class_2248.method_9541(3.0, 0.0, 2.0, 13.0, 2.4, 14.0);
    private static final class_265 SHAPE_EW = class_2248.method_9541(2.0, 0.0, 3.0, 14.0, 2.4, 13.0);

    public PhotoAlbumBlock(class_4970.class_2251 settings) {
        super(settings);
        this.method_9590(this.field_10647.method_11664().method_11657(FACING, class_2350.field_11043));
    }

    @Override
    protected void method_9515(class_2689.class_2690<class_2248, class_2680> builder) {
        builder.method_11667(FACING);
    }

    @Override
    public class_265 method_9530(class_2680 state, class_1922 world, class_2338 pos, class_3726 context) {
        class_2350 dir = state.method_11654(FACING);
        return (dir == class_2350.field_11034 || dir == class_2350.field_11039) ? SHAPE_EW : SHAPE_NS;
    }

    @Override
    public class_2464 method_9604(class_2680 state) {
        // Rendered via PhotoAlbumBlockEntityRenderer with our 3D Blender album_mc.obj model!
        return class_2464.field_11455;
    }

    @Override
    public class_2586 method_10123(class_2338 pos, class_2680 state) {
        return new PhotoAlbumBlockEntity(pos, state);
    }

    @Override
    public class_1269 method_9534(class_2680 state, class_1937 world, class_2338 pos,
                                  class_1657 player, class_1268 hand, class_3965 hit) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return class_1269.field_5811;
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            return e.onPhotoAlbumBlockUse(state, world, pos, player, hand);
        }
        return class_1269.field_5811;
    }

    @Override
    public class_2680 method_9576(class_1937 world, class_2338 pos, class_2680 state, class_1657 player) {
        if (!world.field_9236) {
            CamHotEngine e = CamBridge.getEngine();
            if (e != null) {
                e.onPhotoAlbumBlockBreak(world, pos, state, player);
            }
        }
        return super.method_9576(world, pos, state, player);
    }
}
