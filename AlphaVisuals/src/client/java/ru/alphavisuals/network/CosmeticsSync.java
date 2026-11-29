package ru.alphavisuals.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ServerInfo;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class CosmeticsSync {
    private static final String SYNC_URL = "http://node1.waifly.com:25129/api/sync";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public record PlayerCosmetics(
            String head,
            String wings,
            boolean chinaHat,
            int hatColor,
            boolean hatRainbow
    ) {}

    private static final Map<String, PlayerCosmetics> REMOTE = new ConcurrentHashMap<>();
    private static volatile boolean running = false;

    public static void init() {
        if (running) return;
        running = true;

        Thread thread = new Thread(CosmeticsSync::loop, "AlphaVisuals-CosmeticsSync");
        thread.setDaemon(true);
        thread.start();
    }

    public static void shutdown() {
        running = false;
    }

    public static PlayerCosmetics getFor(AbstractClientPlayerEntity player) {
        if (player == null || !ModuleManager.isEnabled("OnlineSync")) return null;
        return REMOTE.get(player.getName().getString().toLowerCase(Locale.ROOT));
    }

    private static void loop() {
        while (running) {
            try {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc == null || mc.player == null || mc.world == null || !ModuleManager.isEnabled("OnlineSync")) {
                    REMOTE.clear();
                    Thread.sleep(2500);
                    continue;
                }

                String nick = mc.player.getName().getString().toLowerCase(Locale.ROOT);
                String server = "singleplayer";
                if (!mc.isInSingleplayer()) {
                    ServerInfo entry = mc.getCurrentServerEntry();
                    if (entry != null && entry.address != null && !entry.address.isBlank()) {
                        server = entry.address.toLowerCase(Locale.ROOT);
                    }
                }

                String head = "";
                if (ModuleManager.isEnabled("Demon Head")) head = "Demon Head";
                else if (ModuleManager.isEnabled("Angel Halo")) head = "Angel Halo";
                else if (ModuleManager.isEnabled("Dragon Head")) head = "Dragon Head";

                String wings = "";
                if (ModuleManager.isEnabled("Demon Wings")) wings = "Demon Wings";
                else if (ModuleManager.isEnabled("Angel Wings")) wings = "Angel Wings";
                else if (ModuleManager.isEnabled("Dragon Wings")) wings = "Dragon Wings";

                boolean chinaHat = ModuleManager.isEnabled("China Hat");
                int hatColor = 0xFFF472B6;
                boolean hatRainbow = false;
                VisualModule hatMod = ModuleManager.get("China Hat");
                if (hatMod != null) {
                    for (Setting s : hatMod.getSettings()) {
                        if (s instanceof Setting.ColorSetting c) {
                            hatColor = c.getRawArgb();
                            hatRainbow = c.isRainbow();
                            break;
                        }
                    }
                }

                JsonObject reqJson = new JsonObject();
                reqJson.addProperty("nick", nick);
                reqJson.addProperty("server", server);
                reqJson.addProperty("head", head);
                reqJson.addProperty("wings", wings);
                reqJson.addProperty("chinaHat", chinaHat);
                reqJson.addProperty("hatColor", hatColor);
                reqJson.addProperty("hatRainbow", hatRainbow);

                HttpRequest req = HttpRequest.newBuilder(URI.create(SYNC_URL))
                        .timeout(Duration.ofSeconds(3))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(reqJson.toString(), StandardCharsets.UTF_8))
                        .build();

                HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() == 200) {
                    JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
                    if (root.has("players") && root.get("players").isJsonArray()) {
                        Map<String, PlayerCosmetics> nextMap = new ConcurrentHashMap<>();
                        JsonArray arr = root.getAsJsonArray("players");
                        for (JsonElement el : arr) {
                            if (!el.isJsonObject()) continue;
                            JsonObject obj = el.getAsJsonObject();
                            String pNick = obj.get("nick").getAsString().toLowerCase(Locale.ROOT);
                            nextMap.put(pNick, new PlayerCosmetics(
                                    obj.has("head") ? obj.get("head").getAsString() : "",
                                    obj.has("wings") ? obj.get("wings").getAsString() : "",
                                    obj.has("chinaHat") && obj.get("chinaHat").getAsBoolean(),
                                    obj.has("hatColor") ? obj.get("hatColor").getAsInt() : 0xFFF472B6,
                                    obj.has("hatRainbow") && obj.get("hatRainbow").getAsBoolean()
                            ));
                        }
                        REMOTE.clear();
                        REMOTE.putAll(nextMap);
                    }
                }

                Thread.sleep(3000);
            } catch (InterruptedException e) {
                break;
            } catch (Exception ignored) {
                try {
                    Thread.sleep(4000);
                } catch (InterruptedException e) {
                    break;
                }
            }
        }
    }
}