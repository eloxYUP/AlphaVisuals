package ru.alphavisuals.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;
import ru.alphavisuals.hud.HudManager;
import ru.alphavisuals.hud.HudWidget;
import ru.alphavisuals.music.MusicManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

public class ConfigManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("alphavisuals.json");

    public static void save() {
        try {
            JsonObject root = new JsonObject();

            JsonObject modulesObj = new JsonObject();
            for (VisualModule mod : ModuleManager.getAll()) {
                JsonObject mObj = new JsonObject();
                mObj.addProperty("enabled", mod.isEnabled());
                mObj.addProperty("bind", mod.getKeyCode());

                JsonObject settingsObj = new JsonObject();
                for (Setting s : mod.getSettings()) {
                    if (s instanceof Setting.BoolSetting b) settingsObj.addProperty(s.getName(), b.get());
                    else if (s instanceof Setting.SliderSetting sl) settingsObj.addProperty(s.getName(), sl.get());
                    else if (s instanceof Setting.ModeSetting md) settingsObj.addProperty(s.getName(), md.get());
                    else if (s instanceof Setting.KeySetting k) settingsObj.addProperty(s.getName(), k.get());
                    else if (s instanceof Setting.ItemSetting it) settingsObj.addProperty(s.getName(), it.getIdString());
                    else if (s instanceof Setting.ColorSetting col) {
                        JsonObject cObj = new JsonObject();
                        cObj.addProperty("argb", col.getRawArgb());
                        cObj.addProperty("rainbow", col.isRainbow());
                        settingsObj.add(s.getName(), cObj);
                    }
                }
                mObj.add("settings", settingsObj);
                modulesObj.add(mod.getName(), mObj);
            }
            root.add("modules", modulesObj);

            JsonObject hudObj = new JsonObject();
            for (HudWidget w : HudManager.getWidgets()) {
                JsonObject pos = new JsonObject();
                pos.addProperty("x", w.getX());
                pos.addProperty("y", w.getY());
                hudObj.add(w.getModuleName(), pos);
            }
            root.add("hud", hudObj);

            JsonArray likedArr = new JsonArray();
            for (String key : MusicManager.getLikedKeys()) {
                likedArr.add(key);
            }
            root.add("likedTracks", likedArr);

            Files.writeString(CONFIG_PATH, GSON.toJson(root));
        } catch (Exception ignored) {
        }
    }

    public static void load() {
        if (!Files.exists(CONFIG_PATH)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(CONFIG_PATH)).getAsJsonObject();

            if (root.has("modules")) {
                JsonObject modulesObj = root.getAsJsonObject("modules");
                for (VisualModule mod : ModuleManager.getAll()) {
                    if (!modulesObj.has(mod.getName())) continue;
                    JsonObject mObj = modulesObj.getAsJsonObject(mod.getName());
                    if (mObj.has("enabled")) {
                        mod.setEnabled(mObj.get("enabled").getAsBoolean());
                        mod.toggleAnim = mod.isEnabled() ? 1.0f : 0.0f;
                    }
                    if (mObj.has("bind")) {
                        mod.setKeyCode(mObj.get("bind").getAsInt());
                    }
                    if (mObj.has("settings")) {
                        JsonObject sObj = mObj.getAsJsonObject("settings");
                        for (Setting s : mod.getSettings()) {
                            if (!sObj.has(s.getName())) continue;
                            if (s instanceof Setting.BoolSetting b) b.set(sObj.get(s.getName()).getAsBoolean());
                            else if (s instanceof Setting.SliderSetting sl) sl.set(sObj.get(s.getName()).getAsDouble());
                            else if (s instanceof Setting.ModeSetting md) md.set(sObj.get(s.getName()).getAsString());
                            else if (s instanceof Setting.KeySetting k) k.set(sObj.get(s.getName()).getAsInt());
                            else if (s instanceof Setting.ItemSetting it) it.setById(sObj.get(s.getName()).getAsString());
                            else if (s instanceof Setting.ColorSetting col && sObj.get(s.getName()).isJsonObject()) {
                                JsonObject cObj = sObj.getAsJsonObject(s.getName());
                                if (cObj.has("argb")) col.setArgb(cObj.get("argb").getAsInt());
                                if (cObj.has("rainbow")) col.setRainbow(cObj.get("rainbow").getAsBoolean());
                            }
                        }
                    }
                }
            }

            if (root.has("hud")) {
                JsonObject hudObj = root.getAsJsonObject("hud");
                for (HudWidget w : HudManager.getWidgets()) {
                    if (!hudObj.has(w.getModuleName())) continue;
                    JsonObject pos = hudObj.getAsJsonObject(w.getModuleName());
                    w.setPosition(pos.get("x").getAsInt(), pos.get("y").getAsInt());
                }
            }

            if (root.has("likedTracks")) {
                Set<String> likedIds = new HashSet<>();
                for (JsonElement el : root.getAsJsonArray("likedTracks")) {
                    likedIds.add(el.getAsString());
                }
                MusicManager.setLikedKeys(likedIds);
            }

            ModuleManager.enforceCosmeticSlots();
        } catch (Exception ignored) {
        }
    }
}