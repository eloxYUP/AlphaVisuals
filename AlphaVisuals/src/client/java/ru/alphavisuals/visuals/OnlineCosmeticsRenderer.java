package ru.alphavisuals.visuals;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.network.CosmeticsSync;

import java.awt.Color;

public class OnlineCosmeticsRenderer {
    public static void init() {
        WorldRenderEvents.AFTER_ENTITIES.register(OnlineCosmeticsRenderer::onRenderWorld);
    }

    private static void onRenderWorld(WorldRenderContext context) {
        if (!ModuleManager.isEnabled("OnlineSync")) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null) return;

        MatrixStack matrices = context.matrices();
        VertexConsumerProvider consumers = context.consumers();
        if (matrices == null || consumers == null) return;

        float tickProgress = mc.getRenderTickCounter().getTickProgress(false);
        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();
        VertexConsumer vc = consumers.getBuffer(RenderLayers.lightning());
        long now = System.currentTimeMillis();

        for (AbstractClientPlayerEntity player : mc.world.getPlayers()) {
            if (player == mc.player || player.isInvisible()) continue;
            if (player.squaredDistanceTo(mc.player) > 64.0 * 64.0) continue;

            CosmeticsSync.PlayerCosmetics cos = CosmeticsSync.getFor(player);
            if (cos == null) continue;

            Vec3d pos = player.getLerpedPos(tickProgress);
            float headYaw = MathHelper.lerpAngleDegrees(tickProgress, player.lastHeadYaw, player.headYaw);
            float bodyYaw = MathHelper.lerpAngleDegrees(tickProgress, player.lastBodyYaw, player.bodyYaw);
            float pitch = player.getPitch(tickProgress);
            boolean sneaking = player.isInSneakingPose();
            double neckY = pos.y + player.getStandingEyeHeight() - 0.12;
            double backY = pos.y + (sneaking ? 0.96 : 1.18);

            // 1. Голова (Demon Head / Angel Halo / Dragon Head)
            if (!cos.head().isEmpty()) {
                matrices.push();
                matrices.translate(pos.x - cam.x, neckY - cam.y, pos.z - cam.z);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-headYaw));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(
                        cos.head().equals("Angel Halo") ? pitch * 0.35f : pitch));
                Matrix4f mat = matrices.peek().getPositionMatrix();

                switch (cos.head()) {
                    case "Demon Head" -> drawDemonHead(vc, mat);
                    case "Angel Halo" -> drawAngelHalo(vc, mat, now);
                    case "Dragon Head" -> drawDragonHead(vc, mat);
                }
                matrices.pop();
            }

            // 2. China Hat
            if (cos.chinaHat()) {
                drawChinaHat(vc, matrices, pos, cam, player.getStandingEyeHeight(), cos, now);
            }

            // 3. Крылья (Demon Wings / Angel Wings / Dragon Wings)
            if (!cos.wings().isEmpty()) {
                boolean inAir = !player.isOnGround();
                double speed = inAir ? 4.8 : 2.1;
                float flapAngle = (float) Math.sin((now / 1000.0) * speed) * (inAir ? 24.0f : 10.0f);

                matrices.push();
                matrices.translate(pos.x - cam.x, backY - cam.y, pos.z - cam.z);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-bodyYaw));
                if (sneaking) matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(25f));

                switch (cos.wings()) {
                    case "Demon Wings" -> {
                        drawDemonWing(matrices, vc, 1.0f, flapAngle);
                        drawDemonWing(matrices, vc, -1.0f, flapAngle);
                    }
                    case "Angel Wings" -> {
                        drawAngelWing(matrices, vc, 1.0f, flapAngle, now);
                        drawAngelWing(matrices, vc, -1.0f, flapAngle, now);
                    }
                    case "Dragon Wings" -> {
                        drawDragonWing(matrices, vc, 1.0f, flapAngle);
                        drawDragonWing(matrices, vc, -1.0f, flapAngle);
                    }
                }
                matrices.pop();
            }
        }
    }

    private static void drawChinaHat(VertexConsumer vc, MatrixStack matrices, Vec3d pos, Vec3d cam,
                                     float eyeH, CosmeticsSync.PlayerCosmetics cos, long now) {
        matrices.push();
        matrices.translate(pos.x - cam.x, pos.y + eyeH + 0.24 - cam.y, pos.z - cam.z);
        Matrix4f mat = matrices.peek().getPositionMatrix();

        float hatHeight = 0.32f, radius = 0.65f;
        int steps = 36;
        for (int i = 0; i < steps; i++) {
            double a0 = (Math.PI * 2.0 * i) / steps;
            double a1 = (Math.PI * 2.0 * (i + 1)) / steps;
            float x0 = (float) Math.cos(a0) * radius, z0 = (float) Math.sin(a0) * radius;
            float x1 = (float) Math.cos(a1) * radius, z1 = (float) Math.sin(a1) * radius;

            int c = cos.hatRainbow()
                    ? Color.HSBtoRGB(((now % 3000L) / 3000.0f + i / (float) steps) % 1.0f, 0.78f, 1.0f)
                    : cos.hatColor();
            int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;

            quad(vc, mat, 0f, hatHeight, 0f, 0f, hatHeight, 0f, x1, 0f, z1, x0, 0f, z0, r, g, b, 145);
            float ir = radius * 0.94f;
            quad(vc, mat, (float) Math.cos(a0) * ir, 0.005f, (float) Math.sin(a0) * ir, x0, 0.005f, z0,
                    x1, 0.005f, z1, (float) Math.cos(a1) * ir, 0.005f, (float) Math.sin(a1) * ir, r, g, b, 235);
        }
        matrices.pop();
    }

    private static void drawDemonHead(VertexConsumer vc, Matrix4f mat) {
        int[] rgb = {244, 63, 94};
        for (float side : new float[]{1.0f, -1.0f}) {
            Vec3d[] pts = {
                    new Vec3d(side * 0.15f, 0.34f, 0.11f),
                    new Vec3d(side * 0.27f, 0.46f, 0.06f),
                    new Vec3d(side * 0.36f, 0.59f, -0.01f),
                    new Vec3d(side * 0.39f, 0.74f, -0.02f),
                    new Vec3d(side * 0.33f, 0.88f, 0.05f),
                    new Vec3d(side * 0.24f, 1.00f, 0.13f)
            };
            float[] rad = {0.062f, 0.050f, 0.039f, 0.028f, 0.017f, 0.004f};
            for (int i = 0; i < pts.length - 1; i++) {
                drawPrism(vc, mat, pts[i], pts[i + 1], rad[i], rad[i + 1], rgb[0], rgb[1], rgb[2], 235);
            }
            float cx = side * 0.095f, cy = 0.135f, z = 0.256f;
            quad(vc, mat, cx - 0.045f, cy - 0.02f, z, cx + 0.045f, cy - 0.02f, z,
                    cx + 0.045f, cy + 0.02f, z, cx - 0.045f, cy + 0.02f, z, 255, 110, 165, 220);
        }
    }

    private static void drawAngelHalo(VertexConsumer vc, Matrix4f mat, long now) {
        float y = 0.54f + (float) Math.sin(now * 0.0035) * 0.025f;
        int steps = 32;
        for (int i = 0; i < steps; i++) {
            double a0 = (Math.PI * 2.0 * i) / steps;
            double a1 = (Math.PI * 2.0 * (i + 1)) / steps;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            doubleQuad(vc, mat, c0 * 0.27f, y, s0 * 0.27f, c1 * 0.27f, y, s1 * 0.27f,
                    c1 * 0.32f, y, s1 * 0.32f, c0 * 0.32f, y, s0 * 0.32f, 255, 245, 200, 235);
        }
    }

    private static void drawDragonHead(VertexConsumer vc, Matrix4f mat) {
        drawBox(vc, mat, -0.26f, 0.25f, -0.26f, 0.26f, 0.38f, 0.28f, 34, 24, 44, 225);
        drawBox(vc, mat, -0.17f, 0.04f, 0.24f, 0.17f, 0.21f, 0.48f, 40, 28, 52, 235);
        for (float side : new float[]{1.0f, -1.0f}) {
            drawPrism(vc, mat, new Vec3d(side * 0.15f, 0.35f, 0.06f), new Vec3d(side * 0.29f, 0.62f, -0.42f),
                    0.056f, 0.006f, 190, 90, 255, 235);
            float cx = side * 0.12f, cy = 0.16f, z = 0.265f;
            quad(vc, mat, cx - 0.05f, cy - 0.02f, z, cx + 0.05f, cy - 0.02f, z,
                    cx + 0.05f, cy + 0.02f, z, cx - 0.05f, cy + 0.02f, z, 210, 90, 255, 225);
        }
    }

    private static void drawDemonWing(MatrixStack matrices, VertexConsumer vc, float side, float flapAngle) {
        matrices.push();
        matrices.translate(side * 0.14f, 0.08f, -0.14f);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(side * (-26.0f + flapAngle)));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * (flapAngle * 0.35f)));
        Matrix4f mat = matrices.peek().getPositionMatrix();

        Vec3d root = new Vec3d(0, 0, 0), elbow = new Vec3d(side * 0.36f, 0.24f, -0.10f),
                peak = new Vec3d(side * 0.72f, 0.56f, -0.22f),
                f1 = new Vec3d(side * 1.18f, 0.22f, -0.34f), f2 = new Vec3d(side * 0.88f, -0.18f, -0.28f),
                f3 = new Vec3d(side * 0.50f, -0.34f, -0.18f), bodyLow = new Vec3d(side * 0.05f, -0.28f, -0.02f);

        memTri(vc, mat, root, elbow, bodyLow, 244, 63, 94, 140);
        memTri(vc, mat, elbow, f3, bodyLow, 244, 63, 94, 140);
        memTri(vc, mat, elbow, peak, f3, 244, 63, 94, 140);
        memTri(vc, mat, peak, f2, f3, 244, 63, 94, 125);
        memTri(vc, mat, peak, f1, f2, 244, 63, 94, 115);

        drawPrism(vc, mat, root, elbow, 0.032f, 0.025f, 80, 20, 35, 235);
        drawPrism(vc, mat, elbow, peak, 0.025f, 0.020f, 80, 20, 35, 235);
        matrices.pop();
    }

    private static void drawAngelWing(MatrixStack matrices, VertexConsumer vc, float side, float flapAngle, long now) {
        matrices.push();
        matrices.translate(side * 0.13f, 0.10f, -0.14f);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(side * (-24.0f + flapAngle)));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * (flapAngle * 0.30f)));
        Matrix4f mat = matrices.peek().getPositionMatrix();

        Vec3d root = new Vec3d(0, 0, 0), tip = new Vec3d(side * 0.78f, 0.44f, -0.16f);
        drawPrism(vc, mat, root, tip, 0.030f, 0.015f, 255, 248, 220, 235);
        for (int i = 0; i < 7; i++) {
            float t = i / 6.0f;
            Vec3d b = new Vec3d(tip.x * (0.2 + t * 0.8), tip.y * (0.2 + t * 0.8), tip.z * (0.2 + t * 0.8));
            Vec3d e = b.add(side * (0.14f + t * 0.42f), -(0.34f + (1f - t) * 0.22f), -0.12f);
            Vec3d off = new Vec3d(side * 0.045f, 0.02f, 0);
            doubleQuad(vc, mat, (float)(b.x - off.x), (float)(b.y - off.y), (float)b.z,
                    (float)(b.x + off.x), (float)(b.y + off.y), (float)b.z,
                    (float)e.x, (float)e.y, (float)e.z, (float)e.x, (float)e.y, (float)e.z,
                    255, 245, 205, 200);
        }
        matrices.pop();
    }

    private static void drawDragonWing(MatrixStack matrices, VertexConsumer vc, float side, float flapAngle) {
        matrices.push();
        matrices.translate(side * 0.14f, 0.12f, -0.15f);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(side * (-24.0f + flapAngle)));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * (flapAngle * 0.35f)));
        Matrix4f mat = matrices.peek().getPositionMatrix();

        Vec3d sh = new Vec3d(0, 0, 0), el = new Vec3d(side * 0.42f, 0.28f, -0.10f),
                wr = new Vec3d(side * 0.88f, 0.62f, -0.22f),
                f1 = new Vec3d(side * 1.56f, 0.38f, -0.38f), f2 = new Vec3d(side * 1.32f, -0.06f, -0.36f),
                f3 = new Vec3d(side * 0.94f, -0.34f, -0.28f), f4 = new Vec3d(side * 0.52f, -0.44f, -0.18f),
                hip = new Vec3d(side * 0.04f, -0.36f, -0.02f);

        memTri(vc, mat, sh, el, hip, 145, 45, 225, 140);
        memTri(vc, mat, el, f4, hip, 145, 45, 225, 140);
        memTri(vc, mat, el, wr, f4, 145, 45, 225, 135);
        memTri(vc, mat, wr, f3, f4, 145, 45, 225, 130);
        memTri(vc, mat, wr, f2, f3, 145, 45, 225, 125);
        memTri(vc, mat, wr, f1, f2, 170, 60, 245, 120);

        drawPrism(vc, mat, sh, el, 0.036f, 0.028f, 36, 24, 48, 240);
        drawPrism(vc, mat, el, wr, 0.028f, 0.022f, 36, 24, 48, 240);
        matrices.pop();
    }

    private static void memTri(VertexConsumer vc, Matrix4f mat, Vec3d a, Vec3d b, Vec3d c, int r, int g, int bl, int al) {
        doubleQuad(vc, mat, (float) a.x, (float) a.y, (float) a.z, (float) b.x, (float) b.y, (float) b.z,
                (float) c.x, (float) c.y, (float) c.z, (float) c.x, (float) c.y, (float) c.z, r, g, bl, al);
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

    private static void doubleQuad(VertexConsumer vc, Matrix4f mat,
                                   float x1, float y1, float z1, float x2, float y2, float z2,
                                   float x3, float y3, float z3, float x4, float y4, float z4,
                                   int r, int g, int b, int a) {
        quad(vc, mat, x1, y1, z1, x2, y2, z2, x3, y3, z3, x4, y4, z4, r, g, b, a);
        quad(vc, mat, x1, y1, z1, x4, y4, z4, x3, y3, z3, x2, y2, z2, r, g, b, a);
    }

    private static void quad(VertexConsumer vc, Matrix4f mat,
                             float x1, float y1, float z1, float x2, float y2, float z2,
                             float x3, float y3, float z3, float x4, float y4, float z4,
                             int r, int g, int b, int a) {
        vc.vertex(mat, x1, y1, z1).color(r, g, b, a);
        vc.vertex(mat, x2, y2, z2).color(r, g, b, a);
        vc.vertex(mat, x3, y3, z3).color(r, g, b, a);
        vc.vertex(mat, x4, y4, z4).color(r, g, b, a);
    }
}