package ru.alphavisuals.core;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

public class VisualModule {
    public enum CosmeticSlot {
        NONE, HEAD, WINGS
    }

    private final String name;
    private final String description;
    private final Category category;
    private final List<Setting> settings = new ArrayList<>();
    private boolean enabled;
    private int keyCode = GLFW.GLFW_KEY_UNKNOWN;
    private CosmeticSlot cosmeticSlot = CosmeticSlot.NONE;

    public float toggleAnim;

    public VisualModule(String name, String description, Category category, boolean defaultEnabled) {
        this.name = name;
        this.description = description;
        this.category = category;
        this.enabled = defaultEnabled;
        this.toggleAnim = defaultEnabled ? 1.0f : 0.0f;
    }

    public <T extends Setting> T add(T setting) {
        settings.add(setting);
        return setting;
    }

    public VisualModule withSlot(CosmeticSlot slot) {
        this.cosmeticSlot = slot;
        return this;
    }

    public CosmeticSlot getCosmeticSlot() {
        return cosmeticSlot;
    }

    public String getName() { return name; }
    public String getDescription() { return description; }
    public Category getCategory() { return category; }
    public List<Setting> getSettings() { return settings; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public void toggle() { this.enabled = !this.enabled; }

    public int getKeyCode() { return keyCode; }
    public void setKeyCode(int keyCode) { this.keyCode = keyCode; }

    public String getKeyName() {
        return formatKeyName(keyCode);
    }

    public static String formatKeyName(int keyCode) {
        if (keyCode == GLFW.GLFW_KEY_UNKNOWN || keyCode <= 0) return "Нет";
        return switch (keyCode) {
            case GLFW.GLFW_KEY_LEFT_SHIFT -> "LSHIFT";
            case GLFW.GLFW_KEY_RIGHT_SHIFT -> "RSHIFT";
            case GLFW.GLFW_KEY_LEFT_CONTROL -> "LCTRL";
            case GLFW.GLFW_KEY_RIGHT_CONTROL -> "RCTRL";
            case GLFW.GLFW_KEY_LEFT_ALT -> "LALT";
            case GLFW.GLFW_KEY_RIGHT_ALT -> "RALT";
            case GLFW.GLFW_KEY_SPACE -> "SPACE";
            case GLFW.GLFW_KEY_TAB -> "TAB";
            case GLFW.GLFW_KEY_CAPS_LOCK -> "CAPS";
            case GLFW.GLFW_KEY_ENTER -> "ENTER";
            default -> {
                if (keyCode >= GLFW.GLFW_KEY_F1 && keyCode <= GLFW.GLFW_KEY_F12) {
                    yield "F" + (keyCode - GLFW.GLFW_KEY_F1 + 1);
                }
                String n = GLFW.glfwGetKeyName(keyCode, 0);
                yield (n != null && !n.isEmpty()) ? n.toUpperCase() : "KEY" + keyCode;
            }
        };
    }
}