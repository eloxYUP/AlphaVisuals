package ru.alphavisuals.mixin;

import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.render.fog.AtmosphericFogModifier;
import net.minecraft.client.render.fog.FogData;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;

@Mixin(AtmosphericFogModifier.class)
public class MixinAtmosphericFogModifier {
    @Inject(method = "getFogColor", at = @At("RETURN"), cancellable = true)
    private void onGetFogColor(ClientWorld world, Camera camera, int viewDistance, float skyDarkness,
                               CallbackInfoReturnable<Integer> cir) {
        VisualModule mod = ModuleManager.get("Custom Fog");
        if (mod == null || !mod.isEnabled()) return;

        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.ColorSetting col) {
                cir.setReturnValue(col.getColor(System.currentTimeMillis()));
                return;
            }
        }
    }

    @Inject(method = "applyStartEndModifier", at = @At("TAIL"))
    private void onApplyStartEnd(FogData data, Camera camera, ClientWorld world, float viewDistance,
                                 RenderTickCounter tickCounter, CallbackInfo ci) {
        VisualModule mod = ModuleManager.get("Custom Fog");
        if (mod == null || !mod.isEnabled()) return;

        float dist = 45.0f;
        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.SliderSetting sl && s.getName().equals("Дальность")) {
                dist = sl.getFloat();
            }
        }

        float start = Math.min(4.0f, dist * 0.25f);
        data.environmentalStart = start;
        data.environmentalEnd = dist;
        data.renderDistanceStart = start;
        data.renderDistanceEnd = dist;
        data.skyEnd = dist;
        data.cloudEnd = dist;
    }
}