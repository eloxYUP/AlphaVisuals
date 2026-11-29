package ru.alphavisuals.visuals;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;

public class ChinaHatRenderer {
    public static void init() {
        WorldRenderEvents.AFTER_ENTITIES.register(ChinaHatRenderer::onRenderWorld);
    }

    private static void onRenderWorld(WorldRenderContext context) {
        VisualModule mod = ModuleManager.get("China Hat");
        if (mod == null || !mod.isEnabled()) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;

        float hatHeight = 0.32f;
        float radius = 0.65f;
        boolean firstPerson = false;
        Setting.ColorSetting colorSetting = null;

        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.SliderSetting sl && s.getName().equals("Высота")) hatHeight = sl.getFloat();
            else if (s instanceof Setting.SliderSetting sl && s.getName().equals("Радиус")) radius = sl.getFloat();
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

        double headTopY = playerPos.y + mc.player.getStandingEyeHeight() + 0.24;

        matrices.push();
        matrices.translate(playerPos.x - cam.x, headTopY - cam.y, playerPos.z - cam.z);

        Matrix4f mat = matrices.peek().getPositionMatrix();
        VertexConsumer vc = consumers.getBuffer(RenderLayers.lightning());

        int steps = 40;
        long timeMs = System.currentTimeMillis();

        for (int i = 0; i < steps; i++) {
            double a0 = (Math.PI * 2.0 * i) / steps;
            double a1 = (Math.PI * 2.0 * (i + 1)) / steps;

            float x0 = (float) (Math.cos(a0) * radius);
            float z0 = (float) (Math.sin(a0) * radius);
            float x1 = (float) (Math.cos(a1) * radius);
            float z1 = (float) (Math.sin(a1) * radius);

            int[] rgb = colorSetting != null
                    ? colorSetting.getRgb(timeMs, i / (float) steps)
                    : new int[]{244, 114, 182};

            vc.vertex(mat, 0f, hatHeight, 0f).color(255, 255, 255, 165);
            vc.vertex(mat, 0f, hatHeight, 0f).color(255, 255, 255, 165);
            vc.vertex(mat, x1, 0f, z1).color(rgb[0], rgb[1], rgb[2], 135);
            vc.vertex(mat, x0, 0f, z0).color(rgb[0], rgb[1], rgb[2], 135);

            float ir = radius * 0.94f;
            float ix0 = (float) (Math.cos(a0) * ir);
            float iz0 = (float) (Math.sin(a0) * ir);
            float ix1 = (float) (Math.cos(a1) * ir);
            float iz1 = (float) (Math.sin(a1) * ir);

            vc.vertex(mat, ix0, 0.005f, iz0).color(rgb[0], rgb[1], rgb[2], 235);
            vc.vertex(mat, x0, 0.005f, z0).color(rgb[0], rgb[1], rgb[2], 235);
            vc.vertex(mat, x1, 0.005f, z1).color(rgb[0], rgb[1], rgb[2], 235);
            vc.vertex(mat, ix1, 0.005f, iz1).color(rgb[0], rgb[1], rgb[2], 235);
        }

        matrices.pop();
    }
}