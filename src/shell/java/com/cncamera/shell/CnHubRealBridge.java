package com.cncamera.shell;

import com.cnhub.api.CnHubApi;
import net.minecraft.class_1799;
import net.minecraft.class_310;
import net.minecraft.server.MinecraftServer;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.function.Supplier;

/**
 * Isolated class referencing CnHubApi — ONLY loaded by JVM when mc-cn-hub is actually present!
 */
final class CnHubRealBridge {
    private CnHubRealBridge() {}

    static boolean isEnabled(String modId) {
        return CnHubApi.isEnabled(modId);
    }

    static void setEnabled(String modId, boolean enabled, MinecraftServer server, boolean broadcast) {
        CnHubApi.setEnabled(modId, enabled, server, broadcast);
    }

    static void registerMain(String modId, String displayName, String desc, int order,
                             Supplier<List<class_1799>> creativeItems) {
        CnHubApi.registerMod(new CnHubApi.ModDescriptor(
                modId,
                displayName,
                desc,
                CnHubApi.ModCategory.GAMEPLAY,
                order,
                true,
                (enabled, server) -> {
                    CamHotEngine e = CamBridge.getEngine();
                    if (e != null) {
                        e.onHubEnabledChanged(enabled, server);
                        if (!enabled && server != null) {
                            e.forceCleanupOnDisable(server);
                        }
                    }
                }
        ));
        CnHubApi.registerCreativeItems(modId, displayName, order, creativeItems);
    }

    static void registerClient() {
        CnHubApi.bindClientKey(CamBridge.MOD_ID, "CIEN 相机调参拨盘/配置台", GLFW.GLFW_KEY_F6, () -> CamBridge.KEY_DIAL_CONFIG);
        CnHubApi.bindClientKey(CamBridge.MOD_ID, "机内相册回放", GLFW.GLFW_KEY_RIGHT_BRACKET, () -> CamBridge.KEY_GALLERY);
        CnHubApi.bindClientKey(CamBridge.MOD_ID, "切换手持自拍", GLFW.GLFW_KEY_LEFT_BRACKET, () -> CamBridge.KEY_SELFIE);
        CnHubApi.bindClientKey(CamBridge.MOD_ID, "遥控三脚架快门", GLFW.GLFW_KEY_BACKSLASH, () -> CamBridge.KEY_REMOTE_SHUTTER);
        CnHubApi.setClientMenuOpener(CamBridge.MOD_ID, () -> {
            class_310 mc = class_310.method_1551();
            CamHotEngine e = CamBridge.getEngine();
            if (mc != null && e != null) {
                mc.method_1507(e.createConfigScreen(mc.field_1755));
            }
        });
    }
}
