package ru.alphavisuals.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;

@Mixin(HeldItemRenderer.class)
public class MixinHeldItemRenderer {
    @Unique
    private static boolean loggedOnce = false;

    @Inject(method = "applySwingOffset", at = @At("HEAD"), cancellable = true)
    private void onApplySwingOffset(MatrixStack matrices, Arm arm, float swingProgress, CallbackInfo ci) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return;
        if (mc.player.isUsingItem() && mc.player.getActiveHand() == Hand.MAIN_HAND) return;

        if (arm == mc.player.getMainArm() && ModuleManager.isEnabled("AnimationHit")) {
            ci.cancel();
        }
    }

    @Inject(
            method = "renderFirstPersonItem",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/util/math/MatrixStack;push()V",
                    shift = At.Shift.AFTER
            )
    )
    private void onRenderFirstPersonItem(AbstractClientPlayerEntity player, float tickProgress, float pitch,
                                         Hand hand, float swingProgress, ItemStack item, float equipProgress,
                                         MatrixStack matrices, OrderedRenderCommandQueue queue, int light,
                                         CallbackInfo ci) {
        if (!loggedOnce) {
            loggedOnce = true;
            System.out.println("[AlphaVisuals] AnimationHit hooked into renderFirstPersonItem OK!");
        }

        if (item.isOf(Items.FILLED_MAP)) return;
        if (player.isUsingItem() && player.getActiveHand() == hand) return;

        VisualModule mod = ModuleManager.get("AnimationHit");
        if (mod == null || !mod.isEnabled()) return;

        float posX = 0f, posY = 0f, posZ = 0f, scale = 1f;
        String mode = "Swipe";

        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.ModeSetting m && s.getName().equals("Режим")) mode = m.get();
            else if (s instanceof Setting.SliderSetting sl) {
                switch (s.getName()) {
                    case "Позиция X" -> posX = sl.getFloat();
                    case "Позиция Y" -> posY = sl.getFloat();
                    case "Позиция Z" -> posZ = sl.getFloat();
                    case "Размер" -> scale = sl.getFloat();
                }
            }
        }

        Arm arm = (hand == Hand.MAIN_HAND) ? player.getMainArm() : player.getMainArm().getOpposite();
        int side = (arm == Arm.RIGHT) ? 1 : -1;

        // Переносим центр вращения/масштаба в точку руки (applyEquipOffset)
        float px = side * 0.56f;
        float py = -0.52f;
        float pz = -0.72f;

        matrices.translate(px + posX * side, py + posY, pz + posZ);

        if (hand == Hand.MAIN_HAND) {
            float sin = MathHelper.sin(MathHelper.sqrt(swingProgress) * (float) Math.PI);
            float sin2 = MathHelper.sin(swingProgress * (float) Math.PI);

            switch (mode) {
                case "Swipe" -> {
                    matrices.translate(-0.10f * sin, 0.03f * sin2, -0.14f * sin);
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(15f + 42f * sin));
                    matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-12f - 62f * sin));
                    matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(32f * sin2));
                }
                case "Smooth" -> {
                    matrices.translate(0f, -0.08f * sin, -0.22f * sin);
                    matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-58f * sin));
                    matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-24f * sin2));
                }
                case "Spin" -> {
                    if (swingProgress > 0.001f) {
                        matrices.translate(0f, 0.04f * sin, -0.14f * sin);
                        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-swingProgress * 360f));
                    }
                }
                case "Block" -> {
                    matrices.translate(-0.10f, 0.04f, -0.05f);
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(48f));
                    matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-56f - 36f * sin));
                    matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(26f));
                }
                case "Bonk" -> {
                    matrices.translate(0f, 0.12f * sin2 - 0.18f * sin, -0.22f * sin);
                    matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-92f * sin));
                }
                case "Katana" -> {
                    matrices.translate(-0.06f, 0.02f, -0.04f);
                    matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(60f - 115f * sin));
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(32f * sin2));
                    matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-42f * sin));
                }
                case "Knife" -> {
                    matrices.translate(-0.12f * sin, -0.04f * sin, -0.34f * sin);
                    matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-32f * sin));
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(22f * sin));
                }
                case "Sigma" -> {
                    float wave = MathHelper.sin(swingProgress * (float) Math.PI * 2.0f);
                    matrices.translate(-0.18f * sin, 0.07f * wave, -0.16f * sin);
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(45f * sin));
                    matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-65f * sin));
                    matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(42f * wave));
                }
            }
        }

        matrices.scale(scale, scale, scale);
        matrices.translate(-px, -py, -pz);
    }
}