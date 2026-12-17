package com.cncamera.shell;

import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.class_1799;
import net.minecraft.class_2378;
import net.minecraft.class_2561;
import net.minecraft.class_2960;
import net.minecraft.class_7923;
import net.minecraft.server.MinecraftServer;

import java.util.List;
import java.util.function.Supplier;

/**
 * Zero-dependency optional bridge to mc-cn-hub (F9).
 * When mc-cn-hub is installed, CIEN Camera integrates seamlessly with F9 and the unified hub tab.
 * When mc-cn-hub is NOT installed, CIEN Camera runs 100% standalone with its own Creative Tab!
 */
public final class CnHubCompat {
    private static final boolean HUB_LOADED = FabricLoader.getInstance().isModLoaded("cnhub");
    private static volatile boolean standaloneEnabled = true;

    private CnHubCompat() {}

    public static boolean isHubLoaded() {
        return HUB_LOADED;
    }

    public static boolean isEnabled(String modId) {
        if (HUB_LOADED) {
            return CnHubRealBridge.isEnabled(modId);
        }
        return standaloneEnabled;
    }

    public static void setEnabled(String modId, boolean enabled, MinecraftServer server, boolean broadcast) {
        standaloneEnabled = enabled;
        if (HUB_LOADED) {
            CnHubRealBridge.setEnabled(modId, enabled, server, broadcast);
        } else {
            CamHotEngine e = CamBridge.getEngine();
            if (e != null) {
                e.onHubEnabledChanged(enabled, server);
                if (!enabled && server != null) {
                    e.forceCleanupOnDisable(server);
                }
            }
        }
    }

    public static void registerMain(String modId, String displayName, String desc, int order,
                                    Supplier<List<class_1799>> creativeItems) {
        if (HUB_LOADED) {
            CnHubRealBridge.registerMain(modId, displayName, desc, order, creativeItems);
        } else {
            // Standalone mode: register CIEN Camera's own Creative Inventory Tab!
            class_2378.method_10230(
                    class_7923.field_44687,
                    new class_2960(modId, "main"),
                    FabricItemGroup.builder()
                            .method_47321(class_2561.method_43470(displayName))
                            .method_47320(() -> new class_1799(CamBridge.ITEM_CAMERA))
                            .method_47317((displayCtx, entries) -> {
                                for (class_1799 stack : creativeItems.get()) {
                                    entries.method_45420(stack);
                                }
                            })
                            .method_47324()
            );
        }
    }

    public static void registerClient() {
        if (HUB_LOADED) {
            CnHubRealBridge.registerClient();
        }
    }
}
