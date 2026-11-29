package ru.alphavisuals.visuals;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.GpuSampler;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.TargetManager;
import ru.alphavisuals.core.VisualModule;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Random;

public class PetsRenderer {
    private enum PetType {
        DOG("Собака", false),
        CAT("Кот", false),
        DRAGON("Дракон", true),
        ANGEL("Ангел", true),
        DEMON("Демон", true),
        SPIRIT("Дух", true),
        BEAR("Медведь", false);

        final String moduleName;
        final boolean flying;

        PetType(String moduleName, boolean flying) {
            this.moduleName = moduleName;
            this.flying = flying;
        }
    }

    private static class PetState {
        Vec3d pos = null;
        float yaw = 0.0f;
        float attackTimer = 0.0f;
        Vec3d attackPoint = Vec3d.ZERO;
        final List<Vec3d> spiritTrail = new ArrayList<>();
    }

    private static final Map<PetType, PetState> STATES = new LinkedHashMap<>();
    private static long lastFrameMs = System.currentTimeMillis();
    private static float lastSwing = 0.0f;
    private static long lastHitTriggeredMs = 0L;

    private static Identifier petAtlasId = null;
    private static GpuSampler nearestSampler = null;

    // Тайлы 8x8 внутри текстуры 64x64
    private static final int T_SOLID = 0;       // (0,0) чистый белый
    private static final int T_FUR = 1;         // (1,0) текстура шерсти
    private static final int T_SCALES = 2;      // (2,0) текстура чешуи
    private static final int T_COLLAR = 3;      // (3,0) ошейник с бубенчиком
    private static final int T_FEATHER = 4;     // (4,0) текстура перьев
    private static final int T_FACE_DOG = 8;    // (0,1)
    private static final int T_FACE_CAT = 9;    // (1,1)
    private static final int T_FACE_BEAR = 10;  // (2,1)
    private static final int T_FACE_DRAGON = 11;// (3,1)
    private static final int T_FACE_ANGEL = 12; // (4,1)
    private static final int T_FACE_DEMON = 13; // (5,1)
    private static final int T_FACE_SPIRIT = 14;// (6,1)

    public static void init() {
        for (PetType type : PetType.values()) {
            STATES.put(type, new PetState());
        }
        WorldRenderEvents.AFTER_ENTITIES.register(PetsRenderer::onRenderWorld);
    }

    private static Identifier getPetAtlas() {
        if (petAtlasId != null) return petAtlasId;

        int S = 64;
        NativeImage img = new NativeImage(S, S, false);
        Random rng = new Random(42L);

        // Заливка белым
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                img.setColorArgb(x, y, 0xFFFFFFFF);
            }
        }

        // Тайл (1,0): мягкий пиксель-арт шум шерсти
        for (int py = 0; py < 8; py++) {
            for (int px = 0; px < 8; px++) {
                int v = 228 + rng.nextInt(28);
                img.setColorArgb(8 + px, py, (255 << 24) | (v << 16) | (v << 8) | v);
            }
        }

        // Тайл (2,0): чешуя дракона/демона
        for (int py = 0; py < 8; py++) {
            for (int px = 0; px < 8; px++) {
                boolean ridge = ((px + py) % 3 == 0);
                int v = ridge ? 205 : 245;
                img.setColorArgb(16 + px, py, (255 << 24) | (v << 16) | (v << 8) | v);
            }
        }

        // Тайл (3,0): розовый ошейник с золотым бубенчиком
        fillTile(img, 3, 0, 0xFFF472B6);
        px(img, 3, 0, 3, 5, 0xFFFBBF24);
        px(img, 3, 0, 4, 5, 0xFFFBBF24);
        px(img, 3, 0, 3, 6, 0xFFFDE68A);
        px(img, 3, 0, 4, 6, 0xFFF59E0B);

        // Тайл (4,0): перья ангела
        for (int py = 0; py < 8; py++) {
            for (int px = 0; px < 8; px++) {
                int v = (px % 2 == 0) ? 255 : 236;
                img.setColorArgb(32 + px, py, (255 << 24) | (v << 16) | (v << 8) | (v - 4));
            }
        }

        // Тайл (0,1): Лицо Собаки (бежевый фон + глазки с бликом + румянец)
        fillTile(img, 0, 1, 0xFFEED3B8);
        drawCuteEyes(img, 0, 1, 0xFF282028, 0xFFFFFFFF);
        px(img, 0, 1, 1, 5, 0xFFF9A8D4); // румянец
        px(img, 0, 1, 6, 5, 0xFFF9A8D4);

        // Тайл (1,1): Лицо Кота (тёмно-серый мех + изумрудные глазки + розовый нос + усы)
        fillTile(img, 1, 1, 0xFF3E3848);
        drawCuteEyes(img, 1, 1, 0xFF34D399, 0xFFFFFFFF);
        px(img, 1, 1, 3, 5, 0xFFF472B6); // носик
        px(img, 1, 1, 4, 5, 0xFFF472B6);
        px(img, 1, 1, 0, 5, 0xFF8B8498); // усы
        px(img, 1, 1, 7, 5, 0xFF8B8498);

        // Тайл (2,1): Лицо Медведя (бурый мех + глазки + тёмные бровки)
        fillTile(img, 2, 1, 0xFF8C5B3C);
        drawCuteEyes(img, 2, 1, 0xFF1F1614, 0xFFFFFFFF);
        px(img, 2, 1, 1, 2, 0xFF6A422B);
        px(img, 2, 1, 6, 2, 0xFF6A422B);

        // Тайл (3,1): Лицо Дракона (обсидиан + светящиеся фиолетовые глаза)
        fillTile(img, 3, 1, 0xFF261C34);
        drawCuteEyes(img, 3, 1, 0xFFD946EF, 0xFFFCE7F3);
        px(img, 3, 1, 2, 2, 0xFF4C1D95);
        px(img, 3, 1, 5, 2, 0xFF4C1D95);

        // Тайл (4,1): Лицо Ангела (светлая кожа + золотая чёлка + голубые глаза + румянец)
        fillTile(img, 4, 1, 0xFFFFE4CE);
        for (int x = 0; x < 8; x++) {
            px(img, 4, 1, x, 0, 0xFFFDE047);
            px(img, 4, 1, x, 1, 0xFFFACC15);
        }
        px(img, 4, 1, 0, 2, 0xFFFACC15);
        px(img, 4, 1, 7, 2, 0xFFFACC15);
        drawCuteEyes(img, 4, 1, 0xFF38BDF8, 0xFFFFFFFF);
        px(img, 4, 1, 1, 5, 0xFFFDA4AF);
        px(img, 4, 1, 6, 5, 0xFFFDA4AF);

        // Тайл (5,1): Лицо Демона (бордовая кожа + тёмная чёлка + горящие розовые глаза)
        fillTile(img, 5, 1, 0xFF6D1935);
        for (int x = 0; x < 8; x++) {
            px(img, 5, 1, x, 0, 0xFF2B0A16);
            px(img, 5, 1, x, 1, 0xFF3F1020);
        }
        drawCuteEyes(img, 5, 1, 0xFFF43F5E, 0xFFFFE4E6);
        px(img, 5, 1, 3, 6, 0xFFFFCDD2); // ухмылка
        px(img, 5, 1, 4, 6, 0xFFFFCDD2);

        // Тайл (6,1): Лицо Духа (небесно-белое свечение + милые розовые глазки)
        fillTile(img, 6, 1, 0xFFE0F7FF);
        drawCuteEyes(img, 6, 1, 0xFFF472B6, 0xFFFFFFFF);
        px(img, 6, 1, 1, 5, 0xFFBAE6FD);
        px(img, 6, 1, 6, 5, 0xFFBAE6FD);

        if (nearestSampler == null) {
            nearestSampler = RenderSystem.getDevice().createSampler(
                    AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                    FilterMode.NEAREST, FilterMode.NEAREST,
                    1, OptionalDouble.empty()
            );
        }

        petAtlasId = Identifier.of("alphavisuals", "pets_atlas");
        NativeImageBackedTexture tex = new NativeImageBackedTexture(() -> petAtlasId.toString(), img) {
            @Override
            public GpuSampler getSampler() {
                return nearestSampler;
            }
        };
        tex.upload();
        MinecraftClient.getInstance().getTextureManager().registerTexture(petAtlasId, tex);
        return petAtlasId;
    }

    private static void fillTile(NativeImage img, int tx, int ty, int argb) {
        int ox = tx * 8, oy = ty * 8;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                img.setColorArgb(ox + x, oy + y, argb);
            }
        }
    }

    private static void px(NativeImage img, int tx, int ty, int x, int y, int argb) {
        img.setColorArgb(tx * 8 + x, ty * 8 + y, argb);
    }

    private static void drawCuteEyes(NativeImage img, int tx, int ty, int eyeCol, int shineCol) {
        // Левый глаз (2x2)
        px(img, tx, ty, 1, 3, eyeCol);
        px(img, tx, ty, 2, 3, shineCol);
        px(img, tx, ty, 1, 4, eyeCol);
        px(img, tx, ty, 2, 4, eyeCol);
        // Правый глаз (2x2)
        px(img, tx, ty, 5, 3, shineCol);
        px(img, tx, ty, 6, 3, eyeCol);
        px(img, tx, ty, 5, 4, eyeCol);
        px(img, tx, ty, 6, 4, eyeCol);
    }

    private static void onRenderWorld(WorldRenderContext context) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;

        long now = System.currentTimeMillis();
        float dt = Math.min(0.05f, Math.max(0.001f, (now - lastFrameMs) / 1000.0f));
        lastFrameMs = now;

        float tickProgress = mc.getRenderTickCounter().getTickProgress(false);
        Vec3d playerPos = mc.player.getLerpedPos(tickProgress);
        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();

        List<PetType> activePets = new ArrayList<>();
        for (PetType type : PetType.values()) {
            if (ModuleManager.isEnabled(type.moduleName)) {
                activePets.add(type);
            } else {
                PetState st = STATES.get(type);
                st.pos = null;
                st.spiritTrail.clear();
            }
        }
        if (activePets.isEmpty()) {
            lastSwing = mc.player.getHandSwingProgress(tickProgress);
            return;
        }

        float swing = mc.player.getHandSwingProgress(tickProgress);
        boolean swingStarted = (swing > 0.001f && lastSwing <= 0.001f) || (swing > 0.001f && swing < lastSwing - 0.35f);
        lastSwing = swing;

        boolean hitTriggered = TargetManager.getTimeSinceLastHitMs() < 90L && (now - lastHitTriggeredMs) > 140L;
        boolean triggerAttack = swingStarted || hitTriggered;
        if (hitTriggered) lastHitTriggeredMs = now;

        LivingEntity target = TargetManager.getTarget(false, 2.5);
        Vec3d look = mc.player.getRotationVec(tickProgress);
        Vec3d strikeBase = (target != null)
                ? target.getLerpedPos(tickProgress).add(0, target.getHeight() * 0.55, 0)
                : playerPos.add(0, mc.player.getStandingEyeHeight() * 0.85, 0).add(look.multiply(2.2));

        MatrixStack matrices = context.matrices();
        VertexConsumerProvider consumers = context.consumers();
        if (matrices == null || consumers == null) return;

        Identifier atlas = getPetAtlas();
        VertexConsumer solidVc = consumers.getBuffer(RenderLayers.entityCutoutNoCull(atlas));

        float smoothMove = 1.0f - (float) Math.exp(-7.5 * dt);
        float smoothAttack = 1.0f - (float) Math.exp(-15.0 * dt);

        int count = activePets.size();
        for (int idx = 0; idx < count; idx++) {
            PetType type = activePets.get(idx);
            PetState st = STATES.get(type);

            float scale = getScale(type.moduleName);
            double orbitPhase = (Math.PI * 2.0 * idx) / count;
            double orbitSpeed = type.flying ? 1.15 : 0.85;
            double orbitRadius = type.flying ? 1.55 : 1.85;
            double angle = (now / 1000.0) * orbitSpeed + orbitPhase;

            if (triggerAttack) {
                st.attackTimer = 1.0f;
                double offAng = orbitPhase + (now % 360) * 0.01;
                double spread = count > 1 ? 0.38 : 0.0;
                st.attackPoint = strikeBase.add(Math.cos(offAng) * spread, 0, Math.sin(offAng) * spread);
            }

            if (st.attackTimer > 0.0f) {
                st.attackTimer = Math.max(0.0f, st.attackTimer - dt * 1.9f);
                if (target != null && !target.isRemoved()) {
                    Vec3d tp = target.getLerpedPos(tickProgress).add(0, target.getHeight() * 0.55, 0);
                    double spread = count > 1 ? 0.38 : 0.0;
                    st.attackPoint = tp.add(Math.cos(orbitPhase) * spread, 0, Math.sin(orbitPhase) * spread);
                }
            }

            double wx = playerPos.x + Math.cos(angle) * orbitRadius;
            double wz = playerPos.z + Math.sin(angle) * orbitRadius;
            double wy = type.flying
                    ? playerPos.y + 1.25 + Math.sin((now / 1000.0) * 2.6 + orbitPhase) * 0.16
                    : findGroundY(mc, wx, wz, playerPos.y);

            Vec3d desiredPos;
            float moveRate;
            if (st.attackTimer > 0.32f) {
                Vec3d dirToTarget = st.attackPoint.subtract(playerPos);
                Vec3d flatDir = new Vec3d(dirToTarget.x, 0, dirToTarget.z);
                if (flatDir.lengthSquared() > 0.01) flatDir = flatDir.normalize();
                double leapY = type.flying
                        ? st.attackPoint.y
                        : findGroundY(mc, st.attackPoint.x - flatDir.x * 0.45, st.attackPoint.z - flatDir.z * 0.45, st.attackPoint.y)
                        + Math.sin(((st.attackTimer - 0.32f) / 0.68f) * Math.PI) * 0.42;
                desiredPos = new Vec3d(
                        st.attackPoint.x - flatDir.x * 0.45,
                        leapY,
                        st.attackPoint.z - flatDir.z * 0.45
                );
                moveRate = smoothAttack;
            } else {
                desiredPos = new Vec3d(wx, wy, wz);
                moveRate = smoothMove;
            }

            if (st.pos == null || st.pos.squaredDistanceTo(playerPos) > 18.0 * 18.0) {
                st.pos = desiredPos;
            } else {
                st.pos = new Vec3d(
                        MathHelper.lerp(moveRate, st.pos.x, desiredPos.x),
                        MathHelper.lerp(moveRate, st.pos.y, desiredPos.y),
                        MathHelper.lerp(moveRate, st.pos.z, desiredPos.z)
                );
            }

            Vec3d lookTarget = (st.attackTimer > 0.25f) ? st.attackPoint : desiredPos;
            double dx = lookTarget.x - st.pos.x;
            double dz = lookTarget.z - st.pos.z;
            if (dx * dx + dz * dz > 0.0004) {
                float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                st.yaw = lerpAngle(st.yaw, targetYaw, 1.0f - (float) Math.exp(-14.0 * dt));
            }

            if (type == PetType.SPIRIT) {
                st.spiritTrail.add(0, st.pos);
                if (st.spiritTrail.size() > 12) st.spiritTrail.remove(st.spiritTrail.size() - 1);
            }

            float walkCycle = (float) ((now / 1000.0) * 9.0 + orbitPhase);
            float attackSwing = st.attackTimer > 0.35f
                    ? MathHelper.sin(((st.attackTimer - 0.35f) / 0.65f) * (float) Math.PI)
                    : 0.0f;

            if (type == PetType.SPIRIT) {
                VertexConsumer transVc = consumers.getBuffer(RenderLayers.entityTranslucent(atlas));
                drawSpirit(transVc, matrices, cam, st, scale, attackSwing, now);
            } else {
                matrices.push();
                matrices.translate(st.pos.x - cam.x, st.pos.y - cam.y, st.pos.z - cam.z);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-st.yaw));
                matrices.scale(scale, scale, scale);

                switch (type) {
                    case DOG -> drawDog(solidVc, matrices, walkCycle, attackSwing, now);
                    case CAT -> drawCat(solidVc, matrices, walkCycle, attackSwing, now);
                    case DRAGON -> drawDragon(solidVc, matrices, attackSwing, now);
                    case ANGEL -> drawAngel(solidVc, matrices, attackSwing, now);
                    case DEMON -> drawDemon(solidVc, matrices, attackSwing, now);
                    case BEAR -> drawBear(solidVc, matrices, walkCycle, attackSwing);
                    default -> {}
                }
                matrices.pop();
            }

            // Вспышка совместного удара
            if (st.attackTimer > 0.45f) {
                float slashAge = 1.0f - (st.attackTimer - 0.45f) / 0.55f;
                VertexConsumer lightVc = consumers.getBuffer(RenderLayers.lightning());
                drawPetAttackSlash(lightVc, matrices, cam, st.attackPoint, st.yaw, slashAge, type);
            }
        }
    }

    // ==================== 1. СОБАКА (Чиби-волчонок) ====================
    private static void drawDog(VertexConsumer vc, MatrixStack m, float walk, float atk, long now) {
        float legSwing = MathHelper.sin(walk) * 28.0f;
        float bodyPitch = -atk * 18.0f;

        m.push();
        m.translate(0, 0.18f, 0);
        m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(bodyPitch));

        // 4 лапы на суставах
        drawLimb(vc, m, -0.06f, 0.0f, -0.13f, -legSwing, 0.028f, 0.18f, T_FUR, 225, 195, 168);
        drawLimb(vc, m, 0.06f, 0.0f, -0.13f, legSwing, 0.028f, 0.18f, T_FUR, 225, 195, 168);
        drawLimb(vc, m, -0.06f, 0.0f, 0.11f, legSwing - atk * 55f, 0.028f, 0.18f, T_FUR, 238, 210, 184);
        drawLimb(vc, m, 0.06f, 0.0f, 0.11f, -legSwing - atk * 55f, 0.028f, 0.18f, T_FUR, 238, 210, 184);

        // Пушистая грудка и туловище
        Matrix4f mat = m.peek().getPositionMatrix();
        cube(vc, mat, -0.095f, -0.02f, -0.16f, 0.095f, 0.14f, 0.12f, T_FUR, 240, 212, 184, 255);
        cube(vc, mat, -0.115f, -0.03f, 0.05f, 0.115f, 0.16f, 0.17f, T_FUR, 252, 235, 218, 255); // пушистая грудь
        // Розовый ошейник с золотым бубенчиком
        cubeFront(vc, mat, -0.105f, 0.04f, 0.15f, 0.105f, 0.14f, 0.19f, T_FUR, T_COLLAR, 255, 255, 255, 255);

        // Виляющий пушистый хвост
        m.push();
        m.translate(0, 0.10f, -0.16f);
        m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(MathHelper.sin(now * 0.014f) * 28.0f));
        m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-35.0f));
        cube(vc, m.peek().getPositionMatrix(), -0.03f, -0.03f, -0.15f, 0.03f, 0.03f, 0.0f, T_FUR, 235, 204, 174, 255);
        m.pop();

        // Голова с ушками, мордочкой и пиксель-арт лицом
        m.push();
        m.translate(0, 0.16f, 0.18f);
        m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(atk * 14f + MathHelper.sin(now * 0.004f) * 4f));
        Matrix4f hm = m.peek().getPositionMatrix();
        cubeHead(vc, hm, -0.11f, -0.06f, -0.06f, 0.11f, 0.14f, 0.14f, T_FUR, T_FACE_DOG, 255, 255, 255);
        // Мордочка + чёрный носик
        cube(vc, hm, -0.055f, -0.055f, 0.14f, 0.055f, 0.025f, 0.21f, T_FUR, 245, 224, 200, 255);
        cube(vc, hm, -0.022f, -0.005f, 0.205f, 0.022f, 0.025f, 0.225f, T_SOLID, 38, 30, 36, 255);
        // Ушки с розовым внутри
        cube(vc, hm, -0.105f, 0.14f, -0.02f, -0.05f, 0.22f, 0.03f, T_FUR, 215, 178, 148, 255);
        cube(vc, hm, 0.05f, 0.14f, -0.02f, 0.105f, 0.22f, 0.03f, T_FUR, 215, 178, 148, 255);
        cube(vc, hm, -0.09f, 0.145f, 0.028f, -0.065f, 0.20f, 0.035f, T_SOLID, 244, 150, 185, 255);
        cube(vc, hm, 0.065f, 0.145f, 0.028f, 0.09f, 0.20f, 0.035f, T_SOLID, 244, 150, 185, 255);
        m.pop();

        m.pop();
    }

    // ==================== 2. КОТ ====================
    private static void drawCat(VertexConsumer vc, MatrixStack m, float walk, float atk, long now) {
        float legSwing = MathHelper.sin(walk) * 26.0f;

        m.push();
        m.translate(0, 0.15f, 0);
        m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-atk * 15f));

        drawLimb(vc, m, -0.05f, 0, -0.13f, -legSwing, 0.023f, 0.15f, T_FUR, 68, 62, 78);
        drawLimb(vc, m, 0.05f, 0, -0.13f, legSwing, 0.023f, 0.15f, T_FUR, 68, 62, 78);
        drawLimb(vc, m, -0.05f, 0, 0.10f, legSwing - atk * 60f, 0.023f, 0.15f, T_FUR, 80, 74, 92);
        drawLimb(vc, m, 0.05f, 0, 0.10f, -legSwing - atk * 60f, 0.023f, 0.15f, T_FUR, 80, 74, 92);

        Matrix4f mat = m.peek().getPositionMatrix();
        cube(vc, mat, -0.075f, -0.01f, -0.16f, 0.075f, 0.11f, 0.14f, T_FUR, 72, 66, 84, 255);
        // Белый нагрудник
        cube(vc, mat, -0.055f, 0.0f, 0.12f, 0.055f, 0.09f, 0.15f, T_FUR, 245, 240, 250, 255);

        // Длинный изогнутый 2-сегментный хвост с розовым кончиком
        m.push();
        m.translate(0, 0.08f, -0.16f);
        m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(MathHelper.sin(now * 0.007f) * 24f));
        m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(45f));
        cube(vc, m.peek().getPositionMatrix(), -0.02f, 0, -0.02f, 0.02f, 0.14f, 0.02f, T_FUR, 72, 66, 84, 255);
        m.translate(0, 0.14f, 0);
        m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-25f));
        cube(vc, m.peek().getPositionMatrix(), -0.018f, 0, -0.018f, 0.018f, 0.12f, 0.018f, T_FUR, 244, 114, 182, 255);
        m.pop();

        // Голова котика с треугольными ушками
        m.push();
        m.translate(0, 0.13f, 0.16f);
        m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(MathHelper.sin(now * 0.003f) * 5f));
        Matrix4f hm = m.peek().getPositionMatrix();
        cubeHead(vc, hm, -0.095f, -0.05f, -0.05f, 0.095f, 0.12f, 0.12f, T_FUR, T_FACE_CAT, 255, 255, 255);
        cube(vc, hm, -0.09f, 0.12f, -0.01f, -0.04f, 0.19f, 0.04f, T_FUR, 68, 62, 78, 255);
        cube(vc, hm, 0.04f, 0.12f, -0.01f, 0.09f, 0.19f, 0.04f, T_FUR, 68, 62, 78, 255);
        cube(vc, hm, -0.075f, 0.125f, 0.036f, -0.052f, 0.17f, 0.044f, T_SOLID, 244, 114, 182, 255);
        cube(vc, hm, 0.052f, 0.125f, 0.036f, 0.075f, 0.17f, 0.044f, T_SOLID, 244, 114, 182, 255);
        m.pop();

        m.pop();
    }

    // ==================== 3. ДРАКОН ====================
    private static void drawDragon(VertexConsumer vc, MatrixStack m, float atk, long now) {
        m.push();
        m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(atk * 22.0f));
        Matrix4f mat = m.peek().getPositionMatrix();

        // Чешуйчатое тело + спинные гребни
        cube(vc, mat, -0.09f, -0.07f, -0.18f, 0.09f, 0.08f, 0.16f, T_SCALES, 52, 38, 72, 255);
        cube(vc, mat, -0.018f, 0.08f, -0.14f, 0.018f, 0.14f, -0.06f, T_SOLID, 195, 90, 255, 255);
        cube(vc, mat, -0.018f, 0.08f, -0.02f, 0.018f, 0.15f, 0.06f, T_SOLID, 195, 90, 255, 255);

        // Шея + голова дракона + вытянутая морда + рога
        m.push();
        m.translate(0, 0.05f, 0.16f);
        cube(vc, m.peek().getPositionMatrix(), -0.045f, -0.02f, -0.02f, 0.045f, 0.12f, 0.08f, T_SCALES, 56, 42, 78, 255);
        m.translate(0, 0.12f, 0.07f);
        Matrix4f hm = m.peek().getPositionMatrix();
        cubeHead(vc, hm, -0.085f, -0.05f, -0.05f, 0.085f, 0.10f, 0.11f, T_SCALES, T_FACE_DRAGON, 255, 255, 255);
        cube(vc, hm, -0.055f, -0.045f, 0.11f, 0.055f, 0.035f, 0.22f, T_SCALES, 64, 48, 88, 255);
        cube(vc, hm, -0.07f, 0.10f, -0.03f, -0.04f, 0.19f, -0.08f, T_SOLID, 210, 105, 255, 255);
        cube(vc, hm, 0.04f, 0.10f, -0.03f, 0.07f, 0.19f, -0.08f, T_SOLID, 210, 105, 255, 255);
        m.pop();

        // Суставной хвост
        m.push();
        m.translate(0, 0.01f, -0.18f);
        m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(MathHelper.sin(now * 0.008f) * 20f));
        cube(vc, m.peek().getPositionMatrix(), -0.03f, -0.03f, -0.18f, 0.03f, 0.03f, 0, T_SCALES, 50, 36, 70, 255);
        cube(vc, m.peek().getPositionMatrix(), -0.05f, -0.015f, -0.24f, 0.05f, 0.015f, -0.17f, T_SOLID, 195, 90, 255, 255);
        m.pop();

        // 2-сегментные машущие крылья дракона
        float flap = MathHelper.sin(now * 0.011f) * (24f + atk * 26f);
        for (int side : new int[]{1, -1}) {
            m.push();
            m.translate(side * 0.09f, 0.06f, 0.02f);
            m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * flap));
            Matrix4f w1 = m.peek().getPositionMatrix();
            cube(vc, w1, 0, -0.015f, -0.02f, side * 0.22f, 0.02f, 0.02f, T_SOLID, 42, 30, 56, 255);
            cube(vc, w1, side * 0.01f, -0.008f, -0.18f, side * 0.22f, 0.008f, -0.01f, T_SCALES, 155, 55, 235, 255);

            m.translate(side * 0.22f, 0, 0);
            m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * (flap * 0.45f - 12f)));
            Matrix4f w2 = m.peek().getPositionMatrix();
            cube(vc, w2, 0, -0.012f, -0.015f, side * 0.24f, 0.015f, 0.015f, T_SOLID, 42, 30, 56, 255);
            cube(vc, w2, 0, -0.006f, -0.16f, side * 0.23f, 0.006f, -0.01f, T_SCALES, 185, 80, 255, 255);
            m.pop();
        }
        m.pop();
    }

    // ==================== 4. АНГЕЛ ====================
    private static void drawAngel(VertexConsumer vc, MatrixStack m, float atk, long now) {
        m.push();
        m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(atk * 18.0f));
        Matrix4f mat = m.peek().getPositionMatrix();

        // Белая туника + золотой пояс + ручки
        cube(vc, mat, -0.085f, -0.18f, -0.07f, 0.085f, 0.06f, 0.07f, T_FEATHER, 255, 252, 245, 255);
        cube(vc, mat, -0.09f, -0.05f, -0.075f, 0.09f, -0.01f, 0.075f, T_SOLID, 255, 215, 95, 255);
        cube(vc, mat, -0.125f, -0.06f, -0.025f, -0.085f, 0.05f + atk * 0.06f, 0.035f, T_SOLID, 255, 230, 210, 255);
        cube(vc, mat, 0.085f, -0.06f, -0.025f, 0.125f, 0.05f + atk * 0.06f, 0.035f, T_SOLID, 255, 230, 210, 255);

        // Голова с волосами, глазами и парящим золотым нимбом
        cubeHead(vc, mat, -0.09f, 0.06f, -0.08f, 0.09f, 0.23f, 0.08f, T_SOLID, T_FACE_ANGEL, 255, 255, 255);
        cube(vc, mat, -0.095f, 0.19f, -0.085f, 0.095f, 0.24f, 0.05f, T_FEATHER, 255, 215, 75, 255); // золотая причёска

        float hb = MathHelper.sin(now * 0.005f) * 0.018f;
        cube(vc, mat, -0.095f, 0.29f + hb, -0.095f, 0.095f, 0.315f + hb, -0.07f, T_SOLID, 255, 225, 110, 255);
        cube(vc, mat, -0.095f, 0.29f + hb, 0.07f, 0.095f, 0.315f + hb, 0.095f, T_SOLID, 255, 225, 110, 255);
        cube(vc, mat, -0.095f, 0.29f + hb, -0.07f, -0.07f, 0.315f + hb, 0.07f, T_SOLID, 255, 225, 110, 255);
        cube(vc, mat, 0.07f, 0.29f + hb, -0.07f, 0.095f, 0.315f + hb, 0.07f, T_SOLID, 255, 225, 110, 255);

        // Перьевые крылышки
        float flap = MathHelper.sin(now * 0.009f) * (18f + atk * 24f);
        for (int side : new int[]{1, -1}) {
            m.push();
            m.translate(side * 0.08f, 0.02f, -0.07f);
            m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(side * (-22f + flap)));
            Matrix4f wm = m.peek().getPositionMatrix();
            cube(vc, wm, 0, -0.06f, -0.015f, side * 0.26f, 0.10f, 0.015f, T_FEATHER, 255, 252, 240, 255);
            cube(vc, wm, side * 0.05f, -0.14f, -0.01f, side * 0.22f, -0.06f, 0.01f, T_FEATHER, 255, 232, 165, 255);
            m.pop();
        }
        m.pop();
    }

    // ==================== 5. ДЕМОН ====================
    private static void drawDemon(VertexConsumer vc, MatrixStack m, float atk, long now) {
        m.push();
        m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(atk * 22.0f));
        Matrix4f mat = m.peek().getPositionMatrix();

        cube(vc, mat, -0.085f, -0.16f, -0.07f, 0.085f, 0.06f, 0.07f, T_SCALES, 90, 22, 46, 255);
        cube(vc, mat, -0.12f, -0.05f, -0.025f, -0.085f, 0.05f + atk * 0.07f, 0.03f, T_SOLID, 130, 32, 60, 255);
        cube(vc, mat, 0.085f, -0.05f, -0.025f, 0.12f, 0.05f + atk * 0.07f, 0.03f, T_SOLID, 130, 32, 60, 255);

        cubeHead(vc, mat, -0.09f, 0.06f, -0.08f, 0.09f, 0.23f, 0.08f, T_SOLID, T_FACE_DEMON, 255, 255, 255);
        // Изогнутые рога демона
        cube(vc, mat, -0.085f, 0.23f, -0.02f, -0.045f, 0.31f, 0.03f, T_SOLID, 244, 63, 94, 255);
        cube(vc, mat, -0.105f, 0.30f, 0.0f, -0.065f, 0.36f, 0.045f, T_SOLID, 255, 130, 170, 255);
        cube(vc, mat, 0.045f, 0.23f, -0.02f, 0.085f, 0.31f, 0.03f, T_SOLID, 244, 63, 94, 255);
        cube(vc, mat, 0.065f, 0.30f, 0.0f, 0.105f, 0.36f, 0.045f, T_SOLID, 255, 130, 170, 255);

        // Хвост с трезубцем
        m.push();
        m.translate(0, -0.10f, -0.07f);
        m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(MathHelper.sin(now * 0.01f) * 20f));
        cube(vc, m.peek().getPositionMatrix(), -0.015f, -0.015f, -0.18f, 0.015f, 0.015f, 0, T_SOLID, 225, 50, 90, 255);
        cube(vc, m.peek().getPositionMatrix(), -0.045f, -0.02f, -0.23f, 0.045f, 0.02f, -0.18f, T_SOLID, 255, 100, 140, 255);
        m.pop();

        // Крылья демона
        float flap = MathHelper.sin(now * 0.012f) * (22f + atk * 26f);
        for (int side : new int[]{1, -1}) {
            m.push();
            m.translate(side * 0.08f, 0.02f, -0.07f);
            m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(side * (-24f + flap)));
            Matrix4f wm = m.peek().getPositionMatrix();
            cube(vc, wm, 0, -0.08f, -0.012f, side * 0.30f, 0.11f, 0.012f, T_SCALES, 225, 55, 105, 255);
            cube(vc, wm, 0, 0.09f, -0.02f, side * 0.32f, 0.13f, 0.02f, T_SOLID, 36, 16, 24, 255);
            m.pop();
        }
        m.pop();
    }

    // ==================== 6. ДУХ ====================
    private static void drawSpirit(VertexConsumer vc, MatrixStack m, Vec3d cam, PetState st, float scale, float atk, long now) {
        for (int i = st.spiritTrail.size() - 1; i >= 1; i--) {
            Vec3d p = st.spiritTrail.get(i);
            float t = 1.0f - i / (float) st.spiritTrail.size();
            float r = (0.04f + 0.085f * t) * scale;
            int a = Math.round(145 * t * t);
            m.push();
            m.translate(p.x - cam.x, p.y - cam.y, p.z - cam.z);
            cube(vc, m.peek().getPositionMatrix(), -r, -r, -r, r, r, r, T_SOLID, 160, 225, 255, a);
            m.pop();
        }

        m.push();
        m.translate(st.pos.x - cam.x, st.pos.y - cam.y, st.pos.z - cam.z);
        m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-st.yaw));
        m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(atk * 22.0f));
        m.scale(scale, scale, scale);
        Matrix4f mat = m.peek().getPositionMatrix();

        float pulse = 1.0f + MathHelper.sin(now * 0.008f) * 0.05f;
        // Внешняя светящаяся оболочка + лицо Духа внутри
        cubeHead(vc, mat, -0.105f, -0.02f, -0.10f, 0.105f, 0.19f, 0.10f, T_SOLID, T_FACE_SPIRIT, 255, 255, 255);
        cube(vc, mat, -0.065f, -0.14f, -0.06f, 0.065f, -0.02f, 0.06f, T_SOLID, 185, 235, 255, 210);
        cube(vc, mat, -0.135f * pulse, -0.05f, -0.13f * pulse, 0.135f * pulse, 0.22f * pulse, 0.13f * pulse,
                T_SOLID, 130, 215, 255, 85);
        m.pop();
    }

    // ==================== 7. МЕДВЕДЬ ====================
    private static void drawBear(VertexConsumer vc, MatrixStack m, float walk, float atk) {
        float legSwing = MathHelper.sin(walk) * 24.0f;
        float bodyPitch = -atk * 22.0f;

        m.push();
        m.translate(0, 0.17f, 0);
        m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(bodyPitch));

        drawLimb(vc, m, -0.095f, 0, -0.13f, -legSwing, 0.045f, 0.17f, T_FUR, 128, 86, 56);
        drawLimb(vc, m, 0.095f, 0, -0.13f, legSwing, 0.045f, 0.17f, T_FUR, 128, 86, 56);
        drawLimb(vc, m, -0.095f, 0, 0.13f, legSwing - atk * 65f, 0.045f, 0.17f, T_FUR, 140, 96, 64);
        drawLimb(vc, m, 0.095f, 0, 0.13f, -legSwing - atk * 65f, 0.045f, 0.17f, T_FUR, 140, 96, 64);

        Matrix4f mat = m.peek().getPositionMatrix();
        cube(vc, mat, -0.145f, -0.02f, -0.18f, 0.145f, 0.20f, 0.18f, T_FUR, 144, 98, 66, 255);
        cube(vc, mat, -0.04f, 0.07f, -0.23f, 0.04f, 0.15f, -0.18f, T_FUR, 165, 118, 84, 255); // хвостик

        // Круглая голова медведя с ушками, мордочкой и носом
        m.push();
        m.translate(0, 0.19f, 0.21f);
        Matrix4f hm = m.peek().getPositionMatrix();
        cubeHead(vc, hm, -0.135f, -0.09f, -0.08f, 0.135f, 0.14f, 0.12f, T_FUR, T_FACE_BEAR, 255, 255, 255);
        cube(vc, hm, -0.15f, 0.11f, -0.02f, -0.085f, 0.18f, 0.03f, T_FUR, 122, 82, 54, 255);
        cube(vc, hm, 0.085f, 0.11f, -0.02f, 0.15f, 0.18f, 0.03f, T_FUR, 122, 82, 54, 255);
        cube(vc, hm, -0.07f, -0.085f, 0.12f, 0.07f, 0.015f, 0.19f, T_FUR, 204, 166, 134, 255);
        cube(vc, hm, -0.03f, -0.015f, 0.185f, 0.03f, 0.015f, 0.205f, T_SOLID, 34, 24, 22, 255);
        m.pop();

        m.pop();
    }

    private static void drawLimb(VertexConsumer vc, MatrixStack m, float px, float py, float pz,
                                 float rotX, float halfW, float len, int tile, int r, int g, int b) {
        m.push();
        m.translate(px, py, pz);
        m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(rotX));
        cube(vc, m.peek().getPositionMatrix(), -halfW, -len, -halfW, halfW, 0.02f, halfW, tile, r, g, b, 255);
        m.pop();
    }

    private static void drawPetAttackSlash(VertexConsumer vc, MatrixStack matrices, Vec3d cam,
                                           Vec3d point, float yaw, float age, PetType type) {
        int[] rgb = switch (type) {
            case DRAGON -> new int[]{195, 90, 255};
            case ANGEL -> new int[]{255, 230, 140};
            case SPIRIT -> new int[]{140, 225, 255};
            case DEMON -> new int[]{244, 63, 94};
            default -> new int[]{244, 114, 182};
        };

        int alpha = Math.round(210 * (1.0f - age));
        if (alpha <= 4) return;

        matrices.push();
        matrices.translate(point.x - cam.x, point.y - cam.y, point.z - cam.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yaw));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(35.0f));
        Matrix4f mat = matrices.peek().getPositionMatrix();

        float rOut = 0.25f + age * 0.42f;
        float rIn = Math.max(0.05f, rOut - 0.11f);
        int segs = 10;
        for (int i = 0; i < segs; i++) {
            double a0 = -0.9 + (1.8 * i) / segs;
            double a1 = -0.9 + (1.8 * (i + 1)) / segs;
            float x0 = (float) Math.sin(a0) * rIn, y0 = (float) Math.cos(a0) * rIn * 0.45f;
            float x1 = (float) Math.sin(a1) * rIn, y1 = (float) Math.cos(a1) * rIn * 0.45f;
            float ox0 = (float) Math.sin(a0) * rOut, oy0 = (float) Math.cos(a0) * rOut * 0.45f;
            float ox1 = (float) Math.sin(a1) * rOut, oy1 = (float) Math.cos(a1) * rOut * 0.45f;

            slashQuad(vc, mat, x0, y0, 0, x1, y1, 0, ox1, oy1, 0, ox0, oy0, 0, rgb[0], rgb[1], rgb[2], alpha);
            slashQuad(vc, mat, x0, y0, 0, ox0, oy0, 0, ox1, oy1, 0, x1, y1, 0, rgb[0], rgb[1], rgb[2], alpha);
        }
        matrices.pop();
    }

    private static double findGroundY(MinecraftClient mc, double wx, double wz, double refY) {
        BlockPos.Mutable bp = new BlockPos.Mutable();
        int px = MathHelper.floor(wx);
        int pz = MathHelper.floor(wz);
        int startY = MathHelper.floor(refY + 1.5);
        for (int y = startY; y >= startY - 4; y--) {
            bp.set(px, y, pz);
            var shape = mc.world.getBlockState(bp).getCollisionShape(mc.world, bp);
            if (!shape.isEmpty()) {
                return y + shape.getMax(Direction.Axis.Y);
            }
        }
        return refY;
    }

    private static float getScale(String moduleName) {
        VisualModule m = ModuleManager.get(moduleName);
        if (m == null) return 1.0f;
        for (Setting s : m.getSettings()) {
            if (s instanceof Setting.SliderSetting sl && s.getName().equals("Размер")) {
                return sl.getFloat();
            }
        }
        return 1.0f;
    }

    private static float lerpAngle(float from, float to, float t) {
        float diff = MathHelper.wrapDegrees(to - from);
        return from + diff * t;
    }

    // Куб с текстурой и 3D-затенением граней
    private static void cube(VertexConsumer vc, Matrix4f mat,
                             float x1, float y1, float z1, float x2, float y2, float z2,
                             int tile, int r, int g, int b, int a) {
        cubeFront(vc, mat, x1, y1, z1, x2, y2, z2, tile, tile, r, g, b, a);
    }

    // Голова: на передней (+Z) грани лицо, остальные грани — мех/кожа, цвет берется из самого лица
    private static void cubeHead(VertexConsumer vc, Matrix4f mat,
                                 float x1, float y1, float z1, float x2, float y2, float z2,
                                 int sideTile, int faceTile, int r, int g, int b) {
        int[] base = getHeadSideColor(faceTile);
        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;
        int ov = OverlayTexture.DEFAULT_UV;

        // Перед (+Z) — лицо
        face(vc, mat, x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2, faceTile,
                Math.round(r * 0.94f), Math.round(g * 0.94f), Math.round(b * 0.94f), 255, 0, 0, 1, ov, light);
        // Зад (-Z)
        face(vc, mat, x2, y1, z1, x1, y1, z1, x1, y2, z1, x2, y2, z1, sideTile,
                Math.round(base[0] * 0.80f), Math.round(base[1] * 0.80f), Math.round(base[2] * 0.80f), 255, 0, 0, -1, ov, light);
        // Верх (+Y)
        face(vc, mat, x1, y2, z2, x2, y2, z2, x2, y2, z1, x1, y2, z1, sideTile,
                base[0], base[1], base[2], 255, 0, 1, 0, ov, light);
        // Низ (-Y)
        face(vc, mat, x1, y1, z1, x2, y1, z1, x2, y1, z2, x1, y1, z2, sideTile,
                Math.round(base[0] * 0.65f), Math.round(base[1] * 0.65f), Math.round(base[2] * 0.65f), 255, 0, -1, 0, ov, light);
        // Право (+X)
        face(vc, mat, x2, y1, z2, x2, y1, z1, x2, y2, z1, x2, y2, z2, sideTile,
                Math.round(base[0] * 0.82f), Math.round(base[1] * 0.82f), Math.round(base[2] * 0.82f), 255, 1, 0, 0, ov, light);
        // Лево (-X)
        face(vc, mat, x1, y1, z1, x1, y1, z2, x1, y2, z2, x1, y2, z1, sideTile,
                Math.round(base[0] * 0.82f), Math.round(base[1] * 0.82f), Math.round(base[2] * 0.82f), 255, -1, 0, 0, ov, light);
    }

    private static int[] getHeadSideColor(int faceTile) {
        return switch (faceTile) {
            case T_FACE_DOG -> new int[]{238, 211, 184};
            case T_FACE_CAT -> new int[]{62, 56, 72};
            case T_FACE_BEAR -> new int[]{140, 91, 60};
            case T_FACE_DRAGON -> new int[]{42, 30, 56};
            case T_FACE_ANGEL -> new int[]{250, 204, 21};
            case T_FACE_DEMON -> new int[]{109, 25, 53};
            case T_FACE_SPIRIT -> new int[]{210, 245, 255};
            default -> new int[]{255, 255, 255};
        };
    }

    private static void cubeFront(VertexConsumer vc, Matrix4f mat,
                                  float x1, float y1, float z1, float x2, float y2, float z2,
                                  int sideTile, int frontTile, int r, int g, int b, int a) {
        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;
        int ov = OverlayTexture.DEFAULT_UV;

        face(vc, mat, x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2, frontTile,
                Math.round(r * 0.92f), Math.round(g * 0.92f), Math.round(b * 0.92f), a, 0, 0, 1, ov, light);
        face(vc, mat, x2, y1, z1, x1, y1, z1, x1, y2, z1, x2, y2, z1, sideTile,
                Math.round(r * 0.78f), Math.round(g * 0.78f), Math.round(b * 0.78f), a, 0, 0, -1, ov, light);
        face(vc, mat, x1, y2, z2, x2, y2, z2, x2, y2, z1, x1, y2, z1, sideTile,
                r, g, b, a, 0, 1, 0, ov, light);
        face(vc, mat, x1, y1, z1, x2, y1, z1, x2, y1, z2, x1, y1, z2, sideTile,
                Math.round(r * 0.64f), Math.round(g * 0.64f), Math.round(b * 0.64f), a, 0, -1, 0, ov, light);
        face(vc, mat, x2, y1, z2, x2, y1, z1, x2, y2, z1, x2, y2, z2, sideTile,
                Math.round(r * 0.80f), Math.round(g * 0.80f), Math.round(b * 0.80f), a, 1, 0, 0, ov, light);
        face(vc, mat, x1, y1, z1, x1, y1, z2, x1, y2, z2, x1, y2, z1, sideTile,
                Math.round(r * 0.80f), Math.round(g * 0.80f), Math.round(b * 0.80f), a, -1, 0, 0, ov, light);
    }

    private static void face(VertexConsumer vc, Matrix4f mat,
                             float x1, float y1, float z1,
                             float x2, float y2, float z2,
                             float x3, float y3, float z3,
                             float x4, float y4, float z4,
                             int tile, int r, int g, int b, int a,
                             float nx, float ny, float nz, int ov, int light) {
        int tx = tile % 8;
        int ty = tile / 8;
        float u0 = (tx * 8 + 0.08f) / 64.0f;
        float u1 = ((tx + 1) * 8 - 0.08f) / 64.0f;
        float v0 = (ty * 8 + 0.08f) / 64.0f;
        float v1 = ((ty + 1) * 8 - 0.08f) / 64.0f;

        vc.vertex(mat, x1, y1, z1).color(r, g, b, a).texture(u0, v1).overlay(ov).light(light).normal(nx, ny, nz);
        vc.vertex(mat, x2, y2, z2).color(r, g, b, a).texture(u1, v1).overlay(ov).light(light).normal(nx, ny, nz);
        vc.vertex(mat, x3, y3, z3).color(r, g, b, a).texture(u1, v0).overlay(ov).light(light).normal(nx, ny, nz);
        vc.vertex(mat, x4, y4, z4).color(r, g, b, a).texture(u0, v0).overlay(ov).light(light).normal(nx, ny, nz);
    }

    private static void slashQuad(VertexConsumer vc, Matrix4f mat,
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