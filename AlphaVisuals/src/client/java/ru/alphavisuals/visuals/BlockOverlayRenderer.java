package ru.alphavisuals.visuals;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import org.joml.Matrix4f;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;

public class BlockOverlayRenderer {
    public static void init() {
        WorldRenderEvents.AFTER_ENTITIES.register(BlockOverlayRenderer::onRenderWorld);
    }

    private static void onRenderWorld(WorldRenderContext context) {
        VisualModule mod = ModuleManager.get("BlockOverlay");
        if (mod == null || !mod.isEnabled()) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null) return;
        if (!(mc.crosshairTarget instanceof BlockHitResult bhr) || bhr.getType() != HitResult.Type.BLOCK) return;

        BlockPos pos = bhr.getBlockPos();
        VoxelShape shape = mc.world.getBlockState(pos).getOutlineShape(mc.world, pos);
        if (shape.isEmpty()) return;

        String mode = "Заливка + Контур";
        float alphaPct = 0.35f;
        Setting.ColorSetting colorSetting = null;

        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.ModeSetting m && s.getName().equals("Режим")) mode = m.get();
            else if (s instanceof Setting.SliderSetting sl && s.getName().equals("Прозрачность")) alphaPct = sl.getFloat();
            else if (s instanceof Setting.ColorSetting c) colorSetting = c;
        }

        MatrixStack matrices = context.matrices();
        VertexConsumerProvider consumers = context.consumers();
        if (matrices == null || consumers == null) return;

        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();
        int[] rgb = colorSetting != null ? colorSetting.getRgb(System.currentTimeMillis(), 0f) : new int[]{244, 114, 182};

        boolean drawFill = !mode.equals("Только контур");
        boolean drawOutline = !mode.equals("Только заливка");

        matrices.push();
        matrices.translate(pos.getX() - cam.x, pos.getY() - cam.y, pos.getZ() - cam.z);
        Matrix4f mat = matrices.peek().getPositionMatrix();
        VertexConsumer vc = consumers.getBuffer(RenderLayers.lightning());

        int fillA = Math.round(255 * alphaPct);
        int lineA = 230;

        for (Box box : shape.getBoundingBoxes()) {
            float x1 = (float) box.minX - 0.003f, y1 = (float) box.minY - 0.003f, z1 = (float) box.minZ - 0.003f;
            float x2 = (float) box.maxX + 0.003f, y2 = (float) box.maxY + 0.003f, z2 = (float) box.maxZ + 0.003f;

            if (drawFill) {
                drawBoxFaces(vc, mat, x1, y1, z1, x2, y2, z2, rgb[0], rgb[1], rgb[2], fillA);
            }
            if (drawOutline) {
                drawBoxEdges(vc, mat, x1, y1, z1, x2, y2, z2, 0.012f, rgb[0], rgb[1], rgb[2], lineA);
            }
        }

        matrices.pop();
    }

    private static void drawBoxFaces(VertexConsumer vc, Matrix4f mat,
                                     float x1, float y1, float z1, float x2, float y2, float z2,
                                     int r, int g, int b, int a) {
        doubleQuad(vc, mat, x1, y1, z1, x2, y1, z1, x2, y2, z1, x1, y2, z1, r, g, b, a);
        doubleQuad(vc, mat, x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2, r, g, b, a);
        doubleQuad(vc, mat, x1, y1, z1, x1, y1, z2, x1, y2, z2, x1, y2, z1, r, g, b, a);
        doubleQuad(vc, mat, x2, y1, z1, x2, y1, z2, x2, y2, z2, x2, y2, z1, r, g, b, a);
        doubleQuad(vc, mat, x1, y2, z1, x2, y2, z1, x2, y2, z2, x1, y2, z2, r, g, b, a);
        doubleQuad(vc, mat, x1, y1, z1, x2, y1, z1, x2, y1, z2, x1, y1, z2, r, g, b, a);
    }

    private static void drawBoxEdges(VertexConsumer vc, Matrix4f mat,
                                     float x1, float y1, float z1, float x2, float y2, float z2,
                                     float t, int r, int g, int b, int a) {
        // 4 нижних ребра
        drawBoxFaces(vc, mat, x1, y1, z1, x2, y1 + t, z1 + t, r, g, b, a);
        drawBoxFaces(vc, mat, x1, y1, z2 - t, x2, y1 + t, z2, r, g, b, a);
        drawBoxFaces(vc, mat, x1, y1, z1, x1 + t, y1 + t, z2, r, g, b, a);
        drawBoxFaces(vc, mat, x2 - t, y1, z1, x2, y1 + t, z2, r, g, b, a);
        // 4 верхних ребра
        drawBoxFaces(vc, mat, x1, y2 - t, z1, x2, y2, z1 + t, r, g, b, a);
        drawBoxFaces(vc, mat, x1, y2 - t, z2 - t, x2, y2, z2, r, g, b, a);
        drawBoxFaces(vc, mat, x1, y2 - t, z1, x1 + t, y2, z2, r, g, b, a);
        drawBoxFaces(vc, mat, x2 - t, y2 - t, z1, x2, y2, z2, r, g, b, a);
        // 4 вертикальных ребра
        drawBoxFaces(vc, mat, x1, y1, z1, x1 + t, y2, z1 + t, r, g, b, a);
        drawBoxFaces(vc, mat, x2 - t, y1, z1, x2, y2, z1 + t, r, g, b, a);
        drawBoxFaces(vc, mat, x1, y1, z2 - t, x1 + t, y2, z2, r, g, b, a);
        drawBoxFaces(vc, mat, x2 - t, y1, z2 - t, x2, y2, z2, r, g, b, a);
    }

    private static void doubleQuad(VertexConsumer vc, Matrix4f mat,
                                   float x1, float y1, float z1, float x2, float y2, float z2,
                                   float x3, float y3, float z3, float x4, float y4, float z4,
                                   int r, int g, int b, int a) {
        vc.vertex(mat, x1, y1, z1).color(r, g, b, a);
        vc.vertex(mat, x2, y2, z2).color(r, g, b, a);
        vc.vertex(mat, x3, y3, z3).color(r, g, b, a);
        vc.vertex(mat, x4, y4, z4).color(r, g, b, a);

        vc.vertex(mat, x1, y1, z1).color(r, g, b, a);
        vc.vertex(mat, x4, y4, z4).color(r, g, b, a);
        vc.vertex(mat, x3, y3, z3).color(r, g, b, a);
        vc.vertex(mat, x2, y2, z2).color(r, g, b, a);
    }
}