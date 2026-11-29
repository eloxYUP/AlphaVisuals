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
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Random;

public class JumpCirclesRenderer {
    private static final List<JumpCircle> CIRCLES = new ArrayList<>();
    private static long lastJumpMs = 0L;

    private static Identifier glowTexId = null;
    private static GpuSampler linearSampler = null;

    private record JumpCircle(Vec3d pos, long createdAtMs, long seed) {}

    public static void init() {
        WorldRenderEvents.AFTER_ENTITIES.register(JumpCirclesRenderer::onRenderWorld);
    }

    public static void onPlayerJump() {
        if (!ModuleManager.isEnabled("Jump Circles")) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return;

        long now = System.currentTimeMillis();
        if (now - lastJumpMs < 120L) return;
        lastJumpMs = now;

        CIRCLES.add(new JumpCircle(new Vec3d(mc.player.getX(), mc.player.getY() + 0.04, mc.player.getZ()), now, now ^ 0x9E3779B97F4A7C15L));
    }

    private static Identifier getGlowTexture() {
        if (glowTexId != null) return glowTexId;
        int size = 64;
        NativeImage img = new NativeImage(size, size, false);
        float center = (size - 1) / 2.0f;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float dx = (x - center) / center;
                float dy = (y - center) / center;
                float dist = (float) Math.sqrt(dx * dx + dy * dy);
                float falloff = Math.max(0.0f, 1.0f - dist);
                float glow = (float) Math.pow(falloff, 2.2);
                img.setColorArgb(x, y, (Math.min(255, Math.round(glow * 255.0f)) << 24) | 0x00FFFFFF);
            }
        }
        if (linearSampler == null) {
            linearSampler = RenderSystem.getDevice().createSampler(
                    AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                    FilterMode.LINEAR, FilterMode.LINEAR,
                    1, OptionalDouble.empty()
            );
        }
        glowTexId = Identifier.of("alphavisuals", "jump_glow_orb");
        NativeImageBackedTexture tex = new NativeImageBackedTexture(() -> glowTexId.toString(), img) {
            @Override
            public GpuSampler getSampler() {
                return linearSampler;
            }
        };
        tex.upload();
        MinecraftClient.getInstance().getTextureManager().registerTexture(glowTexId, tex);
        return glowTexId;
    }

    private static void onRenderWorld(WorldRenderContext context) {
        if (CIRCLES.isEmpty()) return;

        VisualModule mod = ModuleManager.get("Jump Circles");
        if (mod == null || !mod.isEnabled()) {
            CIRCLES.clear();
            return;
        }

        String mode = "Круг";
        float maxRadius = 1.25f;
        float speed = 1.0f;
        Setting.ColorSetting colorSetting = null;

        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.ModeSetting m && s.getName().equals("Режим")) mode = m.get();
            else if (s instanceof Setting.SliderSetting sl && s.getName().equals("Радиус")) maxRadius = sl.getFloat();
            else if (s instanceof Setting.SliderSetting sl && s.getName().equals("Скорость")) speed = sl.getFloat();
            else if (s instanceof Setting.ColorSetting c) colorSetting = c;
        }

        MinecraftClient mc = MinecraftClient.getInstance();
        MatrixStack matrices = context.matrices();
        VertexConsumerProvider consumers = context.consumers();
        if (matrices == null || consumers == null) return;

        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();
        long now = System.currentTimeMillis();
        long lifetimeMs = Math.round(950.0 / speed);

        matrices.push();
        matrices.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f mat = matrices.peek().getPositionMatrix();

        if (mode.equals("Частицы")) {
            VertexConsumer vc = consumers.getBuffer(RenderLayers.entityTranslucentEmissive(getGlowTexture(), false));
            Iterator<JumpCircle> it = CIRCLES.iterator();
            while (it.hasNext()) {
                JumpCircle c = it.next();
                float age = (now - c.createdAtMs) / (float) lifetimeMs;
                if (age >= 1.0f) {
                    it.remove();
                    continue;
                }
                renderParticlesMode(vc, mat, c, cam, age, maxRadius, colorSetting, now);
            }
        } else {
            VertexConsumer vc = consumers.getBuffer(RenderLayers.lightning());
            Iterator<JumpCircle> it = CIRCLES.iterator();
            while (it.hasNext()) {
                JumpCircle c = it.next();
                float age = (now - c.createdAtMs) / (float) lifetimeMs;
                if (age >= 1.0f) {
                    it.remove();
                    continue;
                }

                float eased = 1.0f - (float) Math.pow(1.0f - age, 2.2);
                float outerR = 0.15f + eased * maxRadius;
                int alpha = Math.round(230 * (1.0f - age));

                switch (mode) {
                    case "Волна"   -> renderWave(vc, mat, c.pos, outerR, alpha, colorSetting, now);
                    case "Звезда"  -> renderStar(vc, mat, c.pos, outerR, age, alpha, colorSetting, now);
                    case "Портал"  -> renderPortal(vc, mat, c.pos, outerR, age, alpha, colorSetting, now);
                    case "Квадрат" -> renderSquare(vc, mat, c.pos, outerR, age, alpha, colorSetting, now);
                    default        -> renderClassic(vc, mat, c.pos, outerR, alpha, colorSetting, now);
                }
            }
        }

        matrices.pop();
    }

    // 1. Классическое двойное кольцо
    private static void renderClassic(VertexConsumer vc, Matrix4f mat, Vec3d pos, float outerR, int alpha,
                                      Setting.ColorSetting col, long now) {
        float innerR = Math.max(0.05f, outerR - 0.16f);
        drawRing(vc, mat, pos, innerR, outerR, alpha, alpha, 0.0f, col, now);
        if (outerR > 0.35f) {
            float r2Out = outerR * 0.62f;
            float r2In = Math.max(0.02f, r2Out - 0.07f);
            drawRing(vc, mat, pos, r2In, r2Out, Math.round(alpha * 0.65f), Math.round(alpha * 0.65f), 0.0f, col, now);
        }
    }

    // 2. Волна с градиентным затуханием от края к центру
    private static void renderWave(VertexConsumer vc, Matrix4f mat, Vec3d pos, float outerR, int alpha,
                                   Setting.ColorSetting col, long now) {
        float bandW = Math.min(outerR * 0.68f, 0.52f);
        float innerR = Math.max(0.02f, outerR - bandW);
        drawRing(vc, mat, pos, innerR, outerR, 4, Math.round(alpha * 0.88f), 0.0f, col, now);
        drawRing(vc, mat, pos, Math.max(0.02f, outerR - 0.05f), outerR, alpha, alpha, 0.0f, col, now);
    }

    // 3. Вращающаяся звезда (гексаграмма) + внешнее кольцо
    private static void renderStar(VertexConsumer vc, Matrix4f mat, Vec3d pos, float outerR, float age, int alpha,
                                   Setting.ColorSetting col, long now) {
        drawRing(vc, mat, pos, Math.max(0.04f, outerR - 0.08f), outerR, alpha, alpha, 0.0f, col, now);

        float rot = age * 2.4f;
        float rStar = outerR * 0.88f;
        int[] rgb = col != null ? col.getRgb(now, 0.2f) : new int[]{244, 114, 182};

        // Два встречных треугольника (6-конечная звезда)
        for (int tri = 0; tri < 2; tri++) {
            float baseAng = rot + (tri == 1 ? (float) Math.PI / 3.0f : 0.0f);
            for (int i = 0; i < 3; i++) {
                double a0 = baseAng + (Math.PI * 2.0 * i) / 3.0;
                double a1 = baseAng + (Math.PI * 2.0 * (i + 1)) / 3.0;
                float x1 = (float) (pos.x + Math.cos(a0) * rStar);
                float z1 = (float) (pos.z + Math.sin(a0) * rStar);
                float x2 = (float) (pos.x + Math.cos(a1) * rStar);
                float z2 = (float) (pos.z + Math.sin(a1) * rStar);
                drawBeamOnGround(vc, mat, x1, (float) pos.y, z1, x2, z2, 0.032f, rgb[0], rgb[1], rgb[2], alpha);
            }
        }
    }

    // 4. Спиральный портал
    private static void renderPortal(VertexConsumer vc, Matrix4f mat, Vec3d pos, float outerR, float age, int alpha,
                                     Setting.ColorSetting col, long now) {
        float rot = age * 5.2f;
        int arms = 5;
        int segs = 12;

        for (int arm = 0; arm < arms; arm++) {
            double armBase = rot + (Math.PI * 2.0 * arm) / arms;
            for (int s = 0; s < segs; s++) {
                float t0 = s / (float) segs;
                float t1 = (s + 1) / (float) segs;
                float r0 = 0.06f + t0 * outerR;
                float r1 = 0.06f + t1 * outerR;
                double a0 = armBase + t0 * 1.9;
                double a1 = armBase + t1 * 1.9;

                float x1 = (float) (pos.x + Math.cos(a0) * r0);
                float z1 = (float) (pos.z + Math.sin(a0) * r0);
                float x2 = (float) (pos.x + Math.cos(a1) * r1);
                float z2 = (float) (pos.z + Math.sin(a1) * r1);

                int[] rgb = col != null ? col.getRgb(now, (arm / (float) arms) + t0 * 0.25f) : new int[]{244, 114, 182};
                int segAlpha = Math.round(alpha * (1.0f - t0 * 0.55f));
                drawBeamOnGround(vc, mat, x1, (float) pos.y, z1, x2, z2, 0.038f * (1.0f - t0 * 0.4f),
                        rgb[0], rgb[1], rgb[2], segAlpha);
            }
        }
        drawRing(vc, mat, pos, Math.max(0.04f, outerR - 0.06f), outerR, Math.round(alpha * 0.7f), Math.round(alpha * 0.7f), rot, col, now);
    }

    // 5. Светящиеся частицы-орбы по кругу и вверх
    private static void renderParticlesMode(VertexConsumer vc, Matrix4f mat, JumpCircle c, Vec3d camPos,
                                            float age, float maxRadius, Setting.ColorSetting col, long now) {
        Random rng = new Random(c.seed);
        int count = 20;
        float eased = 1.0f - (float) Math.pow(1.0f - age, 2.0);
        float fade = (age < 0.15f) ? (age / 0.15f) : (1.0f - (age - 0.15f) / 0.85f);

        for (int i = 0; i < count; i++) {
            double ang = rng.nextDouble() * Math.PI * 2.0 + age * (rng.nextBoolean() ? 1.2 : -1.2);
            double distMul = 0.55 + rng.nextDouble() * 0.65;
            double upSpeed = 0.25 + rng.nextDouble() * 0.55;
            float size = 0.07f + rng.nextFloat() * 0.08f;

            double r = 0.15 + eased * maxRadius * distMul;
            double ox = c.pos.x + Math.cos(ang) * r;
            double oz = c.pos.z + Math.sin(ang) * r;
            double oy = c.pos.y + Math.sin(age * Math.PI) * upSpeed;

            Vec3d orbWorld = new Vec3d(ox, oy, oz);
            Vec3d toCam = camPos.subtract(orbWorld);
            if (toCam.lengthSquared() < 1e-5) toCam = new Vec3d(0, 0, 1);
            toCam = toCam.normalize();

            Vec3d right = new Vec3d(0, 1, 0).crossProduct(toCam);
            right = right.lengthSquared() < 1e-4 ? new Vec3d(1, 0, 0) : right.normalize();
            Vec3d up = toCam.crossProduct(right).normalize();

            int[] rgb = col != null ? col.getRgb(now, i / (float) count) : new int[]{244, 114, 182};
            int alpha = Math.round(230 * Math.max(0.0f, fade));

            drawBillboardQuad(vc, mat, (float) ox, (float) oy, (float) oz, right, up, size, rgb[0], rgb[1], rgb[2], alpha);
            drawBillboardQuad(vc, mat, (float) ox, (float) oy, (float) oz, right, up, size * 0.48f, 255, 255, 255, alpha);
        }
    }

    // 6. Два вращающихся квадрата
    private static void renderSquare(VertexConsumer vc, Matrix4f mat, Vec3d pos, float outerR, float age, int alpha,
                                     Setting.ColorSetting col, long now) {
        float rot1 = age * 2.2f;
        float rot2 = -age * 2.8f + (float) Math.PI / 4.0f;
        drawRotatedSquare(vc, mat, pos, outerR, rot1, 0.045f, alpha, col, now, 0.0f);
        drawRotatedSquare(vc, mat, pos, outerR * 0.68f, rot2, 0.032f, Math.round(alpha * 0.75f), col, now, 0.25f);
    }

    private static void drawRotatedSquare(VertexConsumer vc, Matrix4f mat, Vec3d pos, float r, float rot, float thickness,
                                          int alpha, Setting.ColorSetting col, long now, float colorOff) {
        int[] rgb = col != null ? col.getRgb(now, colorOff) : new int[]{244, 114, 182};
        for (int i = 0; i < 4; i++) {
            double a0 = rot + (Math.PI * 0.5) * i;
            double a1 = rot + (Math.PI * 0.5) * (i + 1);
            float x1 = (float) (pos.x + Math.cos(a0) * r);
            float z1 = (float) (pos.z + Math.sin(a0) * r);
            float x2 = (float) (pos.x + Math.cos(a1) * r);
            float z2 = (float) (pos.z + Math.sin(a1) * r);
            drawBeamOnGround(vc, mat, x1, (float) pos.y, z1, x2, z2, thickness, rgb[0], rgb[1], rgb[2], alpha);
        }
    }

    private static void drawBeamOnGround(VertexConsumer vc, Matrix4f mat,
                                         float x1, float y, float z1, float x2, float z2, float halfW,
                                         int r, int g, int b, int a) {
        if (a <= 2) return;
        float dx = x2 - x1;
        float dz = z2 - z1;
        float len = (float) Math.sqrt(dx * dx + dz * dz);
        if (len < 0.0001f) return;

        float nx = (-dz / len) * halfW;
        float nz = (dx / len) * halfW;

        vc.vertex(mat, x1 - nx, y, z1 - nz).color(r, g, b, a);
        vc.vertex(mat, x1 + nx, y, z1 + nz).color(r, g, b, a);
        vc.vertex(mat, x2 + nx, y, z2 + nz).color(r, g, b, a);
        vc.vertex(mat, x2 - nx, y, z2 - nz).color(r, g, b, a);

        vc.vertex(mat, x1 - nx, y, z1 - nz).color(r, g, b, a);
        vc.vertex(mat, x2 - nx, y, z2 - nz).color(r, g, b, a);
        vc.vertex(mat, x2 + nx, y, z2 + nz).color(r, g, b, a);
        vc.vertex(mat, x1 + nx, y, z1 + nz).color(r, g, b, a);
    }

    private static void drawRing(VertexConsumer vc, Matrix4f mat, Vec3d center, float rIn, float rOut,
                                 int aIn, int aOut, float rotOffset, Setting.ColorSetting colorSetting, long now) {
        if (aIn <= 2 && aOut <= 2) return;
        int steps = 36;
        float cx = (float) center.x;
        float cy = (float) center.y;
        float cz = (float) center.z;

        for (int i = 0; i < steps; i++) {
            double a0 = (Math.PI * 2.0 * i) / steps + rotOffset;
            double a1 = (Math.PI * 2.0 * (i + 1)) / steps + rotOffset;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);

            int[] rgb = colorSetting != null
                    ? colorSetting.getRgb(now, i / (float) steps)
                    : new int[]{244, 114, 182};

            vc.vertex(mat, cx + c0 * rIn, cy, cz + s0 * rIn).color(rgb[0], rgb[1], rgb[2], aIn);
            vc.vertex(mat, cx + c1 * rIn, cy, cz + s1 * rIn).color(rgb[0], rgb[1], rgb[2], aIn);
            vc.vertex(mat, cx + c1 * rOut, cy, cz + s1 * rOut).color(rgb[0], rgb[1], rgb[2], aOut);
            vc.vertex(mat, cx + c0 * rOut, cy, cz + s0 * rOut).color(rgb[0], rgb[1], rgb[2], aOut);

            vc.vertex(mat, cx + c0 * rIn, cy, cz + s0 * rIn).color(rgb[0], rgb[1], rgb[2], aIn);
            vc.vertex(mat, cx + c0 * rOut, cy, cz + s0 * rOut).color(rgb[0], rgb[1], rgb[2], aOut);
            vc.vertex(mat, cx + c1 * rOut, cy, cz + s1 * rOut).color(rgb[0], rgb[1], rgb[2], aOut);
            vc.vertex(mat, cx + c1 * rIn, cy, cz + s1 * rIn).color(rgb[0], rgb[1], rgb[2], aIn);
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
}