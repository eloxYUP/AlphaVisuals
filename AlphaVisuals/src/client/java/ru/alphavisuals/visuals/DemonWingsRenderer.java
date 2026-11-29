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

public class DemonWingsRenderer {
    public static void init() {
        WorldRenderEvents.AFTER_ENTITIES.register(DemonWingsRenderer::onRenderWorld);
    }

    private static void onRenderWorld(WorldRenderContext context) {
        VisualModule mod = ModuleManager.get("Demon Wings");
        if (mod == null || !mod.isEnabled()) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;

        float scale = 1.0f;
        float flapSpeed = 1.0f;
        boolean firstPerson = false;
        Setting.ColorSetting colorSetting = null;

        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.SliderSetting sl && s.getName().equals("Размер")) scale = sl.getFloat();
            else if (s instanceof Setting.SliderSetting sl && s.getName().equals("Скорость взмаха")) flapSpeed = sl.getFloat();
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

        float bodyYaw = MathHelper.lerpAngleDegrees(tickProgress, mc.player.lastBodyYaw, mc.player.bodyYaw);
        boolean sneaking = mc.player.isInSneakingPose();
        double backY = playerPos.y + (sneaking ? 0.96 : 1.18);

        long now = System.currentTimeMillis();
        // В воздухе крылья машут быстрее и шире
        boolean inAir = !mc.player.isOnGround();
        double speed = (inAir ? 5.2 : 2.3) * flapSpeed;
        float flapAngle = (float) Math.sin((now / 1000.0) * speed) * (inAir ? 24.0f : 11.0f);

        int[] rgb = colorSetting != null ? colorSetting.getRgb(now, 0f) : new int[]{244, 63, 94};

        matrices.push();
        matrices.translate(playerPos.x - cam.x, backY - cam.y, playerPos.z - cam.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-bodyYaw));
        if (sneaking) {
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(25f));
        }

        VertexConsumer vc = consumers.getBuffer(RenderLayers.lightning());

        // Рисуем левое и правое крыло
        drawWing(matrices, vc, 1.0f, scale, flapAngle, rgb);
        drawWing(matrices, vc, -1.0f, scale, flapAngle, rgb);

        matrices.pop();
    }

    private static void drawWing(MatrixStack matrices, VertexConsumer vc, float side, float scale, float flapAngle, int[] rgb) {
        matrices.push();
        // Крепление к лопатке на спине (-Z)
        matrices.translate(side * 0.14f, 0.08f, -0.14f);
        // Базовый отвод крыльев назад и взмах вокруг вертикальной оси
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(side * (-26.0f + flapAngle)));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * (flapAngle * 0.35f)));
        matrices.scale(scale, scale, scale);

        Matrix4f mat = matrices.peek().getPositionMatrix();

        // Узлы костяного каркаса крыла демона
        Vec3d root = new Vec3d(0, 0, 0);
        Vec3d elbow = new Vec3d(side * 0.36f, 0.24f, -0.10f);
        Vec3d peak = new Vec3d(side * 0.72f, 0.56f, -0.22f);
        Vec3d spike = new Vec3d(side * 0.78f, 0.72f, -0.20f); // Острый коготь сверху

        // 3 луча перепонки (пальца крыла)
        Vec3d finger1 = new Vec3d(side * 1.18f, 0.22f, -0.34f); // Внешний длинный край
        Vec3d finger2 = new Vec3d(side * 0.88f, -0.18f, -0.28f); // Средний зубец
        Vec3d finger3 = new Vec3d(side * 0.50f, -0.34f, -0.18f); // Внутренний зубец
        Vec3d bodyLow = new Vec3d(side * 0.05f, -0.28f, -0.02f); // Нижнее крепление у поясницы

        // Тёмный цвет костей + яркий цвет перепонки
        int boneR = Math.max(25, rgb[0] / 3);
        int boneG = Math.max(12, rgb[1] / 3);
        int boneB = Math.max(20, rgb[2] / 3);

        // 1. Полупрозрачная перепонка крыла (двусторонние треугольники в виде quad)
        int memAlpha = 140;
        membraneTri(vc, mat, root, elbow, bodyLow, rgb[0], rgb[1], rgb[2], memAlpha);
        membraneTri(vc, mat, elbow, finger3, bodyLow, rgb[0], rgb[1], rgb[2], memAlpha);
        membraneTri(vc, mat, elbow, peak, finger3, rgb[0], rgb[1], rgb[2], memAlpha);
        membraneTri(vc, mat, peak, finger2, finger3, rgb[0], rgb[1], rgb[2], memAlpha - 15);
        membraneTri(vc, mat, peak, finger1, finger2, rgb[0], rgb[1], rgb[2], memAlpha - 25);

        // 2. Костяной каркас и пальцы крыла (объёмные рёбра)
        drawBone(vc, mat, root, elbow, 0.032f, 0.025f, boneR, boneG, boneB);
        drawBone(vc, mat, elbow, peak, 0.025f, 0.020f, boneR, boneG, boneB);
        drawBone(vc, mat, peak, spike, 0.020f, 0.004f, rgb[0], rgb[1], rgb[2]);

        drawBone(vc, mat, peak, finger1, 0.018f, 0.005f, boneR, boneG, boneB);
        drawBone(vc, mat, peak, finger2, 0.016f, 0.005f, boneR, boneG, boneB);
        drawBone(vc, mat, elbow, finger3, 0.015f, 0.005f, boneR, boneG, boneB);

        // Светящаяся кайма вдоль верхнего хребта крыла
        drawBone(vc, mat, root, elbow, 0.042f, 0.034f, rgb[0], rgb[1], rgb[2], 90);
        drawBone(vc, mat, elbow, peak, 0.034f, 0.028f, rgb[0], rgb[1], rgb[2], 90);

        matrices.pop();
    }

    private static void membraneTri(VertexConsumer vc, Matrix4f mat, Vec3d a, Vec3d b, Vec3d c, int r, int g, int bl, int alpha) {
        quad(vc, mat,
                (float) a.x, (float) a.y, (float) a.z,
                (float) b.x, (float) b.y, (float) b.z,
                (float) c.x, (float) c.y, (float) c.z,
                (float) c.x, (float) c.y, (float) c.z,
                r, g, bl, alpha);
        quad(vc, mat,
                (float) a.x, (float) a.y, (float) a.z,
                (float) c.x, (float) c.y, (float) c.z,
                (float) b.x, (float) b.y, (float) b.z,
                (float) b.x, (float) b.y, (float) b.z,
                r, g, bl, alpha);
    }

    private static void drawBone(VertexConsumer vc, Matrix4f mat, Vec3d a, Vec3d b, float r1, float r2, int r, int g, int bl) {
        drawBone(vc, mat, a, b, r1, r2, r, g, bl, 235);
    }

    private static void drawBone(VertexConsumer vc, Matrix4f mat, Vec3d a, Vec3d b, float r1, float r2, int r, int g, int bl, int alpha) {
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