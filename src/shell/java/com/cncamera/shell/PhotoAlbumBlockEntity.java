package com.cncamera.shell;

import net.minecraft.class_1799;
import net.minecraft.class_2338;
import net.minecraft.class_2487;
import net.minecraft.class_2586;
import net.minecraft.class_2596;
import net.minecraft.class_2602;
import net.minecraft.class_2622;
import net.minecraft.class_2680;

/**
 * BlockEntity holding the placed Hardcover Photo Album ItemStack (with all photos synced to clients).
 */
public class PhotoAlbumBlockEntity extends class_2586 {
    private class_1799 albumStack = new class_1799(CamBridge.ITEM_PHOTO_ALBUM);

    public PhotoAlbumBlockEntity(class_2338 pos, class_2680 state) {
        super(CamBridge.BE_PHOTO_ALBUM, pos, state);
    }

    public class_1799 getAlbumStack() {
        if (albumStack == null || albumStack.method_7960()) {
            albumStack = new class_1799(CamBridge.ITEM_PHOTO_ALBUM);
        }
        return albumStack;
    }

    public void setAlbumStack(class_1799 stack) {
        this.albumStack = (stack == null || stack.method_7960())
                ? new class_1799(CamBridge.ITEM_PHOTO_ALBUM)
                : stack.method_7972();
        this.method_5431(); // markDirty
        if (this.field_11863 != null && !this.field_11863.field_9236) {
            class_2680 st = this.method_11010();
            this.field_11863.method_8413(this.field_11867, st, st, 3);
        }
    }

    @Override
    protected void method_11007(class_2487 nbt) {
        super.method_11007(nbt);
        class_1799 s = getAlbumStack();
        if (!s.method_7960()) {
            nbt.method_10566("Album", s.method_7953(new class_2487()));
        }
    }

    @Override
    public void method_11014(class_2487 nbt) {
        super.method_11014(nbt);
        if (nbt.method_10545("Album")) {
            this.albumStack = class_1799.method_7915(nbt.method_10562("Album"));
        }
    }

    @Override
    public class_2487 method_16887() {
        return this.method_38244();
    }

    @Override
    public class_2596<class_2602> method_38235() {
        return class_2622.method_38585(this);
    }
}
