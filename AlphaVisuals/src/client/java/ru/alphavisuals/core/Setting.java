package ru.alphavisuals.core;

import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.awt.Color;
import java.util.Arrays;
import java.util.List;

public abstract class Setting {
    private final String name;

    protected Setting(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    public static class BoolSetting extends Setting {
        private boolean value;

        public BoolSetting(String name, boolean defaultValue) {
            super(name);
            this.value = defaultValue;
        }

        public boolean get() { return value; }
        public void set(boolean value) { this.value = value; }
        public void toggle() { this.value = !this.value; }
    }

    public static class SliderSetting extends Setting {
        private double value;
        private final double min;
        private final double max;
        private final double step;

        public SliderSetting(String name, double defaultValue, double min, double max, double step) {
            super(name);
            this.min = min;
            this.max = max;
            this.step = step;
            set(defaultValue);
        }

        public double get() { return value; }
        public float getFloat() { return (float) value; }
        public double getMin() { return min; }
        public double getMax() { return max; }

        public void set(double val) {
            double clamped = Math.max(min, Math.min(max, val));
            this.value = Math.round(clamped / step) * step;
        }
    }

    public static class ModeSetting extends Setting {
        private final List<String> modes;
        private int index;
        public boolean open = false;
        public float openAnim = 0.0f;

        public ModeSetting(String name, String defaultMode, String... modes) {
            super(name);
            this.modes = Arrays.asList(modes);
            int idx = this.modes.indexOf(defaultMode);
            this.index = Math.max(0, idx);
        }

        public List<String> getModes() { return modes; }
        public String get() { return modes.get(index); }
        public void next() { index = (index + 1) % modes.size(); }

        public void set(String mode) {
            int idx = modes.indexOf(mode);
            if (idx >= 0) this.index = idx;
        }
    }

    public static class ColorSetting extends Setting {
        public static final int[] PRESETS = {
                0xFFF472B6, 0xFFEC4899, 0xFFA855F7, 0xFF6366F1,
                0xFF38BDF8, 0xFF34D399, 0xFFFB7185, 0xFFFBBF24, 0xFFFFFFFF
        };

        private int argb;
        private float hue;
        private boolean rainbow;

        public ColorSetting(String name, int defaultArgb) {
            super(name);
            setArgb(defaultArgb);
        }

        public int getRawArgb() { return argb; }

        public void setArgb(int argb) {
            this.argb = 0xFF000000 | (argb & 0x00FFFFFF);
            int r = (this.argb >> 16) & 0xFF;
            int g = (this.argb >> 8) & 0xFF;
            int b = this.argb & 0xFF;
            this.hue = Color.RGBtoHSB(r, g, b, null)[0];
        }

        public float getHue() { return hue; }

        public void setHue(float hue) {
            this.hue = Math.max(0.0f, Math.min(1.0f, hue));
            int rgb = Color.HSBtoRGB(this.hue, 0.72f, 0.98f);
            this.argb = 0xFF000000 | (rgb & 0x00FFFFFF);
            this.rainbow = false;
        }

        public boolean isRainbow() { return rainbow; }
        public void setRainbow(boolean rainbow) { this.rainbow = rainbow; }

        public int getColor(long timeMs) {
            if (!rainbow) return argb;
            float h = (timeMs % 3000L) / 3000.0f;
            return 0xFF000000 | (Color.HSBtoRGB(h, 0.78f, 1.0f) & 0x00FFFFFF);
        }

        public int[] getRgb(long timeMs, float offset01) {
            int c;
            if (rainbow) {
                float h = ((timeMs % 3000L) / 3000.0f + offset01) % 1.0f;
                c = Color.HSBtoRGB(h, 0.78f, 1.0f);
            } else {
                c = argb;
            }
            return new int[]{(c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF};
        }
    }

    public static class KeySetting extends Setting {
        private int keyCode;

        public KeySetting(String name, int defaultKey) {
            super(name);
            this.keyCode = defaultKey;
        }

        public int get() { return keyCode; }
        public void set(int keyCode) { this.keyCode = keyCode; }

        public String getKeyName() {
            return VisualModule.formatKeyName(keyCode);
        }
    }

    public static class ItemSetting extends Setting {
        private Item item;

        public ItemSetting(String name, Item defaultItem) {
            super(name);
            this.item = defaultItem != null ? defaultItem : Items.AIR;
        }

        public Item getItem() { return item; }
        public void setItem(Item item) { this.item = item != null ? item : Items.AIR; }

        public String getIdString() {
            return Registries.ITEM.getId(item).toString();
        }

        public void setById(String idStr) {
            try {
                Identifier id = Identifier.of(idStr);
                if (Registries.ITEM.containsId(id)) {
                    this.item = Registries.ITEM.get(id);
                }
            } catch (Exception ignored) {
            }
        }
    }
}