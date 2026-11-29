package ru.alphavisuals.visuals;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.option.KeyBinding;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;
import ru.alphavisuals.render.AnimationUtil;

public class ZoomHandler {
    private static KeyBinding zoomKey;
    private static boolean toggledOn = false;
    private static float currentMul = 1.0f;

    public static void init(KeyBinding key) {
        zoomKey = key;
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!ModuleManager.isEnabled("Zoom")) {
                toggledOn = false;
                return;
            }
            if (isToggleMode()) {
                while (zoomKey.wasPressed()) {
                    toggledOn = !toggledOn;
                }
            }
        });
    }

    public static float getFovMultiplier() {
        VisualModule mod = ModuleManager.get("Zoom");
        if (mod == null || !mod.isEnabled() || zoomKey == null) {
            currentMul = AnimationUtil.lerp(currentMul, 1.0f, 0.2f);
            return currentMul;
        }

        double zoomFactor = 3.0;
        float smooth = 0.25f;
        boolean toggle = false;

        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.SliderSetting sl && s.getName().equals("Множитель")) zoomFactor = sl.get();
            else if (s instanceof Setting.SliderSetting sl && s.getName().equals("Плавность")) smooth = sl.getFloat();
            else if (s instanceof Setting.ModeSetting m && s.getName().equals("Режим")) toggle = m.get().equals("Переключать");
        }

        boolean active = toggle ? toggledOn : zoomKey.isPressed();
        float target = active ? (float) (1.0 / zoomFactor) : 1.0f;
        currentMul = AnimationUtil.lerp(currentMul, target, smooth);
        return currentMul;
    }

    private static boolean isToggleMode() {
        VisualModule mod = ModuleManager.get("Zoom");
        if (mod == null) return false;
        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.ModeSetting m && s.getName().equals("Режим")) {
                return m.get().equals("Переключать");
            }
        }
        return false;
    }
}