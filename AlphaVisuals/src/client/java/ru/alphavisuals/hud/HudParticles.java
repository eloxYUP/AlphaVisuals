package ru.alphavisuals.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.GpuSampler;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import ru.alphavisuals.render.Render2DUtil;
import ru.alphavisuals.theme.ThemeManager;

import java.util.OptionalDouble;

public class HudParticles {
    private static Identifier shineTexId = null;
    private static GpuSampler linearSampler = null;

    private static Identifier getShineTexture() {
        if (shineTexId != null) return shineTexId;

        int w = 64;
        int h = 8;
        NativeImage img = new NativeImage(w, h, false);
        float half = (w - 1) / 2.0f;
        for (int x = 0; x < w; x++) {
            float d = Math.abs(x - half) / half; // 0 в центре, 1 по краям
            float glow = (float) Math.pow(Math.max(0.0f, 1.0f - d), 1.8);
            int a = Math.round(glow * 255.0f);
            int argb = (a << 24) | 0x00FFFFFF;
            for (int y = 0; y < h; y++) {
                img.setColorArgb(x, y, argb);
            }
        }

        if (linearSampler == null) {
            linearSampler = RenderSystem.getDevice().createSampler(
                    AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                    FilterMode.LINEAR, FilterMode.LINEAR,
                    1, OptionalDouble.empty()
            );
        }

        shineTexId = Identifier.of("alphavisuals", "hud_shine_sweep");
        NativeImageBackedTexture tex = new NativeImageBackedTexture(() -> shineTexId.toString(), img) {
            @Override
            public GpuSampler getSampler() {
                return linearSampler;
            }
        };
        tex.upload();
        MinecraftClient.getInstance().getTextureManager().registerTexture(shineTexId, tex);
        return shineTexId;
    }

    public static void render(DrawContext context, String id, int x, int y, int w, int h, float alphaMul, ThemeManager.Theme theme) {
        if (w <= 6 || h <= 6 || alphaMul <= 0.03f) return;

        Identifier shineTex = getShineTexture();
        long now = System.currentTimeMillis();
        long periodMs = 2800L;
        long phaseOffset = Math.abs(id.hashCode()) % 1200L;
        float progress = ((now + phaseOffset) % periodMs) / (float) periodMs;

        // Полоса плавно пролетает слева направо с небольшой паузой в конце цикла
        float sweepT = Math.min(1.0f, progress / 0.72f);
        if (sweepT >= 1.0f) return;

        int shineW = Math.max(36, Math.round(w * 0.55f));
        int shineX = Math.round((x - shineW) + sweepT * (w + shineW * 2));

        int pinkAlpha = Math.round(78 * alphaMul);
        int coreAlpha = Math.round(48 * alphaMul);

        context.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        context.drawTexture(RenderPipelines.GUI_TEXTURED, shineTex,
                shineX, y + 1, 0f, 0f, shineW, h - 2, 64, 8, 64, 8,
                Render2DUtil.withAlpha(theme.accent, pinkAlpha));
        context.drawTexture(RenderPipelines.GUI_TEXTURED, shineTex,
                shineX + shineW / 4, y + 1, 0f, 0f, shineW / 2, h - 2, 64, 8, 64, 8,
                Render2DUtil.withAlpha(0xFFFFFFFF, coreAlpha));
        context.disableScissor();
    }
}