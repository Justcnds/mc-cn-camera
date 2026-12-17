package com.cncamera.shell;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.class_1299;
import net.minecraft.class_1311;
import net.minecraft.class_1792;
import net.minecraft.class_1799;
import net.minecraft.class_2168;
import net.minecraft.class_2170;
import net.minecraft.class_2378;
import net.minecraft.class_2540;
import net.minecraft.class_2561;
import net.minecraft.class_2960;
import net.minecraft.class_304;
import net.minecraft.class_310;
import net.minecraft.class_3222;
import net.minecraft.class_3414;
import net.minecraft.class_3675;
import net.minecraft.class_4970;
import net.minecraft.class_5616;
import net.minecraft.class_7923;
import net.minecraft.server.MinecraftServer;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Static Fabric Shell for CIEN Camera ("CIEN 相机").
 */
public class CamShellMod implements ModInitializer, ClientModInitializer {
    private static boolean mainInit = false;
    private static boolean clientInit = false;
    private static int autoWatchTicks = 0;
    private static long lastKnownHotMtime = 0L;
    private static ChildFirstHotLoader currentLoader = null;

    @Override
    public void onInitialize() {
        if (mainInit) return;
        mainInit = true;

        registerItemsAndEntities();
        registerSounds();

        CnHubCompat.registerMain(
                CamBridge.MOD_ID,
                CamBridge.DISPLAY_NAME,
                "光影兼容微单·景深/慢门/自拍/三脚架",
                80,
                () -> List.of(
                        new class_1799(CamBridge.ITEM_CAMERA),
                        new class_1799(CamBridge.ITEM_SD_CARD),
                        new class_1799(CamBridge.ITEM_TRIPOD),
                        new class_1799(CamBridge.ITEM_PHOTO_ALBUM)
                )
        );

        CommandRegistrationCallback.EVENT.register((dispatcher, reg, env) -> {
            registerRoot(dispatcher, "cam");
            registerRoot(dispatcher, "cncam");
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> server.execute(() -> {
            CamHotEngine e = CamBridge.getEngine();
            if (e != null) e.onPlayerJoin(handler.field_14140);
        }));

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> server.execute(() -> {
            CamHotEngine e = CamBridge.getEngine();
            if (e != null) e.onPlayerDisconnect(handler.field_14140);
        }));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            checkAutoHotReload(server);
            if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
            CamHotEngine e = CamBridge.getEngine();
            if (e != null) e.onServerTick(server);
        });

        ServerPlayNetworking.registerGlobalReceiver(CamBridge.C2S_ACTION, (server, player, handler, buf, sender) -> {
            String action = buf.method_19772();
            String payload = buf.method_19772();
            server.execute(() -> {
                if (!CnHubCompat.isEnabled(CamBridge.MOD_ID) && !"toggle_mod".equals(action)) return;
                CamHotEngine e = CamBridge.getEngine();
                if (e != null) e.onServerReceiveAction(player, action, payload);
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(CamBridge.C2S_PHOTO_CHUNK, (server, player, handler, buf, sender) -> {
            String photoId = buf.method_19772();
            int chunkIndex = buf.method_10816();
            int totalChunks = buf.method_10816();
            byte[] data = buf.method_10795();
            String metaJson = buf.method_19772();
            server.execute(() -> {
                if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
                CamHotEngine e = CamBridge.getEngine();
                if (e != null) e.onServerReceivePhotoChunk(player, photoId, chunkIndex, totalChunks, data, metaJson);
            });
        });

        ensureHotEngineLoaded("shell-main-init");
    }

    @Override
    public void onInitializeClient() {
        if (clientInit) return;
        clientInit = true;

        CamBridge.KEY_DIAL_CONFIG = KeyBindingHelper.registerKeyBinding(new class_304(
                "key.cncamera.dial_config", class_3675.class_307.field_1668, GLFW.GLFW_KEY_F6, "category.cncamera"));
        CamBridge.KEY_GALLERY = KeyBindingHelper.registerKeyBinding(new class_304(
                "key.cncamera.gallery", class_3675.class_307.field_1668, GLFW.GLFW_KEY_RIGHT_BRACKET, "category.cncamera"));
        CamBridge.KEY_SELFIE = KeyBindingHelper.registerKeyBinding(new class_304(
                "key.cncamera.selfie", class_3675.class_307.field_1668, GLFW.GLFW_KEY_LEFT_BRACKET, "category.cncamera"));
        CamBridge.KEY_REMOTE_SHUTTER = KeyBindingHelper.registerKeyBinding(new class_304(
                "key.cncamera.remote_shutter", class_3675.class_307.field_1668, GLFW.GLFW_KEY_BACKSLASH, "category.cncamera"));

        CnHubCompat.registerClient();

        EntityRendererRegistry.register(CamBridge.ENTITY_TRIPOD, TripodShellRenderer::new);
        EntityRendererRegistry.register(CamBridge.ENTITY_PHOTO_FRAME, PhotoFrameShellRenderer::new);
        EntityRendererRegistry.register(CamBridge.ENTITY_PHOTO_ALBUM, PhotoAlbumShellRenderer::new);
        BlockEntityRendererRegistry.register(CamBridge.BE_PHOTO_ALBUM, PhotoAlbumBlockEntityRenderer::new);

        ClientPlayNetworking.registerGlobalReceiver(CamBridge.S2C_ACTION, (client, handler, buf, sender) -> {
            String action = buf.method_19772();
            String payload = buf.method_19772();
            client.execute(() -> {
                CamHotEngine e = CamBridge.getEngine();
                if (e != null) e.onClientReceiveAction(action, payload);
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(CamBridge.S2C_PHOTO_CHUNK, (client, handler, buf, sender) -> {
            String photoId = buf.method_19772();
            int chunkIndex = buf.method_10816();
            int totalChunks = buf.method_10816();
            byte[] data = buf.method_10795();
            client.execute(() -> {
                CamHotEngine e = CamBridge.getEngine();
                if (e != null) e.onClientReceivePhotoChunk(photoId, chunkIndex, totalChunks, data);
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(CamBridge.S2C_HOT_RELOAD, (client, handler, buf, sender) -> {
            String reason = buf.method_19772();
            client.execute(() -> {
                reloadHotEngine("s2c:" + reason);
                CamHotEngine e = CamBridge.getEngine();
                if (e != null) e.reloadTexturesFromDisk();
            });
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
            CamHotEngine e = CamBridge.getEngine();
            if (e != null) e.onClientTick();
        });

        HudRenderCallback.EVENT.register((drawContext, tickDelta) -> {
            if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) return;
            CamHotEngine e = CamBridge.getEngine();
            if (e != null) e.onHudRender(drawContext, tickDelta);
        });

        ensureHotEngineLoaded("shell-client-init");
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            class_310 mc = class_310.method_1551();
            if (mc != null) mc.execute(e::reloadTexturesFromDisk);
        }
    }

    private void registerItemsAndEntities() {
        CamBridge.ITEM_CAMERA = class_2378.method_10230(
                class_7923.field_41178,
                new class_2960(CamBridge.MOD_ID, "mirrorless_camera"),
                new CamItem("camera", new class_1792.class_1793().method_7889(1))
        );
        CamBridge.ITEM_SD_CARD = class_2378.method_10230(
                class_7923.field_41178,
                new class_2960(CamBridge.MOD_ID, "sd_card"),
                new CamItem("sd_card", new class_1792.class_1793().method_7889(1))
        );
        CamBridge.ITEM_PHOTOGRAPH = class_2378.method_10230(
                class_7923.field_41178,
                new class_2960(CamBridge.MOD_ID, "photograph"),
                new CamItem("photograph", new class_1792.class_1793().method_7889(16))
        );
        CamBridge.ITEM_PHOTO_ALBUM = class_2378.method_10230(
                class_7923.field_41178,
                new class_2960(CamBridge.MOD_ID, "photo_album"),
                new CamItem("photo_album", new class_1792.class_1793().method_7889(1))
        );
        CamBridge.ITEM_TRIPOD = class_2378.method_10230(
                class_7923.field_41178,
                new class_2960(CamBridge.MOD_ID, "tripod"),
                new CamItem("tripod", new class_1792.class_1793().method_7889(8))
        );
        CamBridge.ITEM_PHOTO_FRAME = class_2378.method_10230(
                class_7923.field_41178,
                new class_2960(CamBridge.MOD_ID, "photo_frame"),
                new CamItem("photo_frame", new class_1792.class_1793().method_7889(16))
        );

        CamBridge.ENTITY_TRIPOD = class_2378.method_10230(
                class_7923.field_41177,
                new class_2960(CamBridge.MOD_ID, "tripod"),
                class_1299.class_1300.<TripodEntity>method_5903(TripodEntity::new, class_1311.field_17715)
                        .method_17687(0.65f, 1.35f)
                        .method_27299(8)
                        .method_27300(2)
                        .method_5905(null)
        );
        CamBridge.ENTITY_PHOTO_FRAME = class_2378.method_10230(
                class_7923.field_41177,
                new class_2960(CamBridge.MOD_ID, "photo_frame"),
                class_1299.class_1300.<PhotoFrameEntity>method_5903(PhotoFrameEntity::new, class_1311.field_17715)
                        .method_17687(0.5f, 0.5f)
                        .method_27299(10)
                        .method_27300(5)
                        .method_5905(null)
        );
        CamBridge.ENTITY_PHOTO_ALBUM = class_2378.method_10230(
                class_7923.field_41177,
                new class_2960(CamBridge.MOD_ID, "photo_album"),
                class_1299.class_1300.<PhotoAlbumEntity>method_5903(PhotoAlbumEntity::new, class_1311.field_17715)
                        .method_17687(0.52f, 0.14f)
                        .method_27299(8)
                        .method_27300(4)
                        .method_5905(null)
        );
        CamBridge.BLOCK_PHOTO_ALBUM = class_2378.method_10230(
                class_7923.field_41175,
                new class_2960(CamBridge.MOD_ID, "photo_album"),
                new PhotoAlbumBlock(class_4970.class_2251.method_9637().method_9632(0.4f).method_22488())
        );
        CamBridge.BE_PHOTO_ALBUM = class_2378.method_10230(
                class_7923.field_41181,
                new class_2960(CamBridge.MOD_ID, "photo_album"),
                FabricBlockEntityTypeBuilder.create(PhotoAlbumBlockEntity::new, CamBridge.BLOCK_PHOTO_ALBUM).build()
        );
    }

    private void registerSounds() {
        CamBridge.SOUND_SHUTTER = registerSound("shutter_click");
        CamBridge.SOUND_FOCUS_BEEP = registerSound("focus_beep");
        CamBridge.SOUND_TIMER_TICK = registerSound("timer_tick");
        CamBridge.SOUND_FLASH_POP = registerSound("flash_pop");
        CamBridge.SOUND_ZOOM = registerSound("zoom_motor");
        CamBridge.SOUND_DIAL_TICK = registerSound("dial_tick");
        CamBridge.SOUND_CAMERA_POWER = registerSound("camera_power");
        CamBridge.SOUND_SELFIE_SWIVEL = registerSound("selfie_swivel");
        CamBridge.SOUND_APERTURE_CLICK = registerSound("aperture_click");
        CamBridge.SOUND_PHOTO_PRINT = registerSound("photo_print");
    }

    private static class_3414 registerSound(String path) {
        class_2960 id = new class_2960(CamBridge.MOD_ID, path);
        return class_2378.method_10230(class_7923.field_41172, id, class_3414.method_47908(id));
    }

    private void registerRoot(CommandDispatcher<class_2168> dispatcher, String root) {
        dispatcher.register(class_2170.method_9247(root)
                .executes(ctx -> dispatchCmd(ctx, "help", ""))
                .then(class_2170.method_9247("reload").executes(ctx -> {
                    boolean ok = reloadHotEngine("cmd-reload");
                    MinecraftServer srv = ctx.getSource().method_9211();
                    if (srv != null) {
                        for (class_3222 p : srv.method_3760().method_14571()) {
                            class_2540 buf = PacketByteBufs.create();
                            buf.method_10814("cmd-reload");
                            ServerPlayNetworking.send(p, CamBridge.S2C_HOT_RELOAD, buf);
                        }
                    }
                    ctx.getSource().method_9226(() -> class_2561.method_43470(
                            ok ? "§a[CIEN 相机] 热引擎与贴图已零重启重载成功！"
                               : "§c[CIEN 相机] 热引擎重载失败，请查看日志。"), false);
                    return ok ? 1 : 0;
                }))
                .then(class_2170.method_9244("sub", StringArgumentType.word())
                        .executes(ctx -> dispatchCmd(ctx, StringArgumentType.getString(ctx, "sub"), ""))
                        .then(class_2170.method_9244("arg", StringArgumentType.greedyString())
                                .executes(ctx -> dispatchCmd(ctx,
                                        StringArgumentType.getString(ctx, "sub"),
                                        StringArgumentType.getString(ctx, "arg"))))));
    }

    private int dispatchCmd(CommandContext<class_2168> ctx, String sub, String arg) {
        CamHotEngine e = CamBridge.getEngine();
        if (e == null) return 0;
        class_3222 sender = null;
        try {
            sender = ctx.getSource().method_44023();
        } catch (Throwable ignored) {}
        return e.executeCommand(sender, ctx.getSource().method_9211(), sub, arg);
    }

    private static void checkAutoHotReload(MinecraftServer server) {
        if (++autoWatchTicks < 40) return;
        autoWatchTicks = 0;
        File devJar = new File("E:\\cursorProject\\mc-cn-camera\\build\\libs\\mc-cn-camera-hot.jar");
        if (devJar.isFile()) {
            long mtime = devJar.lastModified();
            if (lastKnownHotMtime > 0 && mtime > lastKnownHotMtime) {
                if (reloadHotEngine("auto-watch")) {
                    for (class_3222 p : server.method_3760().method_14571()) {
                        class_2540 buf = PacketByteBufs.create();
                        buf.method_10814("auto-watch");
                        ServerPlayNetworking.send(p, CamBridge.S2C_HOT_RELOAD, buf);
                    }
                }
            }
        }
    }

    public static synchronized boolean ensureHotEngineLoaded(String reason) {
        if (CamBridge.getEngine() != null) return true;
        return reloadHotEngine(reason);
    }

    public static synchronized boolean reloadHotEngine(String reason) {
        try {
            Path srcJar = resolveHotJarPath();
            if (srcJar == null || !Files.isRegularFile(srcJar)) {
                System.err.println("[CnCamera] Hot JAR not found!");
                return false;
            }
            lastKnownHotMtime = Files.getLastModifiedTime(srcJar).toMillis();
            Path tmpDir = FabricLoader.getInstance().getConfigDir().resolve("cncamera").resolve("hot-cache");
            Files.createDirectories(tmpDir);
            Path copy = tmpDir.resolve("hot-" + System.currentTimeMillis() + ".jar");
            Files.copy(srcJar, copy, StandardCopyOption.REPLACE_EXISTING);

            CamHotEngine old = CamBridge.getEngine();
            if (old != null) {
                try { old.onHotUnloading(); } catch (Throwable ignored) {}
            }
            ChildFirstHotLoader oldLoader = currentLoader;
            ChildFirstHotLoader loader = new ChildFirstHotLoader(
                    new URL[]{copy.toUri().toURL()},
                    CamShellMod.class.getClassLoader()
            );
            Class<?> cls = loader.loadClass("com.cncamera.hot.CamHotEngineImpl");
            CamHotEngine next = (CamHotEngine) cls.getDeclaredConstructor().newInstance();
            CamBridge.setEngine(next);
            currentLoader = loader;
            next.onHotLoaded(reason);

            if (oldLoader != null) {
                // Defer closing old ChildFirstHotLoader by 2.5s so any in-flight render frame finishes cleanly
                // without hitting transient ClassNotFoundException on inner classes!
                final ChildFirstHotLoader toClose = oldLoader;
                Thread cleaner = new Thread(() -> {
                    try { Thread.sleep(2500L); } catch (InterruptedException ignored) {}
                    try { toClose.close(); } catch (Throwable ignored) {}
                    pruneOldHotCacheJars(tmpDir, copy);
                }, "CnCamera-HotLoaderCleanup");
                cleaner.setDaemon(true);
                cleaner.start();
            }
            System.out.println("[CnCamera] Loaded hot engine (" + reason + ") from " + srcJar);
            return true;
        } catch (Throwable t) {
            System.err.println("[CnCamera] Failed loading hot engine: " + t.getMessage());
            t.printStackTrace();
            return false;
        }
    }

    private static void pruneOldHotCacheJars(Path tmpDir, Path activeCopy) {
        try (var stream = Files.list(tmpDir)) {
            long cutoff = System.currentTimeMillis() - 10L * 60L * 1000L;
            stream.filter(p -> p.getFileName().toString().startsWith("hot-") && p.getFileName().toString().endsWith(".jar"))
                    .forEach(p -> {
                        if (p.equals(activeCopy)) return;
                        try {
                            if (Files.getLastModifiedTime(p).toMillis() < cutoff) {
                                Files.deleteIfExists(p);
                            }
                        } catch (Throwable ignored) {}
                    });
        } catch (Throwable ignored) {}
    }

    private static Path resolveHotJarPath() {
        Path devJar = Path.of("E:\\cursorProject\\mc-cn-camera\\build\\libs\\mc-cn-camera-hot.jar");
        if (Files.isRegularFile(devJar)) return devJar;

        Path cfgJar = FabricLoader.getInstance().getConfigDir().resolve("cncamera").resolve("mc-cn-camera-hot.jar");
        try (InputStream is = CamShellMod.class.getResourceAsStream("/hot-bundle/mc-cn-camera-hot.jar")) {
            if (is != null) {
                Files.createDirectories(cfgJar.getParent());
                Files.copy(is, cfgJar, StandardCopyOption.REPLACE_EXISTING);
                return cfgJar;
            }
        } catch (Throwable t) {
            System.err.println("[CnCamera] Failed extracting bundled hot.jar: " + t.getMessage());
        }
        return Files.isRegularFile(cfgJar) ? cfgJar : null;
    }
}
