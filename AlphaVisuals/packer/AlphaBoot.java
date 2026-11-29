package ru.alphavisuals.boot;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import org.spongepowered.asm.mixin.Mixins;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class AlphaBoot implements PreLaunchEntrypoint {
    private static final Map<String, byte[]> RAM_ENTRIES = new ConcurrentHashMap<>();

    @Override
    public void onPreLaunch() {
        try {
            String pakPathStr = System.getProperty("alpha.pak", "");
            if (pakPathStr.isEmpty()) return;

            Path pakPath = Path.of(pakPathStr);
            if (!Files.isRegularFile(pakPath)) return;

            BufferedReader br = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            String hexKey = br.readLine();
            if (hexKey == null || hexKey.trim().length() != 64) {
                throw new IllegalStateException("Missing runtime key");
            }

            byte[] keyBytes = fromHex(hexKey.trim());
            byte[] encrypted = Files.readAllBytes(pakPath);

            byte[] iv = Arrays.copyOfRange(encrypted, 0, 12);
            byte[] cipherBytes = Arrays.copyOfRange(encrypted, 12, encrypted.length);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new GCMParameterSpec(128, iv));
            byte[] jarBytes = cipher.doFinal(cipherBytes);
            Arrays.fill(keyBytes, (byte) 0);

            try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(jarBytes))) {
                ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    if (!entry.isDirectory()) {
                        String name = entry.getName();
                        if (!name.equals("fabric.mod.json")) {
                            RAM_ENTRIES.put(name, zis.readAllBytes());
                        }
                    }
                }
            }
            Arrays.fill(jarBytes, (byte) 0);

            mountRamUrl(Thread.currentThread().getContextClassLoader());

            if (RAM_ENTRIES.containsKey("alphavisuals.mixins.json")) {
                Mixins.addConfiguration("alphavisuals.mixins.json");
            }
        } catch (Throwable t) {
            throw new RuntimeException("AlphaVisuals bootstrap error", t);
        }
    }

    @SuppressWarnings("deprecation")
    private static void mountRamUrl(ClassLoader cl) throws Exception {
        URLStreamHandler handler = new URLStreamHandler() {
            @Override
            protected URLConnection openConnection(URL u) throws IOException {
                String path = u.getPath();
                if (path.startsWith("/")) path = path.substring(1);
                byte[] data = RAM_ENTRIES.get(path);
                if (data == null) throw new FileNotFoundException(path);
                return new URLConnection(u) {
                    @Override public void connect() {}
                    @Override public InputStream getInputStream() { return new ByteArrayInputStream(data); }
                    @Override public int getContentLength() { return data.length; }
                };
            }
        };

        URL ramBaseUrl = new URL("alphamem", "ram", 0, "/", handler);
        URLClassLoader urlLoader = findUrlLoader(cl);
        if (urlLoader == null) {
            throw new IllegalStateException("Knot urlLoader not found");
        }

        // Берём метод именно у DynamicURLClassLoader (в безымянном модуле Fabric, не в java.base!)
        Method addUrl;
        try {
            addUrl = urlLoader.getClass().getDeclaredMethod("addURL", URL.class);
        } catch (NoSuchMethodException e) {
            addUrl = URLClassLoader.class.getDeclaredMethod("addURL", URL.class);
        }
        addUrl.setAccessible(true);
        addUrl.invoke(urlLoader, ramBaseUrl);
    }

    private static URLClassLoader findUrlLoader(ClassLoader cl) throws Exception {
        if (cl instanceof URLClassLoader u) return u;
        for (Field f : cl.getClass().getDeclaredFields()) {
            f.setAccessible(true);
            Object val = f.get(cl);
            if (val instanceof URLClassLoader u) return u;
            if (val != null && val.getClass().getName().contains("Delegate")) {
                for (Field df : val.getClass().getDeclaredFields()) {
                    df.setAccessible(true);
                    Object dv = df.get(val);
                    if (dv instanceof URLClassLoader u2) return u2;
                }
            }
        }
        return null;
    }

    private static byte[] fromHex(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}