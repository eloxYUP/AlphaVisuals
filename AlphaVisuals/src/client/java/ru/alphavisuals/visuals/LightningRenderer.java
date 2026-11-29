package ru.alphavisuals.visuals;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import org.joml.Matrix4f;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.Set;

public class LightningRenderer {
    private static final List<LightningBolt> BOLTS = new ArrayList<>();
    private static final Set<Integer> KILLED_IDS = new HashSet<>();
    private static final Random RNG = new Random();

    private static long lastRandomStrikeMs = 0L;

    private record Segment(Vec3d start, Vec3d end, float radius) {}

    private static class LightningBolt {
        final Vec3d impactPos;
        final List<Segment> segments;
        final long createdAtMs;
        final long durationMs;
        final int r, g, b;

        LightningBolt(Vec3d impactPos, List<Segment> segments, int r, int g, int b) {
            this.impactPos = impactPos;
            this.segments = segments;
            this.createdAtMs = System.currentTimeMillis();
            this.durationMs = 520L;
            this.r = r;
            this.g = g;
            this.b = b;
        }
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(LightningRenderer::onTick);
        WorldRenderEvents.AFTER_ENTITIES.register(LightningRenderer::onRenderWorld);
    }

    private static void onTick(MinecraftClient mc) {
        if (mc.world == null || mc.player == null) {
            BOLTS.clear();
            KILLED_IDS.clear();
            return;
        }
        if (!ModuleManager.isEnabled("Lightning")) {
            BOLTS.clear();
            return;
        }

        boolean onKill = getBool("Молния при убийстве", true);
        boolean randomStrikes = getBool("Случайные в мире", true);
        double intervalSec = getSlider("Частота (сек)", 3.0);

        // 1. Удар при смерти сущности поблизости
        if (onKill) {
            for (Entity e : mc.world.getEntities()) {
                if (e instanceof LivingEntity living && e != mc.player) {
                    if (living.isDead() || living.getHealth() <= 0.0f) {
                        if (KILLED_IDS.add(living.getId())) {
                            int topY = mc.world.getTopY(Heightmap.Type.MOTION_BLOCKING,
                                    (int) Math.floor(living.getX()), (int) Math.floor(living.getZ()));
                            double hitY = Math.min(living.getY(), topY);
                            spawnBolt(mc, living.getX(), hitY, living.getZ());
                        }
                    }
                }
            }
            if (KILLED_IDS.size() > 256) {
                KILLED_IDS.clear();
            }
        }

        // 2. Случайные удары молнии по земле вокруг игрока (чаще впереди по взгляду)
        if (randomStrikes) {
            long now = System.currentTimeMillis();
            if (now - lastRandomStrikeMs >= (long) (intervalSec * 1000.0)) {
                lastRandomStrikeMs = now;

                double yawRad = Math.toRadians(mc.player.getYaw());
                double baseAngle = Math.atan2(Math.cos(yawRad), -Math.sin(yawRad));
                double angle = baseAngle + (RNG.nextDouble() - 0.5) * 1.9;
                double dist = 10.0 + RNG.nextDouble() * 28.0;

                double x = mc.player.getX() + Math.cos(angle) * dist;
                double z = mc.player.getZ() + Math.sin(angle) * dist;
                int groundY = mc.world.getTopY(Heightmap.Type.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));

                spawnBolt(mc, x, groundY, z);
            }
        }
    }

    public static void spawnBolt(MinecraftClient mc, double hitX, double hitY, double hitZ) {
        if (mc.world == null) return;

        int branches = (int) Math.round(getSlider("Разветвления", 4.0));
        boolean playSound = getBool("Звук грома", true);

        int[] rgb = new int[]{244, 114, 182};
        VisualModule lm = ModuleManager.get("Lightning");
        if (lm != null) {
            for (Setting s : lm.getSettings()) {
                if (s instanceof Setting.ColorSetting c) {
                    rgb = c.getRgb(System.currentTimeMillis(), 0f);
                    break;
                }
            }
        }

        List<Segment> segments = generateBoltGeometry(new Vec3d(hitX, hitY, hitZ), branches);
        BOLTS.add(new LightningBolt(new Vec3d(hitX, hitY, hitZ), segments, rgb[0], rgb[1], rgb[2]));

        if (playSound) {
            mc.world.playSoundClient(hitX, hitY, hitZ, SoundEvents.ENTITY_LIGHTNING_BOLT_IMPACT,
                    SoundCategory.WEATHER, 0.55f, 0.9f + RNG.nextFloat() * 0.25f, false);
            mc.world.playSoundClient(hitX, hitY, hitZ, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER,
                    SoundCategory.WEATHER, 0.45f, 0.85f + RNG.nextFloat() * 0.25f, false);
        }
    }

    private static List<Segment> generateBoltGeometry(Vec3d ground, int maxBranches) {
        List<Segment> all = new ArrayList<>();

        double height = 34.0 + RNG.nextDouble() * 14.0;
        Vec3d top = new Vec3d(
                ground.x + (RNG.nextDouble() - 0.5) * 9.0,
                ground.y + height,
                ground.z + (RNG.nextDouble() - 0.5) * 9.0
        );

        // Главный ствол (Midpoint Displacement)
        List<Vec3d> mainPoints = new ArrayList<>();
        mainPoints.add(top);
        mainPoints.add(ground);

        double displace = 4.6;
        for (int iter = 0; iter < 4; iter++) {
            List<Vec3d> next = new ArrayList<>(mainPoints.size() * 2);
            for (int i = 0; i < mainPoints.size() - 1; i++) {
                Vec3d a = mainPoints.get(i);
                Vec3d b = mainPoints.get(i + 1);
                Vec3d mid = a.add(b).multiply(0.5);
                mid = mid.add(
                        (RNG.nextDouble() - 0.5) * displace,
                        (RNG.nextDouble() - 0.5) * (displace * 0.25),
                        (RNG.nextDouble() - 0.5) * displace
                );
                next.add(a);
                next.add(mid);
            }
            next.add(mainPoints.get(mainPoints.size() - 1));
            mainPoints = next;
            displace *= 0.52;
        }

        for (int i = 0; i < mainPoints.size() - 1; i++) {
            float t = i / (float) (mainPoints.size() - 1);
            float radius = 0.16f - t * 0.05f;
            all.add(new Segment(mainPoints.get(i), mainPoints.get(i + 1), radius));
        }

        // Боковые ветвления
        int createdBranches = 0;
        for (int i = 2; i < mainPoints.size() - 3 && createdBranches < maxBranches; i++) {
            if (RNG.nextDouble() > 0.42) continue;
            createdBranches++;

            Vec3d origin = mainPoints.get(i);
            Vec3d dir = new Vec3d(
                    (RNG.nextDouble() - 0.5) * 1.4,
                    -(0.75 + RNG.nextDouble() * 0.6),
                    (RNG.nextDouble() - 0.5) * 1.4
            ).normalize();

            int subSteps = 4 + RNG.nextInt(4);
            Vec3d cur = origin;
            float r = 0.085f;
            for (int s = 0; s < subSteps; s++) {
                double stepLen = 1.6 + RNG.nextDouble() * 1.7;
                Vec3d nxt = cur.add(
                        dir.x * stepLen + (RNG.nextDouble() - 0.5) * 1.1,
                        dir.y * stepLen,
                        dir.z * stepLen + (RNG.nextDouble() - 0.5) * 1.1
                );
                if (nxt.y < ground.y) nxt = new Vec3d(nxt.x, ground.y, nxt.z);
                all.add(new Segment(cur, nxt, r));
                cur = nxt;
                r *= 0.78f;
            }
        }

        return all;
    }

    private static void onRenderWorld(WorldRenderContext context) {
        if (BOLTS.isEmpty()) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        MatrixStack matrices = context.matrices();
        VertexConsumerProvider consumers = context.consumers();
        if (matrices == null || consumers == null) return;

        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();
        long now = System.currentTimeMillis();

        matrices.push();
        matrices.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f mat = matrices.peek().getPositionMatrix();
        VertexConsumer buffer = consumers.getBuffer(RenderLayers.lightning());

        Iterator<LightningBolt> it = BOLTS.iterator();
        while (it.hasNext()) {
            LightningBolt bolt = it.next();
            float age = (now - bolt.createdAtMs) / (float) bolt.durationMs;
            if (age >= 1.0f) {
                it.remove();
                continue;
            }

            // Двойное мерцание (основной удар + ре-страйк)
            float flicker;
            if (age < 0.14f) {
                flicker = 1.0f;
            } else if (age < 0.24f) {
                flicker = 0.32f;
            } else if (age < 0.38f) {
                flicker = 0.92f;
            } else {
                float fade = 1.0f - (age - 0.38f) / 0.62f;
                flicker = Math.max(0.0f, fade * fade);
            }

            // 1. Внешнее цветное свечение (аура)
            int glowAlpha = Math.round(95 * flicker);
            for (Segment seg : bolt.segments) {
                drawPrism(buffer, mat, seg.start, seg.end, seg.radius * 2.2f, bolt.r, bolt.g, bolt.b, glowAlpha);
            }

            // 2. Ослепительно-белое ядро внутри
            int coreAlpha = Math.round(240 * flicker);
            for (Segment seg : bolt.segments) {
                drawPrism(buffer, mat, seg.start, seg.end, seg.radius * 0.65f, 255, 255, 255, coreAlpha);
            }

            // 3. Ударная волна и вспышка на земле
            drawGroundImpact(buffer, mat, bolt.impactPos, age, flicker, bolt.r, bolt.g, bolt.b);
        }

        matrices.pop();
    }

    private static void drawPrism(VertexConsumer vc, Matrix4f mat, Vec3d a, Vec3d b, float r,
                                  int red, int green, int blue, int alpha) {
        if (alpha <= 2) return;
        float x1 = (float) a.x, y1 = (float) a.y, z1 = (float) a.z;
        float x2 = (float) b.x, y2 = (float) b.y, z2 = (float) b.z;
        float r2 = r * 0.85f;

        quad(vc, mat, x1 - r, y1, z1 - r, x1 + r, y1, z1 - r, x2 + r2, y2, z2 - r2, x2 - r2, y2, z2 - r2, red, green, blue, alpha);
        quad(vc, mat, x1 + r, y1, z1 - r, x1 + r, y1, z1 + r, x2 + r2, y2, z2 + r2, x2 + r2, y2, z2 - r2, red, green, blue, alpha);
        quad(vc, mat, x1 + r, y1, z1 + r, x1 - r, y1, z1 + r, x2 - r2, y2, z2 + r2, x2 + r2, y2, z2 + r2, red, green, blue, alpha);
        quad(vc, mat, x1 - r, y1, z1 + r, x1 - r, y1, z1 - r, x2 - r2, y2, z2 - r2, x2 - r2, y2, z2 + r2, red, green, blue, alpha);
    }

    private static void drawGroundImpact(VertexConsumer vc, Matrix4f mat, Vec3d ground, float age, float flicker,
                                         int r, int g, int b) {
        float y = (float) ground.y + 0.05f;
        float cx = (float) ground.x;
        float cz = (float) ground.z;

        float flashR = 0.7f * (1.0f - age * 0.5f);
        int flashA = Math.round(180 * flicker);
        if (flashA > 2) {
            quad(vc, mat, cx - flashR, y, cz - flashR, cx - flashR, y, cz + flashR,
                    cx + flashR, y, cz + flashR, cx + flashR, y, cz - flashR, 255, 255, 255, flashA);
            quad(vc, mat, cx - flashR, y, cz - flashR, cx + flashR, y, cz - flashR,
                    cx + flashR, y, cz + flashR, cx - flashR, y, cz + flashR, 255, 255, 255, flashA);
        }

        float outerR = 0.4f + age * 3.2f;
        float innerR = Math.max(0.05f, outerR - 0.35f);
        int ringA = Math.round(170 * (1.0f - age));
        if (ringA <= 2) return;

        int steps = 28;
        for (int i = 0; i < steps; i++) {
            double a0 = (Math.PI * 2.0 * i) / steps;
            double a1 = (Math.PI * 2.0 * (i + 1)) / steps;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);

            // Лицевая сторона (видно сверху)
            quad(vc, mat,
                    cx + c0 * innerR, y, cz + s0 * innerR,
                    cx + c1 * innerR, y, cz + s1 * innerR,
                    cx + c1 * outerR, y, cz + s1 * outerR,
                    cx + c0 * outerR, y, cz + s0 * outerR,
                    r, g, b, ringA);

            // Обратная сторона
            quad(vc, mat,
                    cx + c0 * innerR, y, cz + s0 * innerR,
                    cx + c0 * outerR, y, cz + s0 * outerR,
                    cx + c1 * outerR, y, cz + s1 * outerR,
                    cx + c1 * innerR, y, cz + s1 * innerR,
                    r, g, b, ringA);
        }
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

    private static boolean getBool(String name, boolean def) {
        VisualModule m = ModuleManager.get("Lightning");
        if (m == null) return def;
        for (Setting s : m.getSettings()) {
            if (s instanceof Setting.BoolSetting b && s.getName().equals(name)) return b.get();
        }
        return def;
    }

    private static double getSlider(String name, double def) {
        VisualModule m = ModuleManager.get("Lightning");
        if (m == null) return def;
        for (Setting s : m.getSettings()) {
            if (s instanceof Setting.SliderSetting sl && s.getName().equals(name)) return sl.get();
        }
        return def;
    }
}