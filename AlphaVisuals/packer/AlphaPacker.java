import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class AlphaPacker {
    // 64 hex символа = 256-битный ключ (должен совпадать с ключом в C++ AlphaLoader или приходить с сервера!)
    private static final String HEX_KEY = "7a91e4c0b38f52d1a649e073c8b215f4902e7d6c5a18b4f3e20961d7c4a583b2";

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.out.println("Usage: AlphaPacker <input_mod.jar> <boot_classes_dir> <out_dir>");
            return;
        }
        Path inputJar = Path.of(args[0]);
        Path bootDir = Path.of(args[1]);
        Path outDir = Path.of(args[2]);
        Files.createDirectories(outDir);

        // 1. Шифруем весь AlphaVisuals в core.pak (AES-256-GCM)
        byte[] rawJar = Files.readAllBytes(inputJar);
        byte[] key = fromHex(HEX_KEY);
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        byte[] enc = cipher.doFinal(rawJar);

        byte[] pak = new byte[12 + enc.length];
        System.arraycopy(iv, 0, pak, 0, 12);
        System.arraycopy(enc, 0, pak, 12, enc.length);
        Files.write(outDir.resolve("core.pak"), pak);

        // 2. Собираем пустой alpha-boot.jar (без кода клиента!)
        String bootModJson = """
                {
                  "schemaVersion": 1,
                  "id": "alphavisuals",
                  "version": "1.0.0",
                  "name": "AlphaVisuals",
                  "environment": "client",
                  "entrypoints": {
                    "preLaunch": ["ru.alphavisuals.boot.AlphaBoot"],
                    "client": ["ru.alphavisuals.AlphaVisualsClient"]
                  },
                  "depends": {
                    "fabricloader": ">=0.18.0",
                    "minecraft": "~1.21.11",
                    "java": ">=21",
                    "fabric-api": "*"
                  }
                }
                """;

        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(outDir.resolve("alpha-boot.jar")))) {
            zos.putNextEntry(new ZipEntry("fabric.mod.json"));
            zos.write(bootModJson.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            try (var stream = Files.walk(bootDir)) {
                for (Path p : stream.toList()) {
                    if (Files.isRegularFile(p)) {
                        String rel = bootDir.relativize(p).toString().replace('\\', '/');
                        zos.putNextEntry(new ZipEntry(rel));
                        zos.write(Files.readAllBytes(p));
                        zos.closeEntry();
                    }
                }
            }
        }
        System.out.println("Done! Created core.pak (" + pak.length + " bytes) + alpha-boot.jar in " + outDir);
    }

    private static byte[] fromHex(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}