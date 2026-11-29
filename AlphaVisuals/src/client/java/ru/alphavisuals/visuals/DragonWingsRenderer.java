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

public class DragonWingsRenderer {
    public static void init() {
        WorldRenderEvents.AFTER_ENTITIES.register(DragonWingsRenderer::onRenderWorld);
    }

    private static void onRenderWorld(WorldRenderContext context) {
        if (!ModuleManager.isEnabled("Dragon Wings")) return;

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
        double speed = inAir ? 4.8 : 1.9;
        float flapAngle = (float) Math.sin((now / 1000.0) * speed) * (inAir ? 26.0f : 11.0f);

        matrices.push();
        matrices.translate(playerPos.x - cam.x, backY - cam.y, playerPos.z - cam.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-bodyYaw));
        if (sneaking) {
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(25f));
        }

        VertexConsumer vc = consumers.getBuffer(RenderLayers.lightning());
        drawWing(matrices, vc, 1.0f, flapAngle);
        drawWing(matrices, vc, -1.0f, flapAngle);

        matrices.pop();
    }

    private static void drawWing(MatrixStack matrices, VertexConsumer vc, float side, float flapAngle) {
        matrices.push();
        matrices.translate(side * 0.14f, 0.12f, -0.15f);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(side * (-24.0f + flapAngle)));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * (flapAngle * 0.35f)));

        Matrix4f mat = matrices.peek().getPositionMatrix();

        // Мощный скелет крыла Эндер-дракона
        Vec3d shoulder = new Vec3d(0, 0, 0);
        Vec3d elbow = new Vec3d(side * 0.42f, 0.28f, -0.10f);
        Vec3d wrist = new Vec3d(side * 0.88f, 0.62f, -0.22f);
        Vec3d clawTop = new Vec3d(side * 0.94f, 0.82f, -0.18f);
        Vec3d elbowSpike = new Vec3d(side * 0.45f, 0.42f, -0.06f);

        // 4 длинные фаланги (пальцы драконьего крыла)
        Vec3d f1 = new Vec3d(side * 1.56f, 0.38f, -0.38f);
        Vec3d f2 = new Vec3d(side * 1.32f, -0.06f, -0.36f);
        Vec3d f3 = new Vec3d(side * 0.94f, -0.34f, -0.28f);
        Vec3d f4 = new Vec3d(side * 0.52f, -0.44f, -0.18f);
        Vec3d hip = new Vec3d(side * 0.04f, -0.36f, -0.02f);

        // Тёмный обсидиан костей + фиолетово-аметистовая перепонка
        int br = 36, bg = 24, bb = 48;
        int mr = 145, mg = 45, mb = 225;

        // Перепонки крыла
        membraneTri(vc, mat, shoulder, elbow, hip, mr, mg, mb, 145);
        membraneTri(vc, mat, elbow, f4, hip, mr, mg, mb, 145);
        membraneTri(vc, mat, elbow, wrist, f4, mr, mg, mb, 140);
        membraneTri(vc, mat, wrist, f3, f4, mr, mg, mb, 130);
        membraneTri(vc, mat, wrist, f2, f3, mr, mg, mb, 125);
        membraneTri(vc, mat, wrist, f1, f2, mr + 25, mg + 15, mb + 20, 120);

        // Кости крыла
        drawBone(vc, mat, shoulder, elbow, 0.038f, 0.030f, br, bg, bb, 245);
        drawBone(vc, mat, elbow, wrist, 0.030f, 0.024f, br, bg, bb, 245);

        // Острые светящиеся шипы на суставах
        drawBone(vc, mat, elbow, elbowSpike, 0.020f, 0.004f, 195, 85, 255, 240);
        drawBone(vc, mat, wrist, clawTop, 0.024f, 0.004f, 215, 110, 255, 245);

        // Фаланги пальцев
        drawBone(vc, mat, wrist, f1, 0.022f, 0.006f, br, bg, bb, 240);
        drawBone(vc, mat, wrist, f2, 0.019f, 0.005f, br, bg, bb, 240);
        drawBone(vc, mat, wrist, f3, 0.017f, 0.005f, br, bg, bb, 240);
        drawBone(vc, mat, elbow, f4, 0.016f, 0.005f, br, bg, bb, 240);

        // Фиолетовая энерго-аура вдоль главного хребта крыла
        drawBone(vc, mat, shoulder, elbow, 0.048f, 0.038f, 180, 75, 255, 85);
        drawBone(vc, mat, elbow, wrist, 0.038f, 0.030f, 180, 75, 255, 85);

        matrices.pop();
    }

    private static void membraneTri(VertexConsumer vc, Matrix4f mat, Vec3d a, Vec3d b, Vec3d c,
                                    int r, int g, int bl, int alpha) {
        quad(vc, mat, (float) a.x, (float) a.y, (float) a.z, (float) b.x, (float) b.y, (float) b.z,
                (float) c.x, (float) c.y, (float) c.z, (float) c.x, (float) c.y, (float) c.z, r, g, bl, alpha);
        quad(vc, mat, (float) a.x, (float) a.y, (float) a.z, (float) c.x, (float) c.y, (float) c.z,
                (float) b.x, (float) b.y, (float) b.z, (float) b.x, (float) b.y, (float) b.z, r, g, bl, alpha);
    }

    private static void drawBone(VertexConsumer vc, Matrix4f mat, Vec3d a, Vec3d b, float r1, float r2,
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