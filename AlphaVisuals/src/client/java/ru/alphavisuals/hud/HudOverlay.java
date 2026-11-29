package ru.alphavisuals.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.text.Text;
import org.joml.Matrix3x2fStack;
import org.lwjgl.glfw.GLFW;
import ru.alphavisuals.config.ConfigManager;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.VisualModule;
import ru.alphavisuals.render.FontUtil;
import ru.alphavisuals.render.Render2DUtil;
import ru.alphavisuals.theme.ThemeManager;
import ru.alphavisuals.utilities.GpsManager;

public class HudOverlay {
    private static HudWidget draggingWidget = null;
    private static HudWidget interactingWidget = null;
    private static int dragOffsetX = 0;
    private static int dragOffsetY = 0;
    private static boolean wasMouseDown = false;

    public static void render(DrawContext context, RenderTickCounter tickCounter) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.options.hudHidden) {
            return;
        }

        ThemeManager.Theme theme = ThemeManager.getCurrent();
        boolean inChat = mc.currentScreen instanceof ChatScreen;

        int scaledW = mc.getWindow().getScaledWidth();
        int scaledH = mc.getWindow().getScaledHeight();
        double mouseX = mc.mouse.getX() * scaledW / (double) Math.max(1, mc.getWindow().getWidth());
        double mouseY = mc.mouse.getY() * scaledH / (double) Math.max(1, mc.getWindow().getHeight());

        if (inChat) {
            boolean mouseDown = GLFW.glfwGetMouseButton(GLFW.glfwGetCurrentContext(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;

            if (mouseDown && !wasMouseDown && mouseY < scaledH - 18) {
                for (int i = HudManager.getWidgets().size() - 1; i >= 0; i--) {
                    HudWidget w = HudManager.getWidgets().get(i);
                    if (w.isEnabled() && w.isHovered(mouseX, mouseY)) {
                        if (w.handleClick(mouseX, mouseY)) {
                            interactingWidget = w;
                        } else {
                            draggingWidget = w;
                            dragOffsetX = (int) mouseX - w.getX();
                            dragOffsetY = (int) mouseY - w.getY();
                        }
                        break;
                    }
                }
            }

            if (mouseDown && interactingWidget != null) {
                interactingWidget.handleDrag(mouseX, mouseY);
            }

            if (mouseDown && draggingWidget != null) {
                int newX = Math.max(2, Math.min(scaledW - draggingWidget.getWidth() - 2, (int) mouseX - dragOffsetX));
                int newY = Math.max(2, Math.min(scaledH - draggingWidget.getHeight() - 20, (int) mouseY - dragOffsetY));
                draggingWidget.setPosition(newX, newY);
            }

            if (!mouseDown && wasMouseDown) {
                if (interactingWidget != null) {
                    interactingWidget.handleRelease();
                    interactingWidget = null;
                }
                if (draggingWidget != null) {
                    draggingWidget = null;
                    ConfigManager.save();
                }
            }

            wasMouseDown = mouseDown;
        } else {
            if (interactingWidget != null) {
                interactingWidget.handleRelease();
                interactingWidget = null;
            }
            if (draggingWidget != null) {
                draggingWidget = null;
                ConfigManager.save();
            }
            wasMouseDown = false;
        }

        for (HudWidget widget : HudManager.getWidgets()) {
            if (!widget.isEnabled()) continue;
            widget.render(context, theme);

            if (inChat) {
                boolean active = widget == draggingWidget || widget == interactingWidget || widget.isHovered(mouseX, mouseY);
                int outlineColor = active ? theme.accent : Render2DUtil.withAlpha(theme.accent, 110);
                Render2DUtil.drawRoundedOutline(
                        context,
                        widget.getX() - 2,
                        widget.getY() - 2,
                        widget.getWidth() + 4,
                        widget.getHeight() + 4,
                        6,
                        outlineColor
                );
            }
        }

        renderGpsArrow(context, mc, scaledW, scaledH, theme);

        if (inChat) {
            String hint = "Чат: двигайте HUD, кликайте по плееру";
            float hw = FontUtil.getWidth(hint, 0.8f);
            FontUtil.draw(context, hint, (scaledW - hw) / 2f, 6, Render2DUtil.withAlpha(theme.accent, 210), 0.8f);
        }
    }

    private static void renderGpsArrow(DrawContext context, MinecraftClient mc, int scaledW, int scaledH, ThemeManager.Theme theme) {
        if (!ModuleManager.isEnabled("GPS") || !GpsManager.hasTarget()) return;

        double dx = GpsManager.getTargetX() - mc.player.getX();
        double dz = GpsManager.getTargetZ() - mc.player.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);

        if (dist < 4.0 && GpsManager.shouldAutoStop()) {
            GpsManager.clear();
            VisualModule gps = ModuleManager.get("GPS");
            if (gps != null) gps.setEnabled(false);
            ConfigManager.save();
            mc.inGameHud.getChatHud().addMessage(Text.literal("§d[AlphaVisuals] §fВы прибыли к точке GPS!"));
            return;
        }

        double yawRad = Math.toRadians(mc.player.getYaw());
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        double forwardDot = dx * fx + dz * fz;
        double rightDot = dx * (-fz) + dz * fx;
        float relRad = (float) Math.atan2(rightDot, forwardDot);

        float scX = scaledW / 2.0f;
        float scY = scaledH / 2.0f;
        float radius = 48.0f;
        float ax = scX + (float) Math.sin(relRad) * radius;
        float ay = scY - (float) Math.cos(relRad) * radius;

        Matrix3x2fStack mats = context.getMatrices();
        mats.pushMatrix();
        mats.translate(ax, ay);
        mats.rotate(relRad);

        // Розовая чёткая стрелочка вверх
        context.fill(-1, -7, 1, 5, theme.accent);
        context.fill(-3, -5, -1, -2, theme.accent);
        context.fill(1, -5, 3, -2, theme.accent);
        context.fill(-5, -3, -3, 0, theme.accent);
        context.fill(3, -3, 5, 0, theme.accent);
        context.fill(-1, -6, 1, -3, 0xFFFFFFFF);
        mats.popMatrix();

        String distStr = Math.round(dist) + " м";
        float dw = FontUtil.getWidth(distStr, 0.78f);
        FontUtil.drawAnimated(context, "gps_dist", distStr, ax - dw / 2f, ay + 10, 0xFFFFFFFF, 0.78f);
    }
}