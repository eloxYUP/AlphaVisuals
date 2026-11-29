package ru.alphavisuals.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;
import ru.alphavisuals.visuals.JumpCirclesRenderer;

@Mixin(LivingEntity.class)
public class MixinLivingEntity {
    @Inject(method = "getHandSwingDuration", at = @At("RETURN"), cancellable = true)
    private void onGetHandSwingDuration(CallbackInfoReturnable<Integer> cir) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || (Object) this != mc.player) return;

        VisualModule mod = ModuleManager.get("AnimationHit");
        if (mod == null || !mod.isEnabled()) return;

        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.SliderSetting sl && s.getName().equals("Скорость удара")) {
                int base = cir.getReturnValue();
                int adjusted = Math.max(2, Math.round(base / sl.getFloat()));
                cir.setReturnValue(adjusted);
                return;
            }
        }
    }

    @Inject(method = "jump", at = @At("TAIL"))
    private void onJump(CallbackInfo ci) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null && (Object) this == mc.player) {
            JumpCirclesRenderer.onPlayerJump();
        }
    }
}