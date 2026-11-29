package ru.alphavisuals.visuals;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.GpuSampler;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.TargetManager;
import ru.alphavisuals.core.VisualModule;
import ru.alphavisuals.render.AnimationUtil;

import java.util.OptionalDouble;

public class TargetArrayRenderer {
    private static LivingEntity renderTarget = null;
    private static float fadeAnim = 0.0f;
    private static long lastFrameMs = System.currentTimeMillis();

    private static Identifier glowOrbTexId = null;
    private static GpuSampler linearSampler = null;

    public static void init() {
        WorldRenderEvents.AFTER_ENTITIES.register(TargetArrayRenderer::onRenderWorld);
    }

    private static Identifier getGlowTexture() {
        if (glowOrbTexId != null) return glowOrbTexId;

        int size = 64;
        NativeImage img = new NativeImage(size, size, false);
        float center = (size - 1) / 2.0f;

        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float dx = (x - center) / center;
                float dy = (y - center) / center;
                float dist = (float) Math.sqrt(dx * dx + dy * dy);
                float falloff = Math.max(0.0f, 1.0f - dist);
                // Мягкое гауссоподобное свечение с ярким центром
                float glow = (float) Math.pow(falloff, 2.2);
                int a = Math.min(255, Math.round(glow * 255.0f));
                img.setColorArgb(x, y, (a << 24) | 0x00FFFFFF);
            }
        }

        if (linearSampler == null) {
            linearSampler = RenderSystem.getDevice().createSampler(
                    AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                    FilterMode.LINEAR, FilterMode.LINEAR,
                    1, OptionalDouble.empty()
            );
        }

        glowOrbTexId = Identifier.of("alphavisuals", "ghost_glow_orb");
        NativeImageBackedTexture tex = new NativeImageBackedTexture(() -> glowOrbTexId.toString(), img) {
            @Override
            public GpuSampler getSampler() {
                return linearSampler;
            }
        };
        tex.upload();
        MinecraftClient.getInstance().getTextureManager().registerTexture(glowOrbTexId, tex);
        return glowOrbTexId;
    }

    private static void onRenderWorld(WorldRenderContext context) {
        VisualModule mod = ModuleManager.get("TargetArray");
        if (mod == null || !mod.isEnabled()) {
            fadeAnim = 0.0f;
            renderTarget = null;
            return;
        }

        long now = System.currentTimeMillis();
        float dt = Math.min(0.05f, Math.max(0.001f, (now - lastFrameMs) / 1000.0f));
        lastFrameMs = now;
        float smooth = 1.0f - (float) Math.exp(-10.0 * dt);

        String mode = "Кольцо";
        float sizeMul = 1.0f;
        float speedMul = 1.0f;
        boolean playersOnly = false;
        Setting.ColorSetting colorSetting = null;

        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.ModeSetting m && s.getName().equals("Режим")) mode = m.get();
            else if (s instanceof Setting.SliderSetting sl && s.getName().equals("Размер")) sizeMul = sl.getFloat();
            else if (s instanceof Setting.SliderSetting sl && s.getName().equals("Скорость")) speedMul = sl.getFloat();
            else if (s instanceof Setting.BoolSetting b && s.getName().equals("Только игроки")) playersOnly = b.get();
            else if (s instanceof Setting.ColorSetting c) colorSetting = c;
        }

        LivingEntity active = TargetManager.getTarget(playersOnly, 4.0);
        if (active != null) {
            renderTarget = active;
        }

        fadeAnim = AnimationUtil.lerp(fadeAnim, active != null ? 1.0f : 0.0f, smooth);
        if (fadeAnim < 0.02f || renderTarget == null || renderTarget.isRemoved()) {
            if (active == null) renderTarget = null;
            return;
        }

        MinecraftClient mc = MinecraftClient.getInstance();
        MatrixStack matrices = context.matrices();
        VertexConsumerProvider consumers = context.consumers();
        if (matrices == null || consumers == null) return;

        float tickProgress = mc.getRenderTickCounter().getTickProgress(false);
        Vec3d targetPos = renderTarget.getLerpedPos(tickProgress);
        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();

        float w = renderTarget.getWidth() * sizeMul;
        float h = renderTarget.getHeight();
        double timeSec = (now / 1000.0) * speedMul;

        matrices.push();
        matrices.translate(targetPos.x - cam.x, targetPos.y - cam.y, targetPos.z - cam.z);

        Matrix4f mat = matrices.peek().getPositionMatrix();

        if (mode.equals("Призраки")) {
            Identifier glowTex = getGlowTexture();
            VertexConsumer vc = consumers.getBuffer(RenderLayers.entityTranslucentEmissive(glowTex, false));
            renderRealGhosts(vc, mat, targetPos, cam, w, h, timeSec, fadeAnim, colorSetting, now);
        } else {
            VertexConsumer vc = consumers.getBuffer(RenderLayers.lightning());
            switch (mode) {
                case "Ромбы"  -> renderDiamonds(vc, mat, w, h, timeSec, fadeAnim, colorSetting, now);
                case "Бокс"   -> renderBox(vc, mat, renderTarget.getWidth(), h, renderTarget.hurtTime, fadeAnim, colorSetting, now);
                case "Маркер" -> renderMarker(vc, mat, w, timeSec, fadeAnim, colorSetting, now);
                default       -> renderRing(vc, mat, w, h, timeSec, fadeAnim, colorSetting, now);
            }
        }

        matrices.pop();
    }

    // Реальные светящиеся призраки (гладкие glowing-сферы, всегда повёрнутые к камере, со шлейфом и белым ядром)
    private static void renderRealGhosts(VertexConsumer vc, Matrix4f mat, Vec3d targetPos, Vec3d camPos,
                                         float w, float h, double t, float fade,
                                         Setting.ColorSetting col, long now) {
        float radius = w * 0.72f + 0.16f;
        int ghosts = 3;
        int trailLen = 22;

        for (int g = 0; g < ghosts; g++) {
            double baseAngle = t * 2.8 + (Math.PI * 2.0 * g) / ghosts;
            double phase = g * (Math.PI * 2.0 / ghosts);

            for (int s = trailLen - 1; s >= 0; s--) {
                float p = 1.0f - (s / (float) trailLen);
                double ang = baseAngle - s * 0.11;
                float gx = (float) Math.cos(ang) * radius;
                float gz = (float) Math.sin(ang) * radius;
                float gy = (float) (h * 0.52 + Math.sin(t * 2.3 + phase - s * 0.14) * (h * 0.34));

                Vec3d orbWorld = targetPos.add(gx, gy, gz);
                Vec3d toCam = camPos.subtract(orbWorld);
                if (toCam.lengthSquared() < 1e-5) toCam = new Vec3d(0, 0, 1);
                toCam = toCam.normalize();

                Vec3d worldUp = new Vec3d(0, 1, 0);
                Vec3d right = worldUp.crossProduct(toCam);
                if (right.lengthSquared() < 1e-4) right = new Vec3d(1, 0, 0);
                else right = right.normalize();
                Vec3d up = toCam.crossProduct(right).normalize();

                float orbSize = (0.09f + p * 0.22f) * (w > 1.0f ? 1.15f : 1.0f);
                int[] rgb = getRgb(col, now, (g / (float) ghosts) + s * 0.015f);
                int glowAlpha = Math.round(215 * fade * (float) Math.pow(p, 1.55));

                drawBillboardQuad(vc, mat, gx, gy, gz, right, up, orbSize, rgb[0], rgb[1], rgb[2], glowAlpha);

                // Яркое белое ядро у головы и передней части призрака
                if (s < 5) {
                    float coreFactor = 1.0f - s / 5.0f;
                    int coreAlpha = Math.round(235 * fade * coreFactor);
                    drawBillboardQuad(vc, mat, gx, gy, gz, right, up, orbSize * 0.52f, 255, 255, 255, coreAlpha);
                }
            }
        }
    }

    private static void drawBillboardQuad(VertexConsumer vc, Matrix4f mat,
                                          float cx, float cy, float cz,
                                          Vec3d right, Vec3d up, float halfSize,
                                          int r, int g, int b, int a) {
        if (a <= 2) return;
        float rx = (float) right.x * halfSize, ry = (float) right.y * halfSize, rz = (float) right.z * halfSize;
        float ux = (float) up.x * halfSize, uy = (float) up.y * halfSize, uz = (float) up.z * halfSize;

        float x1 = cx - rx - ux, y1 = cy - ry - uy, z1 = cz - rz - uz;
        float x2 = cx + rx - ux, y2 = cy + ry - uy, z2 = cz + rz - uz;
        float x3 = cx + rx + ux, y3 = cy + ry + uy, z3 = cz + rz + uz;
        float x4 = cx - rx + ux, y4 = cy - ry + uy, z4 = cz - rz + uz;

        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;
        int overlay = OverlayTexture.DEFAULT_UV;

        vc.vertex(mat, x1, y1, z1).color(r, g, b, a).texture(0f, 1f).overlay(overlay).light(light).normal(0f, 1f, 0f);
        vc.vertex(mat, x2, y2, z2).color(r, g, b, a).texture(1f, 1f).overlay(overlay).light(light).normal(0f, 1f, 0f);
        vc.vertex(mat, x3, y3, z3).color(r, g, b, a).texture(1f, 0f).overlay(overlay).light(light).normal(0f, 1f, 0f);
        vc.vertex(mat, x4, y4, z4).color(r, g, b, a).texture(0f, 0f).overlay(overlay).light(light).normal(0f, 1f, 0f);

        vc.vertex(mat, x1, y1, z1).color(r, g, b, a).texture(0f, 1f).overlay(overlay).light(light).normal(0f, 1f, 0f);
        vc.vertex(mat, x4, y4, z4).color(r, g, b, a).texture(0f, 0f).overlay(overlay).light(light).normal(0f, 1f, 0f);
        vc.vertex(mat, x3, y3, z3).color(r, g, b, a).texture(1f, 0f).overlay(overlay).light(light).normal(0f, 1f, 0f);
        vc.vertex(mat, x2, y2, z2).color(r, g, b, a).texture(1f, 1f).overlay(overlay).light(light).normal(0f, 1f, 0f);
    }

    private static void renderRing(VertexConsumer vc, Matrix4f mat, float w, float h,
                                   double t, float fade, Setting.ColorSetting col, long now) {
        float radius = (w * 0.65f) + 0.12f;
        float yCenter = (float) ((Math.sin(t * 2.4) * 0.5 + 0.5) * h);
        float yTrail = (float) ((Math.sin((t - 0.14) * 2.4) * 0.5 + 0.5) * h);

        int steps = 40;
        for (int i = 0; i < steps; i++) {
            double a0 = (Math.PI * 2.0 * i) / steps;
            double a1 = (Math.PI * 2.0 * (i + 1)) / steps;
            float x0 = (float) Math.cos(a0) * radius;
            float z0 = (float) Math.sin(a0) * radius;
            float x1 = (float) Math.cos(a1) * radius;
            float z1 = (float) Math.sin(a1) * radius;

            int[] rgb = getRgb(col, now, i / (float) steps);
            int aHead = Math.round(230 * fade);
            int aTail = Math.round(15 * fade);

            doubleSidedQuad(vc, mat, x0, yCenter, z0, x1, yCenter, z1, x1, yTrail, z1, x0, yTrail, z0,
                    rgb[0], rgb[1], rgb[2], Math.round(115 * fade), aTail);
            doubleSidedQuad(vc, mat, x0, yCenter + 0.025f, z0, x1, yCenter + 0.025f, z1, x1, yCenter - 0.025f, z1, x0, yCenter - 0.025f, z0,
                    rgb[0], rgb[1], rgb[2], aHead, aHead);
        }
    }

    private static void renderDiamonds(VertexConsumer vc, Matrix4f mat, float w, float h,
                                       double t, float fade, Setting.ColorSetting col, long now) {
        float radius = w * 0.78f + 0.18f;
        int count = 4;
        for (int i = 0; i < count; i++) {
            double ang = t * 2.1 + (Math.PI * 2.0 * i) / count;
            float dx = (float) Math.cos(ang) * radius;
            float dz = (float) Math.sin(ang) * radius;
            float dy = (float) (h * 0.55 + Math.sin(t * 3.0 + i * 1.5) * 0.18);

            int[] rgb = getRgb(col, now, i / (float) count);
            drawTallDiamond(vc, mat, dx, dy, dz, 0.11f, 0.22f, rgb[0], rgb[1], rgb[2], Math.round(220 * fade));
            drawTallDiamond(vc, mat, dx, dy, dz, 0.05f, 0.11f, 255, 255, 255, Math.round(240 * fade));
        }
    }

    private static void renderBox(VertexConsumer vc, Matrix4f mat, float w, float h,
                                  int hurtTime, float fade, Setting.ColorSetting col, long now) {
        float hw = w * 0.52f;
        int[] rgb = getRgb(col, now, 0f);
        if (hurtTime > 0) {
            float hurtMix = Math.min(1.0f, hurtTime / 8.0f);
            rgb[0] = Math.round(rgb[0] + (255 - rgb[0]) * hurtMix);
            rgb[1] = Math.round(rgb[1] * (1.0f - hurtMix * 0.65f));
            rgb[2] = Math.round(rgb[2] * (1.0f - hurtMix * 0.65f));
        }

        int fillA = Math.round((hurtTime > 0 ? 75 : 40) * fade);
        int lineA = Math.round(225 * fade);

        doubleSidedQuad(vc, mat, -hw, 0, -hw, hw, 0, -hw, hw, h, -hw, -hw, h, -hw, rgb[0], rgb[1], rgb[2], fillA, fillA);
        doubleSidedQuad(vc, mat, -hw, 0, hw, hw, 0, hw, hw, h, hw, -hw, h, hw, rgb[0], rgb[1], rgb[2], fillA, fillA);
        doubleSidedQuad(vc, mat, -hw, 0, -hw, -hw, 0, hw, -hw, h, hw, -hw, h, -hw, rgb[0], rgb[1], rgb[2], fillA, fillA);
        doubleSidedQuad(vc, mat, hw, 0, -hw, hw, 0, hw, hw, h, hw, hw, h, -hw, rgb[0], rgb[1], rgb[2], fillA, fillA);

        float t = 0.025f;
        drawRingBand(vc, mat, hw, 0.02f, t, rgb[0], rgb[1], rgb[2], lineA);
        drawRingBand(vc, mat, hw, h, t, rgb[0], rgb[1], rgb[2], lineA);
    }

    private static void renderMarker(VertexConsumer vc, Matrix4f mat, float w,
                                     double t, float fade, Setting.ColorSetting col, long now) {
        float y = 0.04f;
        float rOuter = w * 0.72f + 0.18f;
        float rInner = rOuter * 0.62f;
        int alpha = Math.round(220 * fade);

        int steps = 36;
        for (int i = 0; i < steps; i++) {
            double a0 = (Math.PI * 2.0 * i) / steps + t * 1.6;
            double a1 = (Math.PI * 2.0 * (i + 1)) / steps + t * 1.6;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            int[] rgb = getRgb(col, now, i / (float) steps);

            doubleSidedQuad(vc, mat,
                    c0 * (rOuter - 0.06f), y, s0 * (rOuter - 0.06f),
                    c1 * (rOuter - 0.06f), y, s1 * (rOuter - 0.06f),
                    c1 * rOuter, y, s1 * rOuter,
                    c0 * rOuter, y, s0 * rOuter,
                    rgb[0], rgb[1], rgb[2], alpha, alpha);

            if ((i % 9) < 5) {
                doubleSidedQuad(vc, mat,
                        c0 * (rInner - 0.05f), y, s0 * (rInner - 0.05f),
                        c1 * (rInner - 0.05f), y, s1 * (rInner - 0.05f),
                        c1 * rInner, y, s1 * rInner,
                        c0 * rInner, y, s0 * rInner,
                        255, 255, 255, alpha, alpha);
            }
        }
    }

    private static void drawRingBand(VertexConsumer vc, Matrix4f mat, float hw, float y, float t, int r, int g, int b, int a) {
        doubleSidedQuad(vc, mat, -hw, y, -hw, hw, y, -hw, hw, y + t, -hw, -hw, y + t, -hw, r, g, b, a, a);
        doubleSidedQuad(vc, mat, -hw, y, hw, hw, y, hw, hw, y + t, hw, -hw, y + t, hw, r, g, b, a, a);
        doubleSidedQuad(vc, mat, -hw, y, -hw, -hw, y, hw, -hw, y + t, hw, -hw, y + t, -hw, r, g, b, a, a);
        doubleSidedQuad(vc, mat, hw, y, -hw, hw, y, hw, hw, y + t, hw, hw, y + t, -hw, r, g, b, a, a);
    }

    private static void drawTallDiamond(VertexConsumer vc, Matrix4f mat, float x, float y, float z, float rw, float rh, int r, int g, int b, int a) {
        if (a <= 2) return;
        float topY = y + rh;
        float botY = y - rh;
        doubleSidedQuad(vc, mat, x, topY, z, x, topY, z, x + rw, y, z, x, y, z + rw, r, g, b, a, a);
        doubleSidedQuad(vc, mat, x, topY, z, x, topY, z, x, y, z - rw, x + rw, y, z, r, g, b, a, a);
        doubleSidedQuad(vc, mat, x, topY, z, x, topY, z, x - rw, y, z, x, y, z - rw, r, g, b, a, a);
        doubleSidedQuad(vc, mat, x, topY, z, x, topY, z, x, y, z + rw, x - rw, y, z, r, g, b, a, a);

        doubleSidedQuad(vc, mat, x, botY, z, x, botY, z, x, y, z + rw, x + rw, y, z, r, g, b, a, a);
        doubleSidedQuad(vc, mat, x, botY, z, x, botY, z, x + rw, y, z, x, y, z - rw, r, g, b, a, a);
        doubleSidedQuad(vc, mat, x, botY, z, x, botY, z, x - rw, y, z, x, y, z - rw, r, g, b, a, a);
        doubleSidedQuad(vc, mat, x, botY, z, x, botY, z, x - rw, y, z, x, y, z + rw, r, g, b, a, a);
    }

    private static void doubleSidedQuad(VertexConsumer vc, Matrix4f mat,
                                        float x1, float y1, float z1,
                                        float x2, float y2, float z2,
                                        float x3, float y3, float z3,
                                        float x4, float y4, float z4,
                                        int r, int g, int b, int aTop, int aBot) {
        if (aTop <= 2 && aBot <= 2) return;
        vc.vertex(mat, x1, y1, z1).color(r, g, b, aTop);
        vc.vertex(mat, x2, y2, z2).color(r, g, b, aTop);
        vc.vertex(mat, x3, y3, z3).color(r, g, b, aBot);
        vc.vertex(mat, x4, y4, z4).color(r, g, b, aBot);

        vc.vertex(mat, x1, y1, z1).color(r, g, b, aTop);
        vc.vertex(mat, x4, y4, z4).color(r, g, b, aBot);
        vc.vertex(mat, x3, y3, z3).color(r, g, b, aBot);
        vc.vertex(mat, x2, y2, z2).color(r, g, b, aTop);
    }

    private static int[] getRgb(Setting.ColorSetting c, long now, float offset) {
        return c != null ? c.getRgb(now, offset) : new int[]{244, 114, 182};
    }
}