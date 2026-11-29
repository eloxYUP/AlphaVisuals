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

public class AngelWingsRenderer {
    public static void init() {
        WorldRenderEvents.AFTER_ENTITIES.register(AngelWingsRenderer::onRenderWorld);
    }

    private static void onRenderWorld(WorldRenderContext context) {
        if (!ModuleManager.isEnabled("Angel Wings")) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;
        if (mc.options.getPerspective().isFirstPerson()) return;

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
        boolean inAir = !mc.player.isOnGround();
        double speed = inAir ? 4.4 : 2.0;
        float flapAngle = (float) Math.sin((now / 1000.0) * speed) * (inAir ? 20.0f : 9.0f);

        matrices.push();
        matrices.translate(playerPos.x - cam.x, backY - cam.y, playerPos.z - cam.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-bodyYaw));
        if (sneaking) {
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(25f));
        }

        VertexConsumer vc = consumers.getBuffer(RenderLayers.lightning());
        drawWing(matrices, vc, 1.0f, flapAngle, now);
        drawWing(matrices, vc, -1.0f, flapAngle, now);

        matrices.pop();
    }

    private static void drawWing(MatrixStack matrices, VertexConsumer vc, float side, float flapAngle, long now) {
        matrices.push();
        matrices.translate(side * 0.13f, 0.10f, -0.14f);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(side * (-24.0f + flapAngle)));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * (flapAngle * 0.30f)));

        Matrix4f mat = matrices.peek().getPositionMatrix();

        // Верхняя дуга крыла (плечо -> вершина)
        Vec3d root = new Vec3d(0, 0, 0);
        Vec3d arch = new Vec3d(side * 0.34f, 0.30f, -0.06f);
        Vec3d tip = new Vec3d(side * 0.78f, 0.44f, -0.16f);

        drawBeam(vc, mat, root, arch, 0.032f, 0.026f, 255, 250, 235, 235);
        drawBeam(vc, mat, arch, tip, 0.026f, 0.015f, 255, 245, 210, 235);

        // 8 длинных маховых перьев (веер с мягким волнообразным изгибом)
        int primaryCount = 8;
        for (int i = 0; i < primaryCount; i++) {
            float t = i / (float) (primaryCount - 1);
            Vec3d base = lerpVec(root, tip, 0.18f + t * 0.82f);

            float wave = (float) Math.sin(now * 0.0035 - i * 0.45) * 0.03f;
            float len = 0.42f + (float) Math.sin(t * Math.PI * 0.85) * 0.34f;
            float spreadX = side * (0.14f + t * 0.46f);
            float dropY = -(0.34f + (1.0f - t) * 0.24f) + len * 0.12f;
            float backZ = -(0.06f + t * 0.18f) + wave;

            Vec3d end = base.add(spreadX, dropY, backZ);
            Vec3d sideOff = new Vec3d(side * 0.045f, 0.025f, 0.0f);

            // Золотисто-белое перо с переливом к краю
            int r = 255;
            int g = Math.round(252 - t * 18);
            int b = Math.round(240 - t * 55);
            drawFeather(vc, mat, base, end, sideOff, r, g, b, 200);
        }

        // 5 верхних пушистых кроющих перьев (второй ярус)
        int secondaryCount = 5;
        for (int i = 0; i < secondaryCount; i++) {
            float t = i / (float) (secondaryCount - 1);
            Vec3d base = lerpVec(root, arch, 0.20f + t * 0.80f).add(0, 0.01f, 0.01f);
            Vec3d end = base.add(side * (0.16f + t * 0.22f), -(0.18f + (1.0f - t) * 0.10f), -0.05f);
            Vec3d sideOff = new Vec3d(side * 0.04f, 0.02f, 0.0f);
            drawFeather(vc, mat, base, end, sideOff, 255, 232, 165, 210);
        }

        matrices.pop();
    }

    private static void drawFeather(VertexConsumer vc, Matrix4f mat, Vec3d base, Vec3d tip, Vec3d widthVec,
                                    int r, int g, int b, int alpha) {
        Vec3d bL = base.subtract(widthVec);
        Vec3d bR = base.add(widthVec);
        Vec3d mid = lerpVec(base, tip, 0.55f);
        Vec3d mL = mid.subtract(widthVec.multiply(1.15));
        Vec3d mR = mid.add(widthVec.multiply(1.15));

        // Нижняя широкая часть пера
        doubleQuad(vc, mat, bL, bR, mR, mL, 255, 255, 255, alpha);
        // Сужающийся светящийся кончик пера
        doubleQuad(vc, mat, mL, mR, tip, tip, r, g, b, Math.round(alpha * 0.85f));
    }

    private static void drawBeam(VertexConsumer vc, Matrix4f mat, Vec3d a, Vec3d b, float r1, float r2,
                                 int r, int g, int bl, int alpha) {
        float x1 = (float) a.x, y1 = (float) a.y, z1 = (float) a.z;
        float x2 = (float) b.x, y2 = (float) b.y, z2 = (float) b.z;
        quad(vc, mat, x1 - r1, y1, z1 - r1, x1 + r1, y1, z1 - r1, x2 + r2, y2, z2 - r2, x2 - r2, y2, z2 - r2, r, g, bl, alpha);
        quad(vc, mat, x1 + r1, y1, z1 - r1, x1 + r1, y1, z1 + r1, x2 + r2, y2, z2 + r2, x2 + r2, y2, z2 - r2, r, g, bl, alpha);
        quad(vc, mat, x1 + r1, y1, z1 + r1, x1 - r1, y1, z1 + r1, x2 - r2, y2, z2 + r2, x2 + r2, y2, z2 + r2, r, g, bl, alpha);
        quad(vc, mat, x1 - r1, y1, z1 + r1, x1 - r1, y1, z1 - r1, x2 - r2, y2, z2 - r2, x2 - r2, y2, z2 + r2, r, g, bl, alpha);
    }

    private static Vec3d lerpVec(Vec3d a, Vec3d b, float t) {
        return new Vec3d(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t);
    }

    private static void doubleQuad(VertexConsumer vc, Matrix4f mat, Vec3d a, Vec3d b, Vec3d c, Vec3d d,
                                   int r, int g, int bl, int alpha) {
        quad(vc, mat, (float) a.x, (float) a.y, (float) a.z, (float) b.x, (float) b.y, (float) b.z,
                (float) c.x, (float) c.y, (float) c.z, (float) d.x, (float) d.y, (float) d.z, r, g, bl, alpha);
        quad(vc, mat, (float) a.x, (float) a.y, (float) a.z, (float) d.x, (float) d.y, (float) d.z,
                (float) c.x, (float) c.y, (float) c.z, (float) b.x, (float) b.y, (float) b.z, r, g, bl, alpha);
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