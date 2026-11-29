package ru.alphavisuals.visuals;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;

public class DemonHeadRenderer {
    public static void init() {
        WorldRenderEvents.AFTER_ENTITIES.register(DemonHeadRenderer::onRenderWorld);
    }

    private static void onRenderWorld(WorldRenderContext context) {
        VisualModule mod = ModuleManager.get("Demon Head");
        if (mod == null || !mod.isEnabled()) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;

        float hornScale = 1.0f;
        boolean showEyes = true;
        boolean showHalo = false;
        boolean firstPerson = false;
        Setting.ColorSetting colorSetting = null;

        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.SliderSetting sl && s.getName().equals("Размер рогов")) hornScale = sl.getFloat();
            else if (s instanceof Setting.BoolSetting b && s.getName().equals("Светящиеся глаза")) showEyes = b.get();
            else if (s instanceof Setting.BoolSetting b && s.getName().equals("Демон-нимб")) showHalo = b.get();
            else if (s instanceof Setting.BoolSetting b && s.getName().equals("От первого лица")) firstPerson = b.get();
            else if (s instanceof Setting.ColorSetting c) colorSetting = c;
        }

        if (mc.options.getPerspective().isFirstPerson() && !firstPerson) return;

        MatrixStack matrices = context.matrices();
        VertexConsumerProvider consumers = context.consumers();
        if (matrices == null || consumers == null) return;

        float tickProgress = mc.getRenderTickCounter().getTickProgress(false);
        Vec3d playerPos = mc.player.getLerpedPos(tickProgress);
        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();

        float headYaw = MathHelper.lerpAngleDegrees(tickProgress, mc.player.lastHeadYaw, mc.player.headYaw);
        float pitch = mc.player.getPitch(tickProgress);
        double neckY = playerPos.y + mc.player.getStandingEyeHeight() - 0.12;

        long now = System.currentTimeMillis();
        int[] rgb = colorSetting != null ? colorSetting.getRgb(now, 0f) : new int[]{244, 63, 94};

        matrices.push();
        matrices.translate(playerPos.x - cam.x, neckY - cam.y, playerPos.z - cam.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-headYaw));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(pitch));

        Matrix4f mat = matrices.peek().getPositionMatrix();
        VertexConsumer vc = consumers.getBuffer(RenderLayers.lightning());

        // 1. Левый и правый изогнутый 3D-рог
        drawHorn(vc, mat, 1.0f, hornScale, rgb);
        drawHorn(vc, mat, -1.0f, hornScale, rgb);

        // 2. Светящиеся глаза демона на лице
        if (showEyes) {
            drawDemonEye(vc, mat, 0.095f, 0.135f, 0.256f, rgb);
            drawDemonEye(vc, mat, -0.095f, 0.135f, 0.256f, rgb);
        }

        // 3. Парящий демон-нимб (опционально)
        if (showHalo) {
            drawDemonHalo(vc, mat, 0.62f + (hornScale - 1.0f) * 0.15f, now, colorSetting);
        }

        matrices.pop();
    }

    private static void drawHorn(VertexConsumer vc, Matrix4f mat, float side, float scale, int[] rgb) {
        // Кривая изогнутого рога в локальных координатах головы (+Z вперёд, +Y вверх, side*X вбок)
        Vec3d[] pts = {
                new Vec3d(side * 0.15f, 0.34f, 0.11f),
                new Vec3d(side * (0.22f + 0.05f * scale), 0.42f + 0.04f * scale, 0.06f),
                new Vec3d(side * (0.28f + 0.08f * scale), 0.51f + 0.08f * scale, -0.01f),
                new Vec3d(side * (0.29f + 0.10f * scale), 0.61f + 0.13f * scale, -0.02f),
                new Vec3d(side * (0.25f + 0.08f * scale), 0.70f + 0.18f * scale, 0.05f),
                new Vec3d(side * (0.19f + 0.05f * scale), 0.77f + 0.23f * scale, 0.13f)
        };
        float[] radii = {0.062f * scale, 0.050f * scale, 0.039f * scale, 0.028f * scale, 0.017f * scale, 0.004f};

        for (int i = 0; i < pts.length - 1; i++) {
            float t = i / (float) (pts.length - 1);
            // Градиент от тёмно-насыщенного основания к яркому цветному кончику
            int r = Math.round(45 + (rgb[0] - 45) * (0.35f + 0.65f * t));
            int g = Math.round(15 + (rgb[1] - 15) * (0.35f + 0.65f * t));
            int b = Math.round(25 + (rgb[2] - 25) * (0.35f + 0.65f * t));

            drawTaperedPrism(vc, mat, pts[i], pts[i + 1], radii[i], radii[i + 1], r, g, b, 235);
            // Мягкое светящееся внешнее свечение на кончиках
            drawTaperedPrism(vc, mat, pts[i], pts[i + 1], radii[i] * 1.45f, radii[i + 1] * 1.45f,
                    rgb[0], rgb[1], rgb[2], Math.round(75 + 55 * t));
        }
    }

    private static void drawDemonEye(VertexConsumer vc, Matrix4f mat, float cx, float cy, float z, int[] rgb) {
        float w = 0.042f;
        float h = 0.020f;
        // Внешнее свечение глаза
        quad(vc, mat, cx - w * 1.3f, cy - h * 1.4f, z, cx + w * 1.3f, cy - h * 1.4f, z,
                cx + w * 1.3f, cy + h * 1.4f, z, cx - w * 1.3f, cy + h * 1.4f, z, rgb[0], rgb[1], rgb[2], 150);
        // Яркое белое ядро зрачка
        quad(vc, mat, cx - w * 0.7f, cy - h * 0.65f, z + 0.002f, cx + w * 0.7f, cy - h * 0.65f, z + 0.002f,
                cx + w * 0.7f, cy + h * 0.65f, z + 0.002f, cx - w * 0.7f, cy + h * 0.65f, z + 0.002f, 255, 235, 245, 245);
    }

    private static void drawDemonHalo(VertexConsumer vc, Matrix4f mat, float y, long now, Setting.ColorSetting col) {
        int steps = 32;
        float rOuter = 0.34f;
        float rInner = 0.29f;
        float bob = (float) Math.sin(now * 0.004) * 0.025f;
        float hy = y + bob;

        for (int i = 0; i < steps; i++) {
            double a0 = (Math.PI * 2.0 * i) / steps + now * 0.0015;
            double a1 = (Math.PI * 2.0 * (i + 1)) / steps + now * 0.0015;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            int[] rgb = col != null ? col.getRgb(now, i / (float) steps) : new int[]{244, 63, 94};

            quad(vc, mat, c0 * rInner, hy, s0 * rInner, c1 * rInner, hy, s1 * rInner,
                    c1 * rOuter, hy, s1 * rOuter, c0 * rOuter, hy, s0 * rOuter, rgb[0], rgb[1], rgb[2], 220);
            quad(vc, mat, c0 * rInner, hy, s0 * rInner, c0 * rOuter, hy, s0 * rOuter,
                    c1 * rOuter, hy, s1 * rOuter, c1 * rInner, hy, s1 * rInner, rgb[0], rgb[1], rgb[2], 220);
        }
    }

    private static void drawTaperedPrism(VertexConsumer vc, Matrix4f mat, Vec3d a, Vec3d b,
                                         float r1, float r2, int r, int g, int bl, int alpha) {
        float x1 = (float) a.x, y1 = (float) a.y, z1 = (float) a.z;
        float x2 = (float) b.x, y2 = (float) b.y, z2 = (float) b.z;

        quad(vc, mat, x1 - r1, y1, z1 - r1, x1 + r1, y1, z1 - r1, x2 + r2, y2, z2 - r2, x2 - r2, y2, z2 - r2, r, g, bl, alpha);
        quad(vc, mat, x1 + r1, y1, z1 - r1, x1 + r1, y1, z1 + r1, x2 + r2, y2, z2 + r2, x2 + r2, y2, z2 - r2, r, g, bl, alpha);
        quad(vc, mat, x1 + r1, y1, z1 + r1, x1 - r1, y1, z1 + r1, x2 - r2, y2, z2 + r2, x2 + r2, y2, z2 + r2, r, g, bl, alpha);
        quad(vc, mat, x1 - r1, y1, z1 + r1, x1 - r1, y1, z1 - r1, x2 - r2, y2, z2 - r2, x2 - r2, y2, z2 + r2, r, g, bl, alpha);
    }

    private static void quad(VertexConsumer vc, Matrix4f mat,
                             float x1, float y1, float z1,
                             float x2, float y2, float z2,
                             float x3, float y3, float z3,
                             float x4, float y4, float z4,
                             int r, int g, int b, int a) {
        vc.vertex(mat, x1, y1, z1).color(r, g, b, a);
        vc.vertex(mat, x2, y2, z2).color(r, g, b, a);
        vc.vertex(mat, x3, y3, z3).color(r, g, b, a);
        vc.vertex(mat, x4, y4, z4).color(r, g, b, a);
    }
}