package com.cncamera.hot;

import com.cncamera.shell.CamBridge;
import com.google.gson.Gson;
import net.minecraft.class_1799;
import net.minecraft.class_2487;
import net.minecraft.class_2499;

import java.util.ArrayList;
import java.util.List;

/**
 * EXIF metadata for a captured photograph, stored in ItemStack NBT and JSON network payloads.
 */
public final class PhotoMetadata {
    public static final Gson GSON = new Gson();

    public String photoId = "";
    public String photographer = "";
    public String dateText = "";
    public String caption = "";
    public float focalMm = 35.0f;
    public float aperture = 5.6f;
    public String shutter = "1/250";
    public float ev = 0.0f;
    public String preset = "原片直出";
    public String aspectLabel = "3:2";
    public float aspectRatio = 1.5f;
    public int x, y, z;
    public String dimension = "主世界";
    public String shaderName = "原版";
    public String localHdPath = "";

    public String toJson() {
        return GSON.toJson(this);
    }

    public static PhotoMetadata fromJson(String json) {
        if (json == null || json.isBlank()) return new PhotoMetadata();
        try {
            PhotoMetadata m = GSON.fromJson(json, PhotoMetadata.class);
            return m != null ? m : new PhotoMetadata();
        } catch (Throwable t) {
            return new PhotoMetadata();
        }
    }

    public class_2487 toNbt() {
        class_2487 t = new class_2487();
        t.method_10582("id", photoId == null ? "" : photoId);
        t.method_10582("author", photographer == null ? "" : photographer);
        t.method_10582("date", dateText == null ? "" : dateText);
        t.method_10582("caption", caption == null ? "" : caption);
        t.method_10548("focal", focalMm);
        t.method_10548("aperture", aperture);
        t.method_10582("shutter", shutter == null ? "1/250" : shutter);
        t.method_10548("ev", ev);
        t.method_10582("preset", preset == null ? "原片直出" : preset);
        t.method_10582("aspectL", aspectLabel == null ? "3:2" : aspectLabel);
        t.method_10548("aspectR", aspectRatio <= 0.1f ? 1.5f : aspectRatio);
        t.method_10569("x", x);
        t.method_10569("y", y);
        t.method_10569("z", z);
        t.method_10582("dim", dimension == null ? "主世界" : dimension);
        t.method_10582("shader", shaderName == null ? "原版" : shaderName);
        t.method_10582("hd", localHdPath == null ? "" : localHdPath);
        return t;
    }

    public static PhotoMetadata fromNbt(class_2487 t) {
        PhotoMetadata m = new PhotoMetadata();
        if (t == null) return m;
        m.photoId = t.method_10558("id");
        m.photographer = t.method_10558("author");
        m.dateText = t.method_10558("date");
        m.caption = t.method_10558("caption");
        if (t.method_10545("focal")) m.focalMm = t.method_10583("focal");
        if (t.method_10545("aperture")) m.aperture = t.method_10583("aperture");
        if (t.method_10545("shutter")) m.shutter = t.method_10558("shutter");
        if (t.method_10545("ev")) m.ev = t.method_10583("ev");
        if (t.method_10545("preset")) m.preset = t.method_10558("preset");
        if (t.method_10545("aspectL")) m.aspectLabel = t.method_10558("aspectL");
        if (t.method_10545("aspectR")) m.aspectRatio = Math.max(0.5f, t.method_10583("aspectR"));
        m.x = t.method_10550("x");
        m.y = t.method_10550("y");
        m.z = t.method_10550("z");
        if (t.method_10545("dim")) m.dimension = t.method_10558("dim");
        if (t.method_10545("shader")) m.shaderName = t.method_10558("shader");
        if (t.method_10545("hd")) m.localHdPath = t.method_10558("hd");
        return m;
    }

    public class_1799 createPhotographStack() {
        class_1799 stack = new class_1799(CamBridge.ITEM_PHOTOGRAPH);
        class_2487 root = stack.method_7948();
        root.method_10566("PhotoMeta", toNbt());
        return stack;
    }

    public static PhotoMetadata readFromPhotograph(class_1799 stack) {
        if (stack == null || stack.method_7960()) return null;
        class_2487 root = stack.method_7969();
        if (root == null || !root.method_10545("PhotoMeta")) return null;
        PhotoMetadata m = fromNbt(root.method_10562("PhotoMeta"));
        return (m.photoId != null && !m.photoId.isBlank()) ? m : null;
    }

    // ---- Camera / SD Card / Album list helpers ----

    public static class_1799 getInsertedSdCard(class_1799 cameraStack) {
        if (cameraStack == null || cameraStack.method_7960()) return class_1799.field_8037;
        class_2487 root = cameraStack.method_7969();
        if (root == null || !root.method_10545("SdCard")) return class_1799.field_8037;
        return class_1799.method_7915(root.method_10562("SdCard"));
    }

    public static void setInsertedSdCard(class_1799 cameraStack, class_1799 sdCard) {
        if (cameraStack == null || cameraStack.method_7960()) return;
        class_2487 root = cameraStack.method_7948();
        if (sdCard == null || sdCard.method_7960()) {
            root.method_10551("SdCard");
        } else {
            class_2487 tag = new class_2487();
            sdCard.method_7953(tag);
            root.method_10566("SdCard", tag);
        }
    }

    public static List<PhotoMetadata> readPhotoList(class_1799 containerStack) {
        List<PhotoMetadata> out = new ArrayList<>();
        if (containerStack == null || containerStack.method_7960()) return out;
        // If this is a camera with an inserted SD card, read the SD card's photos!
        if (containerStack.method_7909() == CamBridge.ITEM_CAMERA) {
            class_1799 sd = getInsertedSdCard(containerStack);
            if (!sd.method_7960()) {
                return readPhotoListDirect(sd);
            }
        }
        return readPhotoListDirect(containerStack);
    }

    public static List<PhotoMetadata> readPhotoListDirect(class_1799 stack) {
        List<PhotoMetadata> out = new ArrayList<>();
        if (stack == null || stack.method_7960()) return out;
        class_2487 root = stack.method_7969();
        if (root == null || !root.method_10545("Photos")) return out;
        class_2499 list = root.method_10554("Photos", 10);
        for (int i = 0; i < list.size(); i++) {
            out.add(fromNbt(list.method_10602(i)));
        }
        return out;
    }

    public static void writePhotoList(class_1799 containerStack, List<PhotoMetadata> photos) {
        if (containerStack == null || containerStack.method_7960()) return;
        if (containerStack.method_7909() == CamBridge.ITEM_CAMERA) {
            class_1799 sd = getInsertedSdCard(containerStack);
            if (!sd.method_7960()) {
                writePhotoListDirect(sd, photos);
                setInsertedSdCard(containerStack, sd);
                return;
            }
        }
        writePhotoListDirect(containerStack, photos);
    }

    public static void writePhotoListDirect(class_1799 stack, List<PhotoMetadata> photos) {
        if (stack == null || stack.method_7960()) return;
        class_2487 root = stack.method_7948();
        class_2499 list = new class_2499();
        for (PhotoMetadata m : photos) {
            list.add(m.toNbt());
        }
        root.method_10566("Photos", list);
    }

    public static void appendPhoto(class_1799 containerStack, PhotoMetadata meta, int maxCapacity) {
        List<PhotoMetadata> list = readPhotoList(containerStack);
        list.removeIf(p -> p.photoId.equals(meta.photoId));
        list.add(0, meta); // newest first
        while (list.size() > maxCapacity) {
            list.remove(list.size() - 1);
        }
        writePhotoList(containerStack, list);
    }

    public static boolean deletePhoto(class_1799 containerStack, String photoId) {
        List<PhotoMetadata> list = readPhotoList(containerStack);
        boolean removed = list.removeIf(p -> p.photoId.equals(photoId));
        if (removed) writePhotoList(containerStack, list);
        return removed;
    }

    public static CameraSettings readCameraSettings(class_1799 cameraStack) {
        if (cameraStack == null || cameraStack.method_7960()) return new CameraSettings();
        class_2487 root = cameraStack.method_7969();
        if (root == null || !root.method_10545("CamSettings")) return new CameraSettings();
        return CameraSettings.fromNbt(root.method_10562("CamSettings"));
    }

    public static void writeCameraSettings(class_1799 cameraStack, CameraSettings settings) {
        if (cameraStack == null || cameraStack.method_7960() || settings == null) return;
        cameraStack.method_7948().method_10566("CamSettings", settings.toNbt());
    }
}
