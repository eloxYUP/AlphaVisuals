package ru.alphavisuals.hud;

import net.minecraft.client.gui.DrawContext;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.theme.ThemeManager;

public abstract class HudWidget {
    private final String moduleName;
    private int x;
    private int y;
    protected int width = 80;
    protected int height = 20;

    protected HudWidget(String moduleName, int defaultX, int defaultY) {
        this.moduleName = moduleName;
        this.x = defaultX;
        this.y = defaultY;
    }

    public String getModuleName() {
        return moduleName;
    }

    public boolean isEnabled() {
        return ModuleManager.isEnabled(moduleName);
    }

    public int getX() { return x; }
    public int getY() { return y; }
    public int getWidth() { return width; }
    public int getHeight() { return height; }

    public void setPosition(int x, int y) {
        this.x = Math.max(2, x);
        this.y = Math.max(2, y);
    }

    public boolean isHovered(double mouseX, double mouseY) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    // Для интерактивных элементов внутри виджета (кнопки, перемотка)
    public boolean handleClick(double mouseX, double mouseY) {
        return false;
    }

    public boolean handleDrag(double mouseX, double mouseY) {
        return false;
    }

    public void handleRelease() {
    }

    public abstract void render(DrawContext context, ThemeManager.Theme theme);
}