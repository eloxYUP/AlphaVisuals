package ru.alphavisuals;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;
import ru.alphavisuals.config.ConfigManager;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.TargetManager;
import ru.alphavisuals.core.VisualModule;
import ru.alphavisuals.gui.AlphaClickGuiScreen;
import ru.alphavisuals.hud.HudManager;
import ru.alphavisuals.hud.HudOverlay;
import ru.alphavisuals.music.MusicManager;
import ru.alphavisuals.music.WindowsMediaBridge;
import ru.alphavisuals.utilities.AutoLeaveHandler;
import ru.alphavisuals.utilities.DiscordRpcManager;
import ru.alphavisuals.utilities.AutoSwapHandler;
import ru.alphavisuals.utilities.GpsManager;
import ru.alphavisuals.visuals.AngelHaloRenderer;
import ru.alphavisuals.visuals.AngelWingsRenderer;
import ru.alphavisuals.visuals.BlockOverlayRenderer;
import ru.alphavisuals.visuals.ChinaHatRenderer;
import ru.alphavisuals.visuals.DemonHeadRenderer;
import ru.alphavisuals.visuals.DemonWingsRenderer;
import ru.alphavisuals.visuals.DragonHeadRenderer;
import ru.alphavisuals.visuals.DragonWingsRenderer;
import ru.alphavisuals.visuals.JumpCirclesRenderer;
import ru.alphavisuals.visuals.LightningRenderer;
import ru.alphavisuals.visuals.PetsRenderer;
import ru.alphavisuals.visuals.TargetArrayRenderer;
import ru.alphavisuals.visuals.ZoomHandler;
import ru.alphavisuals.network.CosmeticsSync;
import ru.alphavisuals.visuals.OnlineCosmeticsRenderer;

import java.util.HashMap;
import java.util.Map;

public class AlphaVisualsClient implements ClientModInitializer {
    public static final String MOD_ID = "alphavisuals";

    private static final KeyBinding.Category KEY_CATEGORY =
            KeyBinding.Category.create(Identifier.of(MOD_ID, "main"));

    private static KeyBinding openGuiKey;
    private static KeyBinding zoomKey;
    private static final Map<Integer, Boolean> PREV_KEYS = new HashMap<>();

    @Override
    public void onInitializeClient() {
        ModuleManager.init();
        MusicManager.init();
        TargetManager.init();
        HudManager.init();
        LightningRenderer.init();
        ChinaHatRenderer.init();
        JumpCirclesRenderer.init();
        TargetArrayRenderer.init();
        DemonHeadRenderer.init();
        DemonWingsRenderer.init();
        AngelWingsRenderer.init();
        AngelHaloRenderer.init();
        DragonWingsRenderer.init();
        DragonHeadRenderer.init();
        PetsRenderer.init();
        BlockOverlayRenderer.init();
        AutoSwapHandler.init();
        AutoLeaveHandler.init();
        GpsManager.init();
        ConfigManager.load();
        DiscordRpcManager.init();
        CosmeticsSync.init();
        OnlineCosmeticsRenderer.init();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            WindowsMediaBridge.shutdown();
            DiscordRpcManager.shutdown();
            CosmeticsSync.shutdown();
        }));

        openGuiKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.alphavisuals.open_gui",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_RIGHT_SHIFT,
                KEY_CATEGORY
        ));

        zoomKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.alphavisuals.zoom",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_C,
                KEY_CATEGORY
        ));

        ZoomHandler.init(zoomKey);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openGuiKey.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new AlphaClickGuiScreen());
                }
            }

            if (client.currentScreen == null && client.player != null) {
                long handle = GLFW.glfwGetCurrentContext();
                if (handle != 0L) {
                    for (VisualModule mod : ModuleManager.getAll()) {
                        int key = mod.getKeyCode();
                        if (key <= 0) continue;
                        boolean down = GLFW.glfwGetKey(handle, key) == GLFW.GLFW_PRESS;
                        boolean was = PREV_KEYS.getOrDefault(key, false);
                        if (down && !was) {
                            ModuleManager.toggle(mod);
                            ConfigManager.save();
                        }
                        PREV_KEYS.put(key, down);
                    }
                }
            }
        });

        HudElementRegistry.addLast(Identifier.of(MOD_ID, "hud"), HudOverlay::render);
    }
}