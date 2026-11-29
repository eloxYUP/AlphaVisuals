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

public class AngelHaloRenderer {
    public static void init() {
        WorldRenderEvents.AFTER_ENTITIES.register(AngelHaloRenderer::onRenderWorld);
    }

    private static void onRenderWorld(WorldRenderContext context) {
        if (!ModuleManager.isEnabled("Angel Halo")) return;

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

        long now = System.currentTimeMillis();
        float bob = (float) Math.sin(now * 0.0035) * 0.025f;

        matrices.push();
        matrices.translate(playerPos.x - cam.x, neckY - cam.y, playerPos.z - cam.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-headYaw));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(pitch * 0.35f));

        Matrix4f mat = matrices.peek().getPositionMatrix();
        VertexConsumer vc = consumers.getBuffer(RenderLayers.lightning());

        float y = 0.54f + bob;
        int steps = 40;

        // 1. Внешнее мягкое золотистое свечение
        drawHaloRing(vc, mat, y, 0.25f, 0.34f, steps, 255, 224, 130, 110);
        // 2. Яркий бело-золотой ободок ангела
        drawHaloRing(vc, mat, y, 0.275f, 0.315f, steps, 255, 252, 230, 235);
        // 3. Ослепительное белое ядро
        drawHaloRing(vc, mat, y + 0.004f, 0.287f, 0.303f, steps, 255, 255, 255, 245);

        // 4. Четыре летающие золотые звёздочки-искры по орбите ободка
        for (int i = 0; i < 4; i++) {
            double ang = (now * 0.0022) + (Math.PI * 2.0 * i) / 4.0;
            float sx = (float) Math.cos(ang) * 0.36f;
            float sz = (float) Math.sin(ang) * 0.36f;
            float sy = y + (float) Math.sin(now * 0.005 + i * 1.5) * 0.025f;
            drawSparkle(vc, mat, sx, sy, sz, 0.032f, 255, 245, 195, 235);
        }

        matrices.pop();
    }

    private static void drawHaloRing(VertexConsumer vc, Matrix4f mat, float y, float rIn, float rOut, int steps,
                                     int r, int g, int b, int a) {
        for (int i = 0; i < steps; i++) {
            double a0 = (Math.PI * 2.0 * i) / steps;
            double a1 = (Math.PI * 2.0 * (i + 1)) / steps;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);

            quad(vc, mat, c0 * rIn, y, s0 * rIn, c1 * rIn, y, s1 * rIn, c1 * rOut, y, s1 * rOut, c0 * rOut, y, s0 * rOut, r, g, b, a);
            quad(vc, mat, c0 * rIn, y, s0 * rIn, c0 * rOut, y, s0 * rOut, c1 * rOut, y, s1 * rOut, c1 * rIn, y, s1 * rIn, r, g, b, a);
        }
    }

    private static void drawSparkle(VertexConsumer vc, Matrix4f mat, float x, float y, float z, float s,
                                    int r, int g, int b, int a) {
        quad(vc, mat, x, y + s, z, x, y + s, z, x + s, y, z, x, y, z + s, r, g, b, a);
        quad(vc, mat, x, y + s, z, x, y + s, z, x, y, z - s, x + s, y, z, r, g, b, a);
        quad(vc, mat, x, y + s, z, x, y + s, z, x - s, y, z, x, y, z - s, r, g, b, a);
        quad(vc, mat, x, y + s, z, x, y + s, z, x, y, z + s, x - s, y, z, r, g, b, a);

        quad(vc, mat, x, y - s, z, x, y - s, z, x, y, z + s, x + s, y, z, r, g, b, a);
        quad(vc, mat, x, y - s, z, x, y - s, z, x + s, y, z, x, y, z - s, r, g, b, a);
        quad(vc, mat, x, y - s, z, x, y - s, z, x - s, y, z, x, y, z - s, r, g, b, a);
        quad(vc, mat, x, y - s, z, x, y - s, z, x - s, y, z, x, y, z + s, r, g, b, a);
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