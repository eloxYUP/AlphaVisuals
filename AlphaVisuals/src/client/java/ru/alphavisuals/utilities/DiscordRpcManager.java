package ru.alphavisuals.utilities;

import com.google.gson.JsonObject;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public class DiscordRpcManager {
    // ВСТАВЬ СЮДА СВОЙ Application ID из https://discord.com/developers/applications
    public static final String CLIENT_ID = "1574000674625032265";

    // Имя ассета в Rich Presence -> Art Assets (или прямая https://... ссылка на PNG/JPG)
    public static final String LARGE_IMAGE = "logo";

    private static volatile boolean running = false;
    private static RandomAccessFile pipe = null;
    private static final long START_EPOCH_SEC = System.currentTimeMillis() / 1000L;
    private static boolean warnedMissingId = false;
    private static String lastPayloadKey = "";

    public static void init() {
        if (running) return;
        running = true;

        Thread thread = new Thread(DiscordRpcManager::loop, "AlphaVisuals-DiscordRPC");
        thread.setDaemon(true);
        thread.start();
    }

    public static void shutdown() {
        running = false;
        closePipe(true);
    }

    private static void loop() {
        while (running) {
            try {
                if (CLIENT_ID.equals("YOUR_DISCORD_APP_ID") || CLIENT_ID.isBlank()) {
                    if (!warnedMissingId) {
                        warnedMissingId = true;
                        System.out.println("[AlphaVisuals/RPC] Укажите Application ID в DiscordRpcManager.CLIENT_ID");
                    }
                    Thread.sleep(5000);
                    continue;
                }

                boolean enabled = ModuleManager.isEnabled("DiscordRPC");
                if (!enabled) {
                    if (pipe != null) {
                        closePipe(true);
                    }
                    lastPayloadKey = "";
                    Thread.sleep(1000);
                    continue;
                }

                if (pipe == null) {
                    if (!connectAndHandshake()) {
                        Thread.sleep(5000);
                        continue;
                    }
                    lastPayloadKey = "";
                }

                sendActivityIfChanged();
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                break;
            } catch (Exception e) {
                closePipe(false);
                lastPayloadKey = "";
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException ignored) {
                    break;
                }
            }
        }
    }

    private static boolean connectAndHandshake() {
        String os = System.getProperty("os.name", "").toLowerCase();
        for (int i = 0; i < 10; i++) {
            String path;
            if (os.contains("win")) {
                path = "\\\\.\\pipe\\discord-ipc-" + i;
            } else {
                String dir = System.getenv("XDG_RUNTIME_DIR");
                if (dir == null) dir = System.getenv("TMPDIR");
                if (dir == null) dir = "/tmp";
                path = dir + "/discord-ipc-" + i;
            }

            try {
                RandomAccessFile candidate = new RandomAccessFile(path, "rw");
                JsonObject hs = new JsonObject();
                hs.addProperty("v", 1);
                hs.addProperty("client_id", CLIENT_ID);
                writePacket(candidate, 0, hs.toString());
                readPacket(candidate); // Читаем ответ READY от Discord
                pipe = candidate;
                System.out.println("[AlphaVisuals/RPC] Подключено к Discord (" + path + ")");
                return true;
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    private static void sendActivityIfChanged() throws IOException {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return;

        boolean showNick = true;
        boolean showServer = true;
        boolean showSkinHead = true;

        VisualModule mod = ModuleManager.get("DiscordRPC");
        if (mod != null) {
            for (Setting s : mod.getSettings()) {
                if (s instanceof Setting.BoolSetting b) {
                    switch (s.getName()) {
                        case "Показывать ник" -> showNick = b.get();
                        case "Показывать сервер" -> showServer = b.get();
                        case "Голова скина" -> showSkinHead = b.get();
                    }
                }
            }
        }

        String nick = mc.getSession().getUsername();
        String details = showNick ? ("Ник: " + nick) : "Играет с AlphaVisuals";

        String state;
        if (mc.world == null) {
            state = "В главном меню";
        } else if (mc.isInSingleplayer()) {
            state = "Одиночная игра";
        } else if (showServer) {
            ServerInfo entry = mc.getCurrentServerEntry();
            String addr = (entry != null && entry.address != null && !entry.address.isBlank())
                    ? entry.address
                    : "Сетевая игра";
            state = "Сервер: " + addr;
        } else {
            state = "На сервере";
        }

        String payloadKey = details + "|" + state + "|" + showSkinHead + "|" + nick;
        if (payloadKey.equals(lastPayloadKey)) {
            return;
        }
        lastPayloadKey = payloadKey;

        JsonObject activity = new JsonObject();
        activity.addProperty("details", details);
        activity.addProperty("state", state);

        JsonObject timestamps = new JsonObject();
        timestamps.addProperty("start", START_EPOCH_SEC);
        activity.add("timestamps", timestamps);

        JsonObject assets = new JsonObject();
        assets.addProperty("large_image", LARGE_IMAGE);
        assets.addProperty("large_text", "AlphaVisuals • Minecraft 1.21.11");
        if (showSkinHead && !nick.isBlank()) {
            assets.addProperty("small_image", "https://mc-heads.net/avatar/" + nick + "/128");
            assets.addProperty("small_text", nick);
        }
        activity.add("assets", assets);

        JsonObject args = new JsonObject();
        args.addProperty("pid", ProcessHandle.current().pid());
        args.add("activity", activity);

        JsonObject root = new JsonObject();
        root.addProperty("cmd", "SET_ACTIVITY");
        root.add("args", args);
        root.addProperty("nonce", UUID.randomUUID().toString());

        writePacket(pipe, 1, root.toString());
        readPacket(pipe);
    }

    private static void writePacket(RandomAccessFile target, int opcode, String json) throws IOException {
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        ByteBuffer buf = ByteBuffer.allocate(8 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(opcode);
        buf.putInt(data.length);
        buf.put(data);
        target.write(buf.array());
    }

    private static void readPacket(RandomAccessFile target) throws IOException {
        byte[] header = new byte[8];
        target.readFully(header);
        ByteBuffer hb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        hb.getInt(); // opcode
        int len = hb.getInt();
        if (len > 0 && len < 1024 * 1024) {
            byte[] body = new byte[len];
            target.readFully(body);
        }
    }

    private static void closePipe(boolean clearActivity) {
        if (pipe == null) return;
        try {
            if (clearActivity) {
                JsonObject args = new JsonObject();
                args.addProperty("pid", ProcessHandle.current().pid());
                JsonObject root = new JsonObject();
                root.addProperty("cmd", "SET_ACTIVITY");
                root.add("args", args);
                root.addProperty("nonce", UUID.randomUUID().toString());
                writePacket(pipe, 1, root.toString());
            }
        } catch (Exception ignored) {
        }
        try {
            pipe.close();
        } catch (Exception ignored) {
        }
        pipe = null;
    }
}