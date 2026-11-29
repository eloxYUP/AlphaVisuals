package ru.alphavisuals.utilities;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import org.lwjgl.glfw.GLFW;
import ru.alphavisuals.config.ConfigManager;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;

public class AutoLeaveHandler {
    private static boolean wasKeyDown = false;

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.player == null || mc.getNetworkHandler() == null || mc.currentScreen != null) {
                wasKeyDown = false;
                return;
            }
            VisualModule mod = ModuleManager.get("AutoLeave");
            if (mod == null || !mod.isEnabled()) {
                wasKeyDown = false;
                return;
            }

            int leaveKey = GLFW.GLFW_KEY_UNKNOWN;
            String command = "/spawn";
            boolean disableAfter = false;

            for (Setting s : mod.getSettings()) {
                if (s instanceof Setting.KeySetting k) leaveKey = k.get();
                else if (s instanceof Setting.ModeSetting m && s.getName().equals("Команда")) command = m.get();
                else if (s instanceof Setting.BoolSetting b && s.getName().equals("Выключать после")) disableAfter = b.get();
            }

            if (leaveKey <= 0) {
                wasKeyDown = false;
                return;
            }

            long handle = GLFW.glfwGetCurrentContext();
            boolean down = handle != 0L && GLFW.glfwGetKey(handle, leaveKey) == GLFW.GLFW_PRESS;
            if (down && !wasKeyDown) {
                String clean = command.startsWith("/") ? command.substring(1) : command;
                mc.getNetworkHandler().sendChatCommand(clean);
                if (disableAfter) {
                    mod.setEnabled(false);
                    ConfigManager.save();
                }
            }
            wasKeyDown = down;
        });
    }
}