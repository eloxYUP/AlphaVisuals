package ru.alphavisuals.utilities;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.SlotActionType;
import org.lwjgl.glfw.GLFW;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;

public class AutoSwapHandler {
    private static boolean wasKeyDown = false;

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.player == null || mc.interactionManager == null || mc.currentScreen != null) {
                wasKeyDown = false;
                return;
            }
            VisualModule mod = ModuleManager.get("AutoSwap");
            if (mod == null || !mod.isEnabled()) {
                wasKeyDown = false;
                return;
            }

            int swapKey = GLFW.GLFW_KEY_UNKNOWN;
            Item item1 = Items.TOTEM_OF_UNDYING;
            Item item2 = Items.SHIELD;
            boolean toOffhand = true;

            for (Setting s : mod.getSettings()) {
                if (s instanceof Setting.KeySetting k) swapKey = k.get();
                else if (s instanceof Setting.ItemSetting it && s.getName().equals("Предмет 1")) item1 = it.getItem();
                else if (s instanceof Setting.ItemSetting it && s.getName().equals("Предмет 2")) item2 = it.getItem();
                else if (s instanceof Setting.ModeSetting m && s.getName().equals("Куда")) toOffhand = m.get().equals("Левая рука");
            }

            if (swapKey <= 0) {
                wasKeyDown = false;
                return;
            }

            long handle = GLFW.glfwGetCurrentContext();
            boolean down = handle != 0L && GLFW.glfwGetKey(handle, swapKey) == GLFW.GLFW_PRESS;
            if (down && !wasKeyDown) {
                performSwap(mc, item1, item2, toOffhand);
            }
            wasKeyDown = down;
        });
    }

    private static void performSwap(MinecraftClient mc, Item item1, Item item2, boolean toOffhand) {
        Item heldItem = toOffhand
                ? mc.player.getOffHandStack().getItem()
                : mc.player.getMainHandStack().getItem();

        Item target = (heldItem == item1) ? item2 : item1;
        int invSlot = findSlot(mc, target);
        if (invSlot == -1 && target == item1) {
            invSlot = findSlot(mc, item2);
        } else if (invSlot == -1 && target == item2) {
            invSlot = findSlot(mc, item1);
        }
        if (invSlot == -1) return;

        int containerSlot = (invSlot < 9) ? (36 + invSlot) : invSlot;
        int swapButton = toOffhand ? 40 : mc.player.getInventory().getSelectedSlot();
        mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, containerSlot, swapButton, SlotActionType.SWAP, mc.player);
    }

    private static int findSlot(MinecraftClient mc, Item item) {
        if (item == Items.AIR) return -1;
        for (int i = 0; i < 36; i++) {
            if (mc.player.getInventory().getStack(i).isOf(item)) {
                return i;
            }
        }
        return -1;
    }
}