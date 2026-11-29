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

public class DragonHeadRenderer {
    public static void init() {
        WorldRenderEvents.AFTER_ENTITIES.register(DragonHeadRenderer::onRenderWorld);
    }

    private static void onRenderWorld(WorldRenderContext context) {
        if (!ModuleManager.isEnabled("Dragon Head")) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;
        if (mc.options.getPerspective().isFirstPerson()) return;

        MatrixStack matrices = context.matrices();
        VertexConsumerProvider consumers = context.consumers();
        if (matrices == null || consumers == null) return;

        float tickProgress = mc.getRenderTickCounter().getTickProgress(false);
        Vec3d playerPos = mc.player.getLerpedPos(tickProgress);
        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();

        float headYaw = MathHelper.lerpAngleDegrees(tickProgress, mc.player.lastHeadYaw, mc.player.headYaw);
        float pitch = mc.player.getPitch(tickProgress);
        double neckY = playerPos.y + mc.player.getStandingEyeHeight() - 0.12;

        matrices.push();
        matrices.translate(playerPos.x - cam.x, neckY - cam.y, playerPos.z - cam.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-headYaw));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(pitch));

        Matrix4f mat = matrices.peek().getPositionMatrix();
        VertexConsumer vc = consumers.getBuffer(RenderLayers.lightning());

        // 1. Обсидиановая броне-пластина черепа и вытянутая морда дракона
        drawBox(vc, mat, -0.26f, 0.25f, -0.26f, 0.26f, 0.38f, 0.28f, 34, 24, 44, 225); // Верх черепа
        drawBox(vc, mat, -0.17f, 0.04f, 0.24f, 0.17f, 0.21f, 0.48f, 40, 28, 52, 235);  // Морда вперёд

        // Светящиеся ноздри на кончике морды
        drawBox(vc, mat, 0.06f, 0.17f, 0.45f, 0.12f, 0.22f, 0.49f, 210, 100, 255, 240);
        drawBox(vc, mat, -0.12f, 0.17f, 0.45f, -0.06f, 0.22f, 0.49f, 210, 100, 255, 240);

        // 2. Светящиеся глаза дракона
        drawDragonEye(vc, mat, 0.12f, 0.16f, 0.265f);
        drawDragonEye(vc, mat, -0.12f, 0.16f, 0.265f);

        // 3. Два длинных рога дракона назад + боковые плавники-уши
        drawDragonHorn(vc, mat, 1.0f);
        drawDragonHorn(vc, mat, -1.0f);
        drawCheekFin(vc, mat, 1.0f);
        drawCheekFin(vc, mat, -1.0f);

        // 4. Спинные шипы-гребни по центру головы
        drawSpike(vc, mat, new Vec3d(0, 0.37f, 0.14f), new Vec3d(0, 0.50f, 0.07f), 0.030f);
        drawSpike(vc, mat, new Vec3d(0, 0.37f, 0.00f), new Vec3d(0, 0.52f, -0.09f), 0.032f);
        drawSpike(vc, mat, new Vec3d(0, 0.37f, -0.14f), new Vec3d(0, 0.50f, -0.24f), 0.028f);

        matrices.pop();
    }

    private static void drawDragonHorn(VertexConsumer vc, Matrix4f mat, float side) {
        Vec3d[] pts = {
                new Vec3d(side * 0.15f, 0.35f, 0.06f),
                new Vec3d(side * 0.22f, 0.43f, -0.10f),
                new Vec3d(side * 0.27f, 0.52f, -0.26f),
                new Vec3d(side * 0.29f, 0.62f, -0.42f)
        };
        float[] rad = {0.056f, 0.044f, 0.030f, 0.006f};

        for (int i = 0; i < pts.length - 1; i++) {
            float t = i / (float) (pts.length - 1);
            int r = Math.round(45 + 150 * t);
            int g = Math.round(25 + 65 * t);
            int b = Math.round(65 + 190 * t);
            drawPrism(vc, mat, pts[i], pts[i + 1], rad[i], rad[i + 1], r, g, b, 240);
            drawPrism(vc, mat, pts[i], pts[i + 1], rad[i] * 1.4f, rad[i + 1] * 1.4f, 195, 95, 255, 85);
        }
    }

    private static void drawCheekFin(VertexConsumer vc, Matrix4f mat, float side) {
        Vec3d base = new Vec3d(side * 0.25f, 0.16f, 0.04f);
        Vec3d tip = new Vec3d(side * 0.42f, 0.24f, -0.22f);
        drawPrism(vc, mat, base, tip, 0.032f, 0.005f, 160, 65, 235, 225);
    }

    private static void drawSpike(VertexConsumer vc, Matrix4f mat, Vec3d base, Vec3d tip, float rad) {
        drawPrism(vc, mat, base, tip, rad, 0.004f, 190, 90, 255, 235);
    }

    private static void drawDragonEye(VertexConsumer vc, Matrix4f mat, float cx, float cy, float z) {
        float w = 0.048f, h = 0.022f;
        quad(vc, mat, cx - w * 1.3f, cy - h * 1.3f, z, cx + w * 1.3f, cy - h * 1.3f, z,
                cx + w * 1.3f, cy + h * 1.3f, z, cx - w * 1.3f, cy + h * 1.3f, z, 195, 70, 255, 165);
        quad(vc, mat, cx - w * 0.7f, cy - h * 0.65f, z + 0.002f, cx + w * 0.7f, cy - h * 0.65f, z + 0.002f,
                cx + w * 0.7f, cy + h * 0.65f, z + 0.002f, cx - w * 0.7f, cy + h * 0.65f, z + 0.002f, 255, 225, 255, 245);
    }

    private static void drawBox(VertexConsumer vc, Matrix4f mat,
                                float x1, float y1, float z1, float x2, float y2, float z2,
                                int r, int g, int b, int a) {
        quad(vc, mat, x1, y1, z1, x2, y1, z1, x2, y2, z1, x1, y2, z1, r, g, b, a);
        quad(vc, mat, x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2, r, g, b, a);
        quad(vc, mat, x1, y1, z1, x1, y1, z2, x1, y2, z2, x1, y2, z1, r, g, b, a);
        quad(vc, mat, x2, y1, z1, x2, y1, z2, x2, y2, z2, x2, y2, z1, r, g, b, a);
        quad(vc, mat, x1, y2, z1, x2, y2, z1, x2, y2, z2, x1, y2, z2, r, g, b, a);
        quad(vc, mat, x1, y1, z1, x2, y1, z1, x2, y1, z2, x1, y1, z2, r, g, b, a);
    }

    private static void drawPrism(VertexConsumer vc, Matrix4f mat, Vec3d a, Vec3d b, float r1, float r2,
                                  int r, int g, int bl, int alpha) {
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