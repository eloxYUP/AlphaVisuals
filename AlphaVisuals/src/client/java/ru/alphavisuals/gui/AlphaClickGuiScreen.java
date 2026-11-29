package ru.alphavisuals.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.KeyInput;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import ru.alphavisuals.config.ConfigManager;
import ru.alphavisuals.core.Category;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.VisualModule;
import ru.alphavisuals.render.AnimationUtil;
import ru.alphavisuals.render.FontUtil;
import ru.alphavisuals.render.Render2DUtil;
import ru.alphavisuals.theme.ThemeManager;

import java.awt.Color;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class AlphaClickGuiScreen extends Screen {
    private static final int GUI_WIDTH = 410;
    private static final int GUI_HEIGHT = 248;
    private static final int CARD_HEIGHT = 34;
    private static final int CARD_GAP = 6;

    private Category selectedCategory = Category.VISUALS;
    private Category prevCategory = null;
    private float tabSlideAnim = 1.0f;
    private int tabSlideDir = 1;
    private float tabIndicatorX = -1.0f;

    private float scrollY = 0;
    private float prevScrollY = 0;
    private long lastRenderMs = System.currentTimeMillis();

    private VisualModule openedSettingsModule = null;
    private VisualModule lastRenderedSettingsModule = null;
    private float settingsAnim = 0.0f;
    private float settingsScrollY = 0.0f;

    private VisualModule bindingModule = null;
    private Setting.KeySetting bindingKeySetting = null;
    private Setting.ItemSetting pickingItemSetting = null;

    private Setting.SliderSetting draggingSlider = null;
    private Setting.ColorSetting draggingColor = null;
    private int barStartX, barTotalW;
    private boolean draggingScrollbar = false;
    private int scrollbarDragOffset = 0;

    public AlphaClickGuiScreen() {
        super(Text.literal("AlphaVisuals"));
    }

    private int getGuiX() { return (this.width - GUI_WIDTH) / 2; }
    private int getGuiY() { return (this.height - GUI_HEIGHT) / 2; }

    private int getModulesTotalHeight() {
        int count = ModuleManager.getByCategory(selectedCategory).size();
        int rows = (count + 1) / 2;
        if (rows <= 0) return 0;
        return rows * (CARD_HEIGHT + CARD_GAP) - CARD_GAP;
    }

    private List<Item> getPickerItems() {
        Set<Item> unique = new LinkedHashSet<>();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null) {
            for (int i = 0; i < 36; i++) {
                ItemStack st = mc.player.getInventory().getStack(i);
                if (!st.isEmpty()) unique.add(st.getItem());
            }
            if (!mc.player.getOffHandStack().isEmpty()) {
                unique.add(mc.player.getOffHandStack().getItem());
            }
        }
        unique.add(Items.TOTEM_OF_UNDYING);
        unique.add(Items.SHIELD);
        unique.add(Items.GOLDEN_APPLE);
        unique.add(Items.ENCHANTED_GOLDEN_APPLE);
        unique.add(Items.ENDER_PEARL);
        unique.add(Items.CHORUS_FRUIT);
        unique.add(Items.GOLDEN_CARROT);
        unique.add(Items.FIREWORK_ROCKET);
        return new ArrayList<>(unique);
    }

    private int getSettingsTotalHeight(VisualModule mod) {
        if (mod == null) return 0;
        int h = 28;
        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.ColorSetting) {
                h += 52;
            } else if (s instanceof Setting.ModeSetting md) {
                int dropH = Math.round(md.openAnim * (md.getModes().size() * 16 + 4));
                h += 24 + (dropH > 0 ? dropH + 2 : 0);
            } else if (s instanceof Setting.SliderSetting) {
                h += 27;
            } else if (s instanceof Setting.ItemSetting it) {
                h += 24;
                if (pickingItemSetting == it) {
                    int rows = (getPickerItems().size() + 8) / 9;
                    h += rows * 18 + 10;
                }
            } else {
                h += 24;
            }
        }
        return h;
    }

    private int getModeBtnWidth(Setting.ModeSetting md) {
        int maxW = 0;
        for (String m : md.getModes()) {
            maxW = Math.max(maxW, (int) FontUtil.getWidth(m, 0.78f));
        }
        return Math.max(84, maxW + 24);
    }

    private float getMaxScroll() {
        int contentH = GUI_HEIGHT - 62;
        if (openedSettingsModule != null) {
            int viewportH = contentH - 28;
            return Math.max(0.0f, getSettingsTotalHeight(openedSettingsModule) - viewportH);
        }
        return Math.max(0.0f, getModulesTotalHeight() - contentH);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, 0x66090508);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        super.render(context, mouseX, mouseY, deltaTicks);

        long now = System.currentTimeMillis();
        float dt = Math.min(0.05f, Math.max(0.001f, (now - lastRenderMs) / 1000.0f));
        lastRenderMs = now;
        float smooth = 1.0f - (float) Math.exp(-16.0 * dt);

        ThemeManager.Theme theme = ThemeManager.getCurrent();
        int guiX = getGuiX();
        int guiY = getGuiY();

        if (openedSettingsModule != null) {
            lastRenderedSettingsModule = openedSettingsModule;
            settingsAnim = AnimationUtil.lerp(settingsAnim, 1.0f, smooth);
        } else {
            settingsAnim = AnimationUtil.lerp(settingsAnim, 0.0f, smooth);
            if (settingsAnim < 0.02f) {
                settingsAnim = 0.0f;
                lastRenderedSettingsModule = null;
            }
        }

        if (lastRenderedSettingsModule != null) {
            for (Setting s : lastRenderedSettingsModule.getSettings()) {
                if (s instanceof Setting.ModeSetting md) {
                    md.openAnim = AnimationUtil.lerp(md.openAnim, md.open ? 1.0f : 0.0f, smooth);
                    if (!md.open && md.openAnim < 0.02f) md.openAnim = 0.0f;
                }
            }
        }

        // Анимация перелистывания вкладок (линейная фаза 0 -> 1 за ~230мс)
        if (tabSlideAnim < 1.0f) {
            tabSlideAnim = Math.min(1.0f, tabSlideAnim + dt * 4.4f);
            if (tabSlideAnim >= 1.0f) {
                prevCategory = null;
            }
        }

        float maxScroll = getMaxScroll();
        if (openedSettingsModule != null) {
            if (settingsScrollY > maxScroll) settingsScrollY = maxScroll;
            if (settingsScrollY < 0) settingsScrollY = 0;
        } else {
            if (scrollY > maxScroll) scrollY = maxScroll;
            if (scrollY < 0) scrollY = 0;
        }

        Render2DUtil.drawRoundedPanel(context, guiX, guiY, GUI_WIDTH, GUI_HEIGHT, 8, theme.background, theme.border);

        FontUtil.draw(context, "AlphaVisuals", guiX + 12, guiY + 9, theme.accent, 1.0f);
        boolean waitingKey = (bindingModule != null || bindingKeySetting != null);
        String hint = waitingKey ? "Нажмите клавишу (Esc — сброс)" : "ПКМ — настройки  •  СКМ — бинд";
        float hintW = FontUtil.getWidth(hint, 0.68f);
        FontUtil.draw(context, hint, guiX + GUI_WIDTH - hintW - 12, guiY + 10,
                waitingKey ? theme.accent : 0xFF9A7B90, 0.68f);

        // Верхняя панель вкладок с плавно скользящим индикатором
        Category[] cats = Category.values();
        int tabAreaX = guiX + 10;
        int tabAreaY = guiY + 26;
        int tabAreaW = GUI_WIDTH - 20;
        int tabH = 20;
        int tabGap = 4;
        int tabW = (tabAreaW - tabGap * (cats.length - 1)) / cats.length;

        Render2DUtil.drawRoundedRect(context, tabAreaX - 1, tabAreaY - 1, tabAreaW + 2, tabH + 2, 5, 0x55090508);

        float targetTabX = tabAreaX + selectedCategory.ordinal() * (tabW + tabGap);
        if (tabIndicatorX < 0) {
            tabIndicatorX = targetTabX;
        } else {
            tabIndicatorX = AnimationUtil.lerp(tabIndicatorX, targetTabX, smooth);
        }

        // Скользящая розовая плашка и полоска под активной вкладкой
        int indX = Math.round(tabIndicatorX);
        Render2DUtil.drawRoundedRect(context, indX, tabAreaY, tabW, tabH, 4, Render2DUtil.withAlpha(theme.accent, 52));
        Render2DUtil.drawRoundedRect(context, indX + 8, tabAreaY + tabH - 2, tabW - 16, 2, 1, theme.accent);

        for (int i = 0; i < cats.length; i++) {
            Category cat = cats[i];
            int tx = tabAreaX + i * (tabW + tabGap);
            boolean active = (cat == selectedCategory);
            boolean hovered = Render2DUtil.isHovered(mouseX, mouseY, tx, tabAreaY, tabW, tabH);

            if (!active && hovered) {
                Render2DUtil.drawRoundedRect(context, tx, tabAreaY, tabW, tabH, 4, 0x22FFFFFF);
            }

            int textColor = active ? 0xFFFFFFFF : (hovered ? 0xFFF3DCEB : 0xFFB090A6);
            float tw = FontUtil.getWidth(cat.getTitle(), 0.82f);
            float th = FontUtil.getHeight(0.82f);
            FontUtil.draw(context, cat.getTitle(), tx + (tabW - tw) / 2f, tabAreaY + (tabH - th) / 2f, textColor, 0.82f);
        }

        context.fill(guiX + 10, guiY + 50, guiX + GUI_WIDTH - 10, guiY + 51, theme.border);

        int contentX = guiX + 10;
        int contentY = guiY + 54;
        int contentW = GUI_WIDTH - 26;
        int contentH = GUI_HEIGHT - 62;

        context.enableScissor(contentX - 1, contentY, contentX + contentW + 1, contentY + contentH);

        // Плавный горизонтальный свайп вкладок + уход в настройки
        if (settingsAnim < 0.98f) {
            float settingsFade = 1.0f - settingsAnim;
            int settingsShiftX = -Math.round(settingsAnim * 24.0f);

            float easedSlide = 1.0f - (float) Math.pow(1.0f - tabSlideAnim, 3.0);
            int slideSpan = Math.round(contentW * 0.55f);

            // Уезжающая старая вкладка
            if (prevCategory != null && tabSlideAnim < 0.99f) {
                int outX = contentX + settingsShiftX - Math.round(tabSlideDir * easedSlide * slideSpan);
                float outAlpha = (1.0f - easedSlide) * settingsFade;
                renderModulesGrid(context, prevCategory, mouseX, mouseY, outX, contentY - (int) prevScrollY, contentW, theme, outAlpha, smooth);
            }

            // Въезжающая текущая вкладка
            int inX = contentX + settingsShiftX + Math.round(tabSlideDir * (1.0f - easedSlide) * slideSpan);
            float inAlpha = easedSlide * settingsFade;
            renderModulesGrid(context, selectedCategory, mouseX, mouseY, inX, contentY - (int) scrollY, contentW, theme, inAlpha, smooth);
        }

        if (lastRenderedSettingsModule != null && settingsAnim > 0.01f) {
            float sEased = 1.0f - (float) Math.pow(1.0f - settingsAnim, 3.0);
            int panelOffsetX = Math.round((1.0f - sEased) * 38.0f);
            renderSettingsPanel(context, mouseX, mouseY, lastRenderedSettingsModule,
                    contentX + panelOffsetX, contentY, contentW, contentH, theme, sEased, smooth);
        }

        context.disableScissor();

        if (maxScroll > 0) {
            int barX = guiX + GUI_WIDTH - 10;
            int barTop = (openedSettingsModule != null) ? contentY + 28 : contentY;
            int barH = (openedSettingsModule != null) ? contentH - 32 : contentH;
            int totalH = (openedSettingsModule != null)
                    ? getSettingsTotalHeight(openedSettingsModule)
                    : getModulesTotalHeight();
            float curScroll = (openedSettingsModule != null) ? settingsScrollY : scrollY;

            int thumbH = Math.max(20, Math.round(barH * (barH / (float) Math.max(1, totalH))));
            int thumbY = barTop + Math.round((barH - thumbH) * (curScroll / maxScroll));

            Render2DUtil.drawRoundedRect(context, barX, barTop, 4, barH, 2, 0x6633202F);
            boolean barHovered = Render2DUtil.isHovered(mouseX, mouseY, barX - 3, thumbY, 10, thumbH);
            int thumbCol = (draggingScrollbar || barHovered) ? theme.accent : Render2DUtil.withAlpha(theme.accent, 185);
            Render2DUtil.drawRoundedRect(context, barX, thumbY, 4, thumbH, 2, thumbCol);
        }
    }

    private void renderModulesGrid(DrawContext context, Category category, int mouseX, int mouseY,
                                   int x, int startY, int w, ThemeManager.Theme theme, float alphaMul, float smooth) {
        if (alphaMul <= 0.02f) return;

        List<VisualModule> modules = ModuleManager.getByCategory(category);
        int colW = (w - CARD_GAP) / 2;
        int a220 = Math.round(220 * alphaMul);
        int a255 = Math.round(255 * alphaMul);

        for (int i = 0; i < modules.size(); i++) {
            VisualModule mod = modules.get(i);
            mod.toggleAnim = AnimationUtil.lerp(mod.toggleAnim, mod.isEnabled() ? 1.0f : 0.0f, smooth);

            int col = i % 2;
            int row = i / 2;
            int cx = x + col * (colW + CARD_GAP);
            int cy = startY + row * (CARD_HEIGHT + CARD_GAP);

            boolean hovered = (category == selectedCategory) && Render2DUtil.isHovered(mouseX, mouseY, cx, cy, colW, CARD_HEIGHT);
            int border = mod.isEnabled() ? theme.accent : (hovered ? 0xFF7A446E : theme.border);
            Render2DUtil.drawRoundedPanel(context, cx, cy, colW, CARD_HEIGHT, 5,
                    Render2DUtil.withAlpha(theme.card, a220),
                    Render2DUtil.withAlpha(border, a255));

            FontUtil.draw(context, mod.getName(), cx + 8, cy + 5, Render2DUtil.withAlpha(0xFFFFFFFF, a255), 0.84f);

            String desc = trimToWidth(mod.getDescription(), colW - 38, 0.65f);
            FontUtil.draw(context, desc, cx + 8, cy + 19, Render2DUtil.withAlpha(0xFFB090A6, a255), 0.65f);

            if (bindingModule == mod || mod.getKeyCode() != GLFW.GLFW_KEY_UNKNOWN) {
                String bTxt = bindingModule == mod ? "[...]" : "[" + mod.getKeyName() + "]";
                float bw = FontUtil.getWidth(bTxt, 0.6f);
                FontUtil.draw(context, bTxt, cx + colW - bw - 31, cy + 6,
                        Render2DUtil.withAlpha(theme.accent, a255), 0.6f);
            }

            int swX = cx + colW - 27;
            int swY = cy + 12;
            int swBg = mod.isEnabled() ? theme.accent : 0xFF33202F;
            Render2DUtil.drawRoundedRect(context, swX, swY, 20, 10, 5, Render2DUtil.withAlpha(swBg, a255));
            int knobX = swX + 2 + Math.round(mod.toggleAnim * 10.0f);
            Render2DUtil.drawRoundedRect(context, knobX, swY + 2, 6, 6, 3, Render2DUtil.withAlpha(0xFFFFFFFF, a255));
        }
    }

    private void renderSettingsPanel(DrawContext context, int mouseX, int mouseY, VisualModule mod,
                                     int x, int y, int w, int h, ThemeManager.Theme theme, float alpha, float smooth) {
        int aBg = Math.round(235 * alpha);
        int aTxt = Math.round(255 * alpha);
        Render2DUtil.drawRoundedPanel(context, x, y, w, h, 6,
                Render2DUtil.withAlpha(theme.card, aBg),
                Render2DUtil.withAlpha(theme.border, aTxt));

        boolean backHover = Render2DUtil.isHovered(mouseX, mouseY, x + 6, y + 4, 54, 17);
        Render2DUtil.drawRoundedRect(context, x + 6, y + 4, 54, 17, 4,
                Render2DUtil.withAlpha(backHover ? theme.accent : 0xFF2B1A28, Math.round(180 * alpha)));
        Render2DUtil.drawBackArrow(context, x + 10, y + 9, Render2DUtil.withAlpha(0xFFFFFFFF, aTxt));
        FontUtil.draw(context, "Назад", x + 21, y + 8, Render2DUtil.withAlpha(0xFFFFFFFF, aTxt), 0.74f);

        FontUtil.draw(context, mod.getName(), x + 68, y + 8, Render2DUtil.withAlpha(theme.accent, aTxt), 0.92f);

        mod.toggleAnim = AnimationUtil.lerp(mod.toggleAnim, mod.isEnabled() ? 1.0f : 0.0f, smooth);
        int swX = x + w - 30;
        int swY = y + 7;
        Render2DUtil.drawRoundedRect(context, swX, swY, 22, 11, 5, Render2DUtil.withAlpha(mod.isEnabled() ? theme.accent : 0xFF33202F, aTxt));
        Render2DUtil.drawRoundedRect(context, swX + 2 + Math.round(mod.toggleAnim * 11.0f), swY + 2, 7, 7, 3, Render2DUtil.withAlpha(0xFFFFFFFF, aTxt));

        context.fill(x + 6, y + 24, x + w - 6, y + 25, Render2DUtil.withAlpha(theme.border, aTxt));

        context.enableScissor(x + 2, y + 26, x + w - 2, y + h - 2);
        int sy = y + 29 - (int) settingsScrollY;

        FontUtil.draw(context, "Клавиша (Bind)", x + 10, sy + 4, Render2DUtil.withAlpha(0xFFF3DCEB, aTxt), 0.8f);
        String bindLabel = (bindingModule == mod) ? "Нажмите клавишу..." : mod.getKeyName();
        int bindW = Math.max(50, (int) FontUtil.getWidth(bindLabel, 0.76f) + 14);
        Render2DUtil.drawRoundedPanel(context, x + w - bindW - 10, sy + 1, bindW, 16, 4,
                Render2DUtil.withAlpha(bindingModule == mod ? theme.accent : 0xFF2B1A28, aTxt),
                Render2DUtil.withAlpha(theme.border, aTxt));
        FontUtil.draw(context, bindLabel, x + w - bindW - 3, sy + 4, Render2DUtil.withAlpha(0xFFFFFFFF, aTxt), 0.76f);
        sy += 24;

        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.BoolSetting b) {
                FontUtil.draw(context, s.getName(), x + 10, sy + 4, Render2DUtil.withAlpha(0xFFF3DCEB, aTxt), 0.8f);
                int boxX = x + w - 23;
                Render2DUtil.drawRoundedPanel(context, boxX, sy + 2, 13, 13, 4,
                        Render2DUtil.withAlpha(b.get() ? theme.accent : 0xFF281925, aTxt),
                        Render2DUtil.withAlpha(theme.border, aTxt));
                sy += 24;
            } else if (s instanceof Setting.KeySetting ks) {
                FontUtil.draw(context, s.getName(), x + 10, sy + 4, Render2DUtil.withAlpha(0xFFF3DCEB, aTxt), 0.8f);
                String kLabel = (bindingKeySetting == ks) ? "Нажмите клавишу..." : ks.getKeyName();
                int kw = Math.max(50, (int) FontUtil.getWidth(kLabel, 0.76f) + 14);
                Render2DUtil.drawRoundedPanel(context, x + w - kw - 10, sy + 1, kw, 16, 4,
                        Render2DUtil.withAlpha(bindingKeySetting == ks ? theme.accent : 0xFF2B1A28, aTxt),
                        Render2DUtil.withAlpha(theme.accent, Math.round(140 * alpha)));
                FontUtil.draw(context, kLabel, x + w - kw - 3, sy + 4, Render2DUtil.withAlpha(0xFFFFFFFF, aTxt), 0.76f);
                sy += 24;
            } else if (s instanceof Setting.ItemSetting it) {
                FontUtil.draw(context, s.getName(), x + 10, sy + 5, Render2DUtil.withAlpha(0xFFF3DCEB, aTxt), 0.8f);

                ItemStack preview = new ItemStack(it.getItem());
                String itemName = trimToWidth(preview.getName().getString(), 100, 0.76f);
                int btnW = Math.max(88, (int) FontUtil.getWidth(itemName, 0.76f) + 30);
                int btnX = x + w - btnW - 10;
                int btnY = sy + 1;
                boolean isOpen = (pickingItemSetting == it);

                Render2DUtil.drawRoundedPanel(context, btnX, btnY, btnW, 18, 4,
                        Render2DUtil.withAlpha(isOpen ? 0xFF351F31 : 0xFF2B1A28, aTxt),
                        Render2DUtil.withAlpha(isOpen ? theme.accent : theme.border, aTxt));
                if (alpha > 0.4f && !preview.isEmpty()) {
                    context.drawItem(preview, btnX + 3, btnY + 1);
                }
                FontUtil.draw(context, itemName, btnX + 22, btnY + 5, Render2DUtil.withAlpha(theme.accent, aTxt), 0.76f);
                sy += 22;

                if (isOpen) {
                    List<Item> items = getPickerItems();
                    int cols = 9;
                    int rows = (items.size() + cols - 1) / cols;
                    int gridW = cols * 18 + 8;
                    int gridH = rows * 18 + 8;
                    int gx = x + w - gridW - 10;

                    Render2DUtil.drawRoundedPanel(context, gx, sy, gridW, gridH, 5,
                            Render2DUtil.withAlpha(0xFF191018, aTxt),
                            Render2DUtil.withAlpha(theme.accent, aTxt));

                    for (int idx = 0; idx < items.size(); idx++) {
                        int c = idx % cols;
                        int r = idx / cols;
                        int ix = gx + 4 + c * 18;
                        int iy = sy + 4 + r * 18;
                        Item candidate = items.get(idx);
                        boolean hov = Render2DUtil.isHovered(mouseX, mouseY, ix, iy, 17, 17);
                        boolean sel = candidate == it.getItem();

                        if (sel || hov) {
                            Render2DUtil.drawRoundedRect(context, ix, iy, 17, 17, 3,
                                    Render2DUtil.withAlpha(sel ? theme.accent : 0xFFFFFFFF, sel ? 95 : 40));
                        }
                        if (alpha > 0.4f) {
                            context.drawItem(new ItemStack(candidate), ix, iy);
                        }
                    }
                    sy += gridH + 4;
                } else {
                    sy += 2;
                }
            } else if (s instanceof Setting.ModeSetting md) {
                FontUtil.draw(context, s.getName(), x + 10, sy + 4, Render2DUtil.withAlpha(0xFFF3DCEB, aTxt), 0.8f);

                String val = md.get();
                int btnW = getModeBtnWidth(md);
                int btnX = x + w - btnW - 10;
                int btnY = sy + 1;
                boolean btnHover = Render2DUtil.isHovered(mouseX, mouseY, btnX, btnY, btnW, 16);

                Render2DUtil.drawRoundedPanel(context, btnX, btnY, btnW, 16, 4,
                        Render2DUtil.withAlpha(md.open || btnHover ? 0xFF351F31 : 0xFF2B1A28, aTxt),
                        Render2DUtil.withAlpha(md.open ? theme.accent : theme.border, aTxt));
                FontUtil.draw(context, val, btnX + 7, btnY + 4, Render2DUtil.withAlpha(theme.accent, aTxt), 0.78f);
                Render2DUtil.drawChevron(context, btnX + btnW - 13, btnY + 6, md.open, Render2DUtil.withAlpha(0xFFF3DCEB, aTxt));

                sy += 19;

                if (md.openAnim > 0.01f) {
                    int fullDropH = md.getModes().size() * 16 + 4;
                    int curDropH = Math.round(fullDropH * md.openAnim);

                    int dropX = btnX;
                    int dropW = btnW;
                    Render2DUtil.drawRoundedPanel(context, dropX, sy, dropW, curDropH, 4,
                            Render2DUtil.withAlpha(0xFF1A1019, Math.round(245 * alpha * md.openAnim)),
                            Render2DUtil.withAlpha(theme.border, Math.round(255 * alpha * md.openAnim)));

                    context.enableScissor(dropX, sy + 1, dropX + dropW, sy + curDropH - 1);
                    int optY = sy + 2;
                    for (String modeName : md.getModes()) {
                        boolean isSel = modeName.equals(md.get());
                        boolean optHover = Render2DUtil.isHovered(mouseX, mouseY, dropX + 2, optY, dropW - 4, 15);
                        if (isSel) {
                            Render2DUtil.drawRoundedRect(context, dropX + 3, optY + 1, dropW - 6, 14, 3,
                                    Render2DUtil.withAlpha(theme.accent, Math.round(55 * alpha * md.openAnim)));
                        } else if (optHover) {
                            Render2DUtil.drawRoundedRect(context, dropX + 3, optY + 1, dropW - 6, 14, 3,
                                    Render2DUtil.withAlpha(0xFFFFFFFF, Math.round(25 * alpha * md.openAnim)));
                        }
                        int tc = isSel ? theme.accent : (optHover ? 0xFFFFFFFF : 0xFFD5B8CC);
                        FontUtil.draw(context, modeName, dropX + 7, optY + 3,
                                Render2DUtil.withAlpha(tc, Math.round(255 * alpha * md.openAnim)), 0.76f);
                        optY += 16;
                    }
                    context.disableScissor();

                    sy += curDropH + 5;
                } else {
                    sy += 5;
                }
            } else if (s instanceof Setting.SliderSetting sl) {
                FontUtil.draw(context, s.getName() + ": ", x + 10, sy, Render2DUtil.withAlpha(0xFFF3DCEB, aTxt), 0.78f);
                float labelW = FontUtil.getWidth(s.getName() + ": ", 0.78f);
                String valStr = String.format("%.2f", sl.get());
                FontUtil.drawAnimated(context, "sl_" + mod.getName() + "_" + s.getName(), valStr,
                        x + 10 + labelW, sy, Render2DUtil.withAlpha(theme.accent, aTxt), 0.78f);

                int barX = x + 10;
                int barY = sy + 13;
                int barW = w - 20;
                double pct = (sl.get() - sl.getMin()) / (sl.getMax() - sl.getMin());
                int fillW = Math.max(4, (int) (barW * pct));
                Render2DUtil.drawRoundedRect(context, barX, barY, barW, 4, 2, Render2DUtil.withAlpha(0xFF33202F, aTxt));
                Render2DUtil.drawRoundedRect(context, barX, barY, fillW, 4, 2, Render2DUtil.withAlpha(theme.accent, aTxt));
                Render2DUtil.drawRoundedRect(context, barX + fillW - 4, barY - 2, 8, 8, 4, Render2DUtil.withAlpha(0xFFFFFFFF, aTxt));
                sy += 27;
            } else if (s instanceof Setting.ColorSetting col) {
                FontUtil.draw(context, s.getName(), x + 10, sy + 1, Render2DUtil.withAlpha(0xFFF3DCEB, aTxt), 0.8f);

                int rbW = 50;
                int rbX = x + w - rbW - 10;
                Render2DUtil.drawRoundedPanel(context, rbX, sy, rbW, 14, 4,
                        Render2DUtil.withAlpha(col.isRainbow() ? theme.accent : 0xFF2B1A28, aTxt),
                        Render2DUtil.withAlpha(theme.border, aTxt));
                FontUtil.draw(context, "Rainbow", rbX + 7, sy + 3, Render2DUtil.withAlpha(0xFFFFFFFF, aTxt), 0.7f);

                int px = x + 10;
                int py = sy + 18;
                int liveCol = col.getColor(System.currentTimeMillis());
                for (int preset : Setting.ColorSetting.PRESETS) {
                    boolean activePreset = !col.isRainbow() && (col.getRawArgb() & 0xFFFFFF) == (preset & 0xFFFFFF);
                    if (activePreset) {
                        Render2DUtil.drawRoundedRect(context, px - 2, py - 2, 15, 15, 7, Render2DUtil.withAlpha(0xFFFFFFFF, aTxt));
                    }
                    Render2DUtil.drawRoundedRect(context, px, py, 11, 11, 5, Render2DUtil.withAlpha(preset, aTxt));
                    px += 16;
                }

                int hueX = x + 10;
                int hueY = sy + 35;
                int hueW = w - 20;
                int segments = 32;
                float segW = hueW / (float) segments;
                for (int i = 0; i < segments; i++) {
                    int rgb = Color.HSBtoRGB(i / (float) segments, 0.85f, 1.0f);
                    int sx0 = hueX + Math.round(i * segW);
                    int sx1 = hueX + Math.round((i + 1) * segW);
                    context.fill(sx0, hueY, sx1, hueY + 5, Render2DUtil.withAlpha(0xFF000000 | (rgb & 0xFFFFFF), aTxt));
                }
                context.drawStrokedRectangle(hueX, hueY, hueW, 5, Render2DUtil.withAlpha(theme.border, aTxt));

                int markerX = hueX + Math.round(col.getHue() * (hueW - 6));
                Render2DUtil.drawRoundedPanel(context, markerX, hueY - 2, 6, 9, 2,
                        Render2DUtil.withAlpha(liveCol, aTxt), Render2DUtil.withAlpha(0xFFFFFFFF, aTxt));

                sy += 52;
            }
        }
        context.disableScissor();
    }

    private void closeAllDropdowns(VisualModule mod) {
        if (mod == null) return;
        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.ModeSetting md) md.open = false;
        }
    }

    private String trimToWidth(String text, float maxW, float scale) {
        if (FontUtil.getWidth(text, scale) <= maxW) return text;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (FontUtil.getWidth(sb.toString() + text.charAt(i) + "...", scale) > maxW) break;
            sb.append(text.charAt(i));
        }
        return sb + "...";
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        double mouseX = click.x();
        double mouseY = click.y();
        int button = click.button();

        int guiX = getGuiX();
        int guiY = getGuiY();

        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            Category[] cats = Category.values();
            int tabAreaX = guiX + 10;
            int tabAreaY = guiY + 26;
            int tabAreaW = GUI_WIDTH - 20;
            int tabH = 20;
            int tabGap = 4;
            int tabW = (tabAreaW - tabGap * (cats.length - 1)) / cats.length;

            for (int i = 0; i < cats.length; i++) {
                int tx = tabAreaX + i * (tabW + tabGap);
                if (Render2DUtil.isHovered(mouseX, mouseY, tx, tabAreaY, tabW, tabH)) {
                    closeAllDropdowns(openedSettingsModule);
                    if (cats[i] != selectedCategory) {
                        prevCategory = selectedCategory;
                        prevScrollY = scrollY;
                        tabSlideDir = (cats[i].ordinal() > selectedCategory.ordinal()) ? 1 : -1;
                        tabSlideAnim = 0.0f;
                        selectedCategory = cats[i];
                        scrollY = 0;
                    }
                    openedSettingsModule = null;
                    bindingModule = null;
                    bindingKeySetting = null;
                    pickingItemSetting = null;
                    settingsScrollY = 0;
                    return true;
                }
            }
        }

        int contentX = guiX + 10;
        int contentY = guiY + 54;
        int contentW = GUI_WIDTH - 26;
        int contentH = GUI_HEIGHT - 62;

        float maxScroll = getMaxScroll();
        if (maxScroll > 0 && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            int barX = guiX + GUI_WIDTH - 10;
            int barTop = (openedSettingsModule != null) ? contentY + 28 : contentY;
            int barH = (openedSettingsModule != null) ? contentH - 32 : contentH;
            if (Render2DUtil.isHovered(mouseX, mouseY, barX - 4, barTop, 12, barH)) {
                int totalH = (openedSettingsModule != null)
                        ? getSettingsTotalHeight(openedSettingsModule)
                        : getModulesTotalHeight();
                float curScroll = (openedSettingsModule != null) ? settingsScrollY : scrollY;
                int thumbH = Math.max(20, Math.round(barH * (barH / (float) Math.max(1, totalH))));
                int thumbY = barTop + Math.round((barH - thumbH) * (curScroll / maxScroll));
                draggingScrollbar = true;
                scrollbarDragOffset = (mouseY >= thumbY && mouseY <= thumbY + thumbH) ? (int) mouseY - thumbY : thumbH / 2;
                updateScrollFromMouse(mouseY, barTop, barH, thumbH, maxScroll);
                return true;
            }
        }

        if (openedSettingsModule != null) {
            return handleSettingsClick(mouseX, mouseY, button, contentX, contentY, contentW, contentH);
        }

        if (!Render2DUtil.isHovered(mouseX, mouseY, contentX, contentY, contentW, contentH)) {
            return super.mouseClicked(click, doubled);
        }

        List<VisualModule> modules = ModuleManager.getByCategory(selectedCategory);
        int colW = (contentW - CARD_GAP) / 2;
        int startY = contentY - (int) scrollY;

        for (int i = 0; i < modules.size(); i++) {
            VisualModule mod = modules.get(i);
            int cx = contentX + (i % 2) * (colW + CARD_GAP);
            int cy = startY + (i / 2) * (CARD_HEIGHT + CARD_GAP);

            if (Render2DUtil.isHovered(mouseX, mouseY, cx, cy, colW, CARD_HEIGHT)) {
                if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
                    bindingModule = (bindingModule == mod) ? null : mod;
                    bindingKeySetting = null;
                    return true;
                }
                if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                    if (!mod.getSettings().isEmpty()) {
                        openedSettingsModule = mod;
                        settingsScrollY = 0;
                        bindingModule = null;
                        bindingKeySetting = null;
                        pickingItemSetting = null;
                    }
                    return true;
                }
                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    ModuleManager.toggle(mod);
                    return true;
                }
            }
        }

        return super.mouseClicked(click, doubled);
    }

    private boolean handleSettingsClick(double mouseX, double mouseY, int button, int x, int y, int w, int h) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                closeAllDropdowns(openedSettingsModule);
                openedSettingsModule = null;
                bindingModule = null;
                bindingKeySetting = null;
                pickingItemSetting = null;
                return true;
            }
            return false;
        }

        VisualModule mod = openedSettingsModule;

        if (Render2DUtil.isHovered(mouseX, mouseY, x + 6, y + 4, 54, 17)) {
            closeAllDropdowns(mod);
            openedSettingsModule = null;
            bindingModule = null;
            bindingKeySetting = null;
            pickingItemSetting = null;
            return true;
        }

        if (Render2DUtil.isHovered(mouseX, mouseY, x + w - 34, y + 5, 28, 16)) {
            ModuleManager.toggle(mod);
            return true;
        }

        if (!Render2DUtil.isHovered(mouseX, mouseY, x, y + 25, w, h - 25)) {
            return true;
        }

        int sy = y + 29 - (int) settingsScrollY;

        if (Render2DUtil.isHovered(mouseX, mouseY, x + 8, sy, w - 16, 20)) {
            bindingModule = (bindingModule == mod) ? null : mod;
            bindingKeySetting = null;
            return true;
        }
        sy += 24;

        for (Setting s : mod.getSettings()) {
            if (s instanceof Setting.BoolSetting b) {
                if (Render2DUtil.isHovered(mouseX, mouseY, x + 8, sy, w - 16, 20)) {
                    b.toggle();
                    return true;
                }
                sy += 24;
            } else if (s instanceof Setting.KeySetting ks) {
                if (Render2DUtil.isHovered(mouseX, mouseY, x + 8, sy, w - 16, 20)) {
                    bindingKeySetting = (bindingKeySetting == ks) ? null : ks;
                    bindingModule = null;
                    return true;
                }
                sy += 24;
            } else if (s instanceof Setting.ItemSetting it) {
                if (Render2DUtil.isHovered(mouseX, mouseY, x + 8, sy, w - 16, 20)) {
                    pickingItemSetting = (pickingItemSetting == it) ? null : it;
                    return true;
                }
                sy += 22;
                if (pickingItemSetting == it) {
                    List<Item> items = getPickerItems();
                    int cols = 9;
                    int rows = (items.size() + cols - 1) / cols;
                    int gridW = cols * 18 + 8;
                    int gridH = rows * 18 + 8;
                    int gx = x + w - gridW - 10;
                    if (Render2DUtil.isHovered(mouseX, mouseY, gx, sy, gridW, gridH)) {
                        for (int idx = 0; idx < items.size(); idx++) {
                            int ix = gx + 4 + (idx % cols) * 18;
                            int iy = sy + 4 + (idx / cols) * 18;
                            if (Render2DUtil.isHovered(mouseX, mouseY, ix, iy, 17, 17)) {
                                it.setItem(items.get(idx));
                                pickingItemSetting = null;
                                ConfigManager.save();
                                return true;
                            }
                        }
                    }
                    sy += gridH + 4;
                } else {
                    sy += 2;
                }
            } else if (s instanceof Setting.ModeSetting md) {
                int btnW = getModeBtnWidth(md);
                int btnX = x + w - btnW - 10;

                if (Render2DUtil.isHovered(mouseX, mouseY, btnX, sy, btnW, 18)) {
                    boolean nextState = !md.open;
                    closeAllDropdowns(mod);
                    md.open = nextState;
                    return true;
                }
                sy += 19;

                if (md.openAnim > 0.01f) {
                    int fullDropH = md.getModes().size() * 16 + 4;
                    int curDropH = Math.round(fullDropH * md.openAnim);

                    if (md.open && Render2DUtil.isHovered(mouseX, mouseY, btnX, sy, btnW, curDropH)) {
                        int optY = sy + 2;
                        for (String modeName : md.getModes()) {
                            if (Render2DUtil.isHovered(mouseX, mouseY, btnX, optY, btnW, 16)) {
                                md.set(modeName);
                                md.open = false;
                                return true;
                            }
                            optY += 16;
                        }
                    }
                    sy += curDropH + 5;
                } else {
                    sy += 5;
                }
            } else if (s instanceof Setting.SliderSetting sl) {
                if (Render2DUtil.isHovered(mouseX, mouseY, x + 8, sy, w - 16, 24)) {
                    draggingSlider = sl;
                    barStartX = x + 10;
                    barTotalW = w - 20;
                    updateSlider(mouseX);
                    return true;
                }
                sy += 27;
            } else if (s instanceof Setting.ColorSetting col) {
                if (Render2DUtil.isHovered(mouseX, mouseY, x + w - 60, sy, 50, 15)) {
                    col.setRainbow(!col.isRainbow());
                    return true;
                }
                int px = x + 10;
                int py = sy + 18;
                for (int preset : Setting.ColorSetting.PRESETS) {
                    if (Render2DUtil.isHovered(mouseX, mouseY, px - 2, py - 2, 15, 15)) {
                        col.setRainbow(false);
                        col.setArgb(preset);
                        return true;
                    }
                    px += 16;
                }
                int hueX = x + 10;
                int hueY = sy + 33;
                int hueW = w - 20;
                if (Render2DUtil.isHovered(mouseX, mouseY, hueX - 2, hueY, hueW + 4, 11)) {
                    draggingColor = col;
                    barStartX = hueX;
                    barTotalW = hueW;
                    updateColorHue(mouseX);
                    return true;
                }
                sy += 52;
            }
        }
        return true;
    }

    @Override
    public boolean mouseDragged(Click click, double offsetX, double offsetY) {
        if (draggingScrollbar) {
            float maxScroll = getMaxScroll();
            if (maxScroll > 0) {
                int contentY = getGuiY() + 54;
                int contentH = GUI_HEIGHT - 62;
                int barTop = (openedSettingsModule != null) ? contentY + 28 : contentY;
                int barH = (openedSettingsModule != null) ? contentH - 32 : contentH;
                int totalH = (openedSettingsModule != null)
                        ? getSettingsTotalHeight(openedSettingsModule)
                        : getModulesTotalHeight();
                int thumbH = Math.max(20, Math.round(barH * (barH / (float) Math.max(1, totalH))));
                updateScrollFromMouse(click.y(), barTop, barH, thumbH, maxScroll);
            }
            return true;
        }
        if (draggingSlider != null) {
            updateSlider(click.x());
            return true;
        }
        if (draggingColor != null) {
            updateColorHue(click.x());
            return true;
        }
        return super.mouseDragged(click, offsetX, offsetY);
    }

    @Override
    public boolean mouseReleased(Click click) {
        draggingScrollbar = false;
        draggingSlider = null;
        draggingColor = null;
        ConfigManager.save();
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (openedSettingsModule != null) {
            settingsScrollY = (float) Math.max(0.0, Math.min(getMaxScroll(), settingsScrollY - verticalAmount * 14.0));
        } else {
            scrollY = (float) Math.max(0.0, Math.min(getMaxScroll(), scrollY - verticalAmount * 14.0));
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (bindingKeySetting != null) {
            if (input.key() == GLFW.GLFW_KEY_ESCAPE || input.key() == GLFW.GLFW_KEY_DELETE) {
                bindingKeySetting.set(GLFW.GLFW_KEY_UNKNOWN);
            } else {
                bindingKeySetting.set(input.key());
            }
            bindingKeySetting = null;
            ConfigManager.save();
            return true;
        }

        if (bindingModule != null) {
            if (input.key() == GLFW.GLFW_KEY_ESCAPE || input.key() == GLFW.GLFW_KEY_DELETE) {
                bindingModule.setKeyCode(GLFW.GLFW_KEY_UNKNOWN);
            } else {
                bindingModule.setKeyCode(input.key());
            }
            bindingModule = null;
            ConfigManager.save();
            return true;
        }

        if (input.key() == GLFW.GLFW_KEY_ESCAPE) {
            if (openedSettingsModule != null) {
                closeAllDropdowns(openedSettingsModule);
                openedSettingsModule = null;
                pickingItemSetting = null;
                return true;
            }
            this.close();
            return true;
        }
        if (input.key() == GLFW.GLFW_KEY_RIGHT_SHIFT) {
            this.close();
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    public void removed() {
        closeAllDropdowns(openedSettingsModule);
        bindingModule = null;
        bindingKeySetting = null;
        pickingItemSetting = null;
        ConfigManager.save();
        super.removed();
    }

    private void updateScrollFromMouse(double mouseY, int barTop, int barH, int thumbH, float maxScroll) {
        double track = Math.max(1.0, barH - thumbH);
        double pos = Math.max(0.0, Math.min(track, (mouseY - scrollbarDragOffset) - barTop));
        float target = (float) ((pos / track) * maxScroll);
        if (openedSettingsModule != null) {
            settingsScrollY = target;
        } else {
            scrollY = target;
        }
    }

    private void updateSlider(double mouseX) {
        if (draggingSlider == null) return;
        double pct = Math.max(0.0, Math.min(1.0, (mouseX - barStartX) / (double) barTotalW));
        double val = draggingSlider.getMin() + pct * (draggingSlider.getMax() - draggingSlider.getMin());
        draggingSlider.set(val);
    }

    private void updateColorHue(double mouseX) {
        if (draggingColor == null) return;
        float hue = (float) Math.max(0.0, Math.min(1.0, (mouseX - barStartX) / (double) barTotalW));
        draggingColor.setHue(hue);
    }
}