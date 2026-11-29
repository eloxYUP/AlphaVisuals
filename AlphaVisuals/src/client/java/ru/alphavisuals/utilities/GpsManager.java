package ru.alphavisuals.utilities;

import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import ru.alphavisuals.config.ConfigManager;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;

import java.util.Locale;

public class GpsManager {
    private static boolean hasTarget = false;
    private static double targetX = 0;
    private static double targetZ = 0;

    public static void init() {
        ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            String trimmed = message.trim();
            if (!trimmed.toLowerCase(Locale.ROOT).startsWith(".gps")) {
                return true;
            }

            MinecraftClient mc = MinecraftClient.getInstance();
            String[] parts = trimmed.split("\\s+");

            if (parts.length >= 2 && (parts[1].equalsIgnoreCase("off") || parts[1].equalsIgnoreCase("clear"))) {
                clear();
                VisualModule gpsMod = ModuleManager.get("GPS");
                if (gpsMod != null) gpsMod.setEnabled(false);
                ConfigManager.save();
                sendLocal(mc, "§d[AlphaVisuals] §fGPS отключён.");
                return false;
            }

            if (parts.length == 3 || parts.length == 4) {
                try {
                    double x = Double.parseDouble(parts[1]);
                    double z = (parts.length == 3) ? Double.parseDouble(parts[2]) : Double.parseDouble(parts[3]);
                    setTarget(x, z);
                    VisualModule gpsMod = ModuleManager.get("GPS");
                    if (gpsMod != null) gpsMod.setEnabled(true);
                    ConfigManager.save();
                    sendLocal(mc, String.format(Locale.ROOT, "§d[AlphaVisuals] §fGPS метка: §d%.0f, %.0f", x, z));
                    return false;
                } catch (NumberFormatException ignored) {
                }
            }

            sendLocal(mc, "§d[AlphaVisuals] §fИспользование: §d.gps <x> <z> §fили §d.gps off");
            return false;
        });
    }

    public static void setTarget(double x, double z) {
        targetX = x;
        targetZ = z;
        hasTarget = true;
    }

    public static void clear() {
        hasTarget = false;
    }

    public static boolean hasTarget() {
        return hasTarget;
    }

    public static double getTargetX() { return targetX; }
    public static double getTargetZ() { return targetZ; }

    public static boolean shouldAutoStop() {
        VisualModule mod = ModuleManager.get("GPS");
        if (mod == null) return true;
        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.BoolSetting b && s.getName().equals("Авто-стоп у цели")) return b.get();
        }
        return true;
    }

    private static void sendLocal(MinecraftClient mc, String msg) {
        if (mc.inGameHud != null) {
            mc.inGameHud.getChatHud().addMessage(Text.literal(msg));
        }
    }
}