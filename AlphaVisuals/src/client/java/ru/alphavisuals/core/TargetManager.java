package ru.alphavisuals.core;

import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResult;

public class TargetManager {
    private static LivingEntity currentTarget = null;
    private static long lastHitMs = 0L;

    public static void init() {
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (world.isClient() && player == mc.player && entity instanceof LivingEntity living && living != mc.player) {
                currentTarget = living;
                lastHitMs = System.currentTimeMillis();
            }
            return ActionResult.PASS;
        });
    }

    public static LivingEntity getTarget(boolean playersOnly, double timeoutSec) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null || currentTarget == null) {
            return null;
        }
        if (currentTarget.isRemoved() || !currentTarget.isAlive() || currentTarget.getHealth() <= 0.0f) {
            return null;
        }
        if (playersOnly && !(currentTarget instanceof PlayerEntity)) {
            return null;
        }
        if (System.currentTimeMillis() - lastHitMs > (long) (timeoutSec * 1000.0)) {
            return null;
        }
        if (currentTarget.squaredDistanceTo(mc.player) > 32.0 * 32.0) {
            return null;
        }
        return currentTarget;
    }

    public static long getTimeSinceLastHitMs() {
        return System.currentTimeMillis() - lastHitMs;
    }
}