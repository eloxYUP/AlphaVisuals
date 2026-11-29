package ru.alphavisuals.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.scoreboard.Team;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.world.GameMode;
import org.joml.Matrix3x2fStack;
import ru.alphavisuals.config.ConfigManager;
import ru.alphavisuals.core.ModuleManager;
import ru.alphavisuals.core.Setting;
import ru.alphavisuals.core.TargetManager;
import ru.alphavisuals.core.VisualModule;
import ru.alphavisuals.music.MusicManager;
import ru.alphavisuals.music.MusicTrack;
import ru.alphavisuals.render.AnimationUtil;
import ru.alphavisuals.render.FontUtil;
import ru.alphavisuals.render.Render2DUtil;
import ru.alphavisuals.theme.ThemeManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class HudManager {
    private static final List<HudWidget> WIDGETS = new ArrayList<>();
    private static final Map<Identifier, int[]> MOB_TEX_SIZE_CACHE = new HashMap<>();
    private static final String[] STAFF_KEYWORDS = {
            "admin", "moder", "helper", "curator", "owner", "staff",
            "dev", "gl.", "админ", "модер", "хелпер", "куратор", "стафф", "гл."
    };

    private static class ArmorSlotAnim {
        float anim = 0.0f;
        float posOffset = 0.0f;
        boolean posInit = false;
        ItemStack cachedStack = ItemStack.EMPTY;
    }

    private static class PotionRowAnim {
        Identifier icon;
        String name = "";
        String time = "";
        boolean expiring = false;
        boolean activeNow = false;
        float anim = 0.0f;
    }

    public static void init() {
        WIDGETS.clear();

        // 1. Watermark
        WIDGETS.add(new HudWidget("Watermark", 8, 8) {
            @Override
            public void render(DrawContext context, ThemeManager.Theme theme) {
                MinecraftClient mc = MinecraftClient.getInstance();
                VisualModule mod = ModuleManager.get("Watermark");
                float scale = 1.0f;
                boolean showFps = true;
                boolean showNick = true;

                if (mod != null) {
                    for (Setting s : mod.getSettings()) {
                        if (s instanceof Setting.SliderSetting sl && s.getName().equals("Масштаб")) scale = sl.getFloat();
                        if (s instanceof Setting.BoolSetting b && s.getName().equals("Показывать FPS")) showFps = b.get();
                        if (s instanceof Setting.BoolSetting b && s.getName().equals("Показывать ник")) showNick = b.get();
                    }
                }

                StringBuilder sb = new StringBuilder("AlphaVisuals");
                if (showNick && mc.player != null) {
                    sb.append("  •  ").append(mc.player.getName().getString());
                }
                if (showFps) {
                    sb.append("  •  ").append(mc.getCurrentFps()).append(" FPS");
                }

                String text = sb.toString();
                float fontScale = 0.9f * scale;
                this.width = (int) (FontUtil.getWidth(text, fontScale) + 22);
                this.height = (int) (20 * scale);

                Render2DUtil.drawRoundedPanel(context, getX(), getY(), width, height, 5, theme.background, theme.border);
                HudParticles.render(context, "watermark", getX(), getY(), width, height, 1.0f, theme);
                Render2DUtil.drawRoundedRect(context, getX() + 4, getY() + 4, 2, height - 8, 1, theme.accent);
                FontUtil.drawAnimated(context, "hud_watermark", text, getX() + 11,
                        getY() + (height - FontUtil.getHeight(fontScale)) / 2f, 0xFFFFFFFF, fontScale);
            }
        });

        // 2. Keystrokes
        WIDGETS.add(new HudWidget("Keystrokes", 8, 36) {
            @Override
            public void render(DrawContext context, ThemeManager.Theme theme) {
                MinecraftClient mc = MinecraftClient.getInstance();
                boolean showSpace = true;
                VisualModule mod = ModuleManager.get("Keystrokes");
                if (mod != null) {
                    for (Setting s : mod.getSettings()) {
                        if (s instanceof Setting.BoolSetting b) showSpace = b.get();
                    }
                }

                this.width = 64;
                this.height = showSpace ? 62 : 42;

                drawKey(context, "W", getX() + 22, getY(), 20, 20, mc.options.forwardKey.isPressed(), theme);
                drawKey(context, "A", getX(), getY() + 22, 20, 20, mc.options.leftKey.isPressed(), theme);
                drawKey(context, "S", getX() + 22, getY() + 22, 20, 20, mc.options.backKey.isPressed(), theme);
                drawKey(context, "D", getX() + 44, getY() + 22, 20, 20, mc.options.rightKey.isPressed(), theme);

                if (showSpace) {
                    drawKey(context, "SPACE", getX(), getY() + 44, 64, 16, mc.options.jumpKey.isPressed(), theme);
                }
            }

            private void drawKey(DrawContext context, String label, int kx, int ky, int kw, int kh, boolean pressed, ThemeManager.Theme theme) {
                int bg = pressed ? theme.accent : theme.background;
                int border = pressed ? theme.accent : theme.border;
                Render2DUtil.drawRoundedPanel(context, kx, ky, kw, kh, 4, bg, border);
                HudParticles.render(context, "key_" + label, kx, ky, kw, kh, 1.0f, theme);
                float tw = FontUtil.getWidth(label, 0.82f);
                float th = FontUtil.getHeight(0.82f);
                FontUtil.draw(context, label, kx + (kw - tw) / 2f, ky + (kh - th) / 2f, 0xFFFFFFFF, 0.82f);
            }
        });

        // 3. Coordinates
        WIDGETS.add(new HudWidget("Coordinates", 8, 108) {
            @Override
            public void render(DrawContext context, ThemeManager.Theme theme) {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc.player == null) return;

                boolean showDir = true;
                VisualModule mod = ModuleManager.get("Coordinates");
                if (mod != null) {
                    for (Setting s : mod.getSettings()) {
                        if (s instanceof Setting.BoolSetting b) showDir = b.get();
                    }
                }

                int px = (int) Math.floor(mc.player.getX());
                int py = (int) Math.floor(mc.player.getY());
                int pz = (int) Math.floor(mc.player.getZ());

                String text = "XYZ: " + px + ", " + py + ", " + pz;
                if (showDir) {
                    Direction dir = mc.player.getHorizontalFacing();
                    text += "  [" + dir.name().charAt(0) + "]";
                }

                this.width = (int) (FontUtil.getWidth(text, 0.88f) + 16);
                this.height = 19;

                Render2DUtil.drawRoundedPanel(context, getX(), getY(), width, height, 5, theme.background, theme.border);
                HudParticles.render(context, "coords", getX(), getY(), width, height, 1.0f, theme);
                FontUtil.drawAnimated(context, "hud_coords", text, getX() + 8, getY() + 5, 0xFFE5E7EB, 0.88f);
            }
        });

        // 4. Armor (по одной карточке с плавным появлением + частицы)
        WIDGETS.add(new HudWidget("Armor", 190, 8) {
            private final Map<EquipmentSlot, ArmorSlotAnim> slotAnims = new EnumMap<>(EquipmentSlot.class);
            private long lastTimeMs = System.currentTimeMillis();

            @Override
            public void render(DrawContext context, ThemeManager.Theme theme) {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc.player == null) return;

                long now = System.currentTimeMillis();
                float dt = Math.min(0.05f, Math.max(0.001f, (now - lastTimeMs) / 1000.0f));
                lastTimeMs = now;
                float smooth = 1.0f - (float) Math.exp(-12.0 * dt);

                boolean horizontal = true;
                boolean showHands = false;
                VisualModule mod = ModuleManager.get("Armor");
                if (mod != null) {
                    for (Setting s : mod.getSettings()) {
                        if (s instanceof Setting.ModeSetting m && s.getName().equals("Вид")) horizontal = m.get().equals("Горизонтально");
                        if (s instanceof Setting.BoolSetting b && s.getName().equals("Показывать руки")) showHands = b.get();
                    }
                }

                List<EquipmentSlot> slots = new ArrayList<>(List.of(
                        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
                ));
                if (showHands) {
                    slots.add(EquipmentSlot.MAINHAND);
                    slots.add(EquipmentSlot.OFFHAND);
                }

                List<EquipmentSlot> visibleSlots = new ArrayList<>();
                for (EquipmentSlot slot : slots) {
                    ArmorSlotAnim state = slotAnims.computeIfAbsent(slot, k -> new ArmorSlotAnim());
                    ItemStack cur = mc.player.getEquippedStack(slot);
                    boolean equipped = !cur.isEmpty();

                    if (equipped) state.cachedStack = cur.copy();
                    state.anim = AnimationUtil.lerp(state.anim, equipped ? 1.0f : 0.0f, smooth);
                    if (!equipped && state.anim < 0.03f) {
                        state.anim = 0.0f;
                        state.cachedStack = ItemStack.EMPTY;
                        state.posInit = false;
                    }
                    if (state.anim > 0.02f && !state.cachedStack.isEmpty()) {
                        visibleSlots.add(slot);
                    }
                }

                boolean inChat = mc.currentScreen instanceof ChatScreen;
                if (visibleSlots.isEmpty()) {
                    this.width = horizontal ? 104 : 66;
                    this.height = horizontal ? 34 : 24;
                    if (inChat) {
                        Render2DUtil.drawRoundedPanel(context, getX(), getY(), width, height, 6, theme.background, theme.border);
                        HudParticles.render(context, "armor_empty", getX(), getY(), width, height, 1.0f, theme);
                        FontUtil.draw(context, "Броня (пусто)", getX() + 10, getY() + (height - 8) / 2, 0xFFB090A6, 0.78f);
                    }
                    return;
                }

                int cardW = horizontal ? 24 : 62;
                int cardH = horizontal ? 34 : 22;
                int gap = 4;

                float runningOffset = 0.0f;
                for (EquipmentSlot slot : visibleSlots) {
                    ArmorSlotAnim st = slotAnims.get(slot);
                    float a = st.anim;
                    float eased = 1.0f - (float) Math.pow(1.0f - a, 3.0);

                    if (!st.posInit) {
                        st.posOffset = runningOffset;
                        st.posInit = true;
                    } else {
                        st.posOffset = AnimationUtil.lerp(st.posOffset, runningOffset, smooth);
                    }

                    int drawX = horizontal ? Math.round(getX() + st.posOffset) : getX();
                    int drawY = horizontal ? getY() : Math.round(getY() + st.posOffset);

                    int slideX = horizontal ? 0 : Math.round((1.0f - eased) * -8.0f);
                    int slideY = horizontal ? Math.round((1.0f - eased) * -6.0f) : 0;
                    int cx = drawX + slideX;
                    int cy = drawY + slideY;

                    int bgAlpha = Math.round(255 * eased);
                    int brdAlpha = Math.round(255 * eased);
                    int txtAlpha = Math.round(255 * eased);

                    Render2DUtil.drawRoundedPanel(context, cx, cy, cardW, cardH, 6,
                            Render2DUtil.withAlpha(theme.background, bgAlpha),
                            Render2DUtil.withAlpha(theme.border, brdAlpha));
                    HudParticles.render(context, "armor_" + slot.name(), cx, cy, cardW, cardH, eased, theme);

                    if (eased > 0.15f) {
                        float itemScale = 0.55f + 0.45f * eased;
                        int iconX = cx + 4;
                        int iconY = cy + 3;
                        float centerX = iconX + 8.0f;
                        float centerY = iconY + 8.0f;

                        Matrix3x2fStack mats = context.getMatrices();
                        mats.pushMatrix();
                        mats.translate(centerX, centerY);
                        mats.scale(itemScale, itemScale);
                        mats.translate(-centerX, -centerY);
                        context.drawItem(st.cachedStack, iconX, iconY);
                        context.drawStackOverlay(mc.textRenderer, st.cachedStack, iconX, iconY);
                        mats.popMatrix();
                    }

                    if (st.cachedStack.isDamageable()) {
                        int pct = Math.max(0, Math.round(100f * (st.cachedStack.getMaxDamage() - st.cachedStack.getDamage()) / st.cachedStack.getMaxDamage()));
                        String pStr = pct + "%";
                        int baseCol = pct > 50 ? 0xFFF3DCEB : (pct > 25 ? 0xFFFBBF24 : 0xFFFB7185);
                        int col = Render2DUtil.withAlpha(baseCol, txtAlpha);

                        if (horizontal) {
                            float pw = FontUtil.getWidth(pStr, 0.68f);
                            FontUtil.drawAnimated(context, "armor_" + slot.name(), pStr,
                                    cx + (cardW - pw) / 2f, cy + 23, col, 0.68f);
                        } else {
                            FontUtil.drawAnimated(context, "armor_" + slot.name(), pStr,
                                    cx + 25, cy + 6, col, 0.8f);
                        }
                    }

                    runningOffset += ((horizontal ? cardW : cardH) + gap) * a;
                }

                if (horizontal) {
                    this.width = Math.max(cardW, Math.round(runningOffset - gap));
                    this.height = cardH;
                } else {
                    this.width = cardW;
                    this.height = Math.max(cardH, Math.round(runningOffset - gap));
                }
            }
        });

        // 5. Potions (непрозрачный фон + плавное появление + частицы)
        WIDGETS.add(new HudWidget("Potions", 190, 52) {
            private final Map<String, PotionRowAnim> rowAnims = new LinkedHashMap<>();
            private float panelAnim = 0.0f;
            private float smoothWidth = 128.0f;
            private float smoothHeight = 24.0f;
            private long lastTimeMs = System.currentTimeMillis();

            @Override
            public void render(DrawContext context, ThemeManager.Theme theme) {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc.player == null) return;

                long now = System.currentTimeMillis();
                float dt = Math.min(0.05f, Math.max(0.001f, (now - lastTimeMs) / 1000.0f));
                lastTimeMs = now;
                float smooth = 1.0f - (float) Math.exp(-11.0 * dt);

                boolean showIcons = true;
                VisualModule mod = ModuleManager.get("Potions");
                if (mod != null) {
                    for (Setting s : mod.getSettings()) {
                        if (s instanceof Setting.BoolSetting b) showIcons = b.get();
                    }
                }

                for (PotionRowAnim r : rowAnims.values()) r.activeNow = false;

                Collection<StatusEffectInstance> active = mc.player.getStatusEffects();
                for (StatusEffectInstance eff : active) {
                    String key = eff.getEffectType().getIdAsString();
                    String name = eff.getEffectType().value().getName().getString();
                    String fullName = name + " " + toRoman(eff.getAmplifier() + 1);

                    String time;
                    boolean expiring = false;
                    if (eff.isInfinite() || eff.getDuration() >= 1_000_000) {
                        time = "∞";
                    } else {
                        int sec = eff.getDuration() / 20;
                        expiring = sec <= 10;
                        time = (sec / 60) + ":" + String.format("%02d", sec % 60);
                    }

                    PotionRowAnim row = rowAnims.computeIfAbsent(key, k -> new PotionRowAnim());
                    row.icon = InGameHud.getEffectTexture(eff.getEffectType());
                    row.name = fullName;
                    row.time = time;
                    row.expiring = expiring;
                    row.activeNow = true;
                }

                boolean inChat = mc.currentScreen instanceof ChatScreen;
                if (active.isEmpty() && inChat) {
                    PotionRowAnim demo1 = rowAnims.computeIfAbsent("demo_regen", k -> new PotionRowAnim());
                    demo1.icon = null;
                    demo1.name = "Регенерация II";
                    demo1.time = "01:30";
                    demo1.expiring = false;
                    demo1.activeNow = true;

                    PotionRowAnim demo2 = rowAnims.computeIfAbsent("demo_speed", k -> new PotionRowAnim());
                    demo2.icon = null;
                    demo2.name = "Скорость II";
                    demo2.time = "02:45";
                    demo2.expiring = false;
                    demo2.activeNow = true;
                }

                boolean anyActive = false;
                Iterator<Map.Entry<String, PotionRowAnim>> it = rowAnims.entrySet().iterator();
                while (it.hasNext()) {
                    PotionRowAnim row = it.next().getValue();
                    if (row.activeNow) anyActive = true;
                    row.anim = AnimationUtil.lerp(row.anim, row.activeNow ? 1.0f : 0.0f, smooth);
                    if (!row.activeNow && row.anim < 0.02f) it.remove();
                }

                panelAnim = AnimationUtil.lerp(panelAnim, (anyActive || !rowAnims.isEmpty()) ? 1.0f : 0.0f, smooth);
                if (panelAnim < 0.02f && rowAnims.isEmpty()) {
                    panelAnim = 0.0f;
                    this.width = 125;
                    this.height = 24;
                    return;
                }

                float maxW = FontUtil.getWidth("Эффекты", 0.85f);
                float totalRowsH = 0.0f;
                int rowH = 16;

                for (PotionRowAnim r : rowAnims.values()) {
                    float rw = (showIcons ? 18 : 0) + FontUtil.getWidth(r.name, 0.8f) + 14 + FontUtil.getWidth(r.time, 0.8f);
                    maxW = Math.max(maxW, rw);
                    totalRowsH += rowH * r.anim;
                }

                float targetW = Math.max(125.0f, maxW + 16.0f);
                float targetH = 23.0f + totalRowsH;
                smoothWidth = AnimationUtil.lerp(smoothWidth, targetW, smooth);
                smoothHeight = AnimationUtil.lerp(smoothHeight, targetH, smooth);

                this.width = Math.round(smoothWidth);
                this.height = Math.round(smoothHeight);

                float pEased = 1.0f - (float) Math.pow(1.0f - panelAnim, 3.0);
                int slideY = Math.round((1.0f - pEased) * -6.0f);
                int px = getX();
                int py = getY() + slideY;

                int bgAlpha = Math.round(255 * pEased);
                int brdAlpha = Math.round(255 * pEased);
                int hdrAlpha = Math.round(255 * pEased);

                Render2DUtil.drawRoundedPanel(context, px, py, width, height, 6,
                        Render2DUtil.withAlpha(theme.background, bgAlpha),
                        Render2DUtil.withAlpha(theme.border, brdAlpha));
                HudParticles.render(context, "potions", px, py, width, height, pEased, theme);

                FontUtil.draw(context, "Эффекты", px + 8, py + 6, Render2DUtil.withAlpha(theme.accent, hdrAlpha), 0.85f);
                context.fill(px + 6, py + 18, px + width - 6, py + 19, Render2DUtil.withAlpha(theme.border, brdAlpha));

                context.enableScissor(px, py + 19, px + width, py + height);
                float ey = py + 22.0f;
                for (Map.Entry<String, PotionRowAnim> entry : rowAnims.entrySet()) {
                    PotionRowAnim r = entry.getValue();
                    float rEased = 1.0f - (float) Math.pow(1.0f - r.anim, 3.0);
                    int rowAlpha = Math.round(255 * pEased * rEased);

                    if (rowAlpha > 4) {
                        int rSlideX = Math.round((1.0f - rEased) * -10.0f);
                        int drawY = Math.round(ey);
                        int textX = px + 8 + rSlideX;

                        if (showIcons && r.icon != null && rEased > 0.25f) {
                            context.drawGuiTexture(RenderPipelines.GUI_TEXTURED, r.icon,
                                    px + 7 + rSlideX, drawY, 13, 13, Render2DUtil.withAlpha(0xFFFFFFFF, rowAlpha));
                            textX += 16;
                        } else if (showIcons) {
                            Render2DUtil.drawRoundedRect(context, px + 8 + rSlideX, drawY + 2, 9, 9, 4,
                                    Render2DUtil.withAlpha(theme.accent, rowAlpha));
                            textX += 14;
                        }

                        FontUtil.draw(context, r.name, textX, drawY + 2, Render2DUtil.withAlpha(0xFFF3DCEB, rowAlpha), 0.8f);
                        float tw = FontUtil.getWidth(r.time, 0.8f);
                        int timeCol = Render2DUtil.withAlpha(r.expiring ? 0xFFFB7185 : theme.accent, rowAlpha);
                        FontUtil.drawAnimated(context, "pot_" + entry.getKey(), r.time,
                                px + width - tw - 8, drawY + 2, timeCol, 0.8f);
                    }
                    ey += rowH * r.anim;
                }
                context.disableScissor();
            }

            private String toRoman(int n) {
                return switch (n) {
                    case 1 -> "I";
                    case 2 -> "II";
                    case 3 -> "III";
                    case 4 -> "IV";
                    case 5 -> "V";
                    case 6 -> "VI";
                    default -> String.valueOf(n);
                };
            }
        });

        // 6. StaffList
        WIDGETS.add(new HudWidget("StaffList", 8, 136) {
            private record StaffEntry(String label, boolean vanish) {}

            @Override
            public void render(DrawContext context, ThemeManager.Theme theme) {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc.player == null) return;

                boolean testMode = true;
                VisualModule mod = ModuleManager.get("StaffList");
                if (mod != null) {
                    for (Setting s : mod.getSettings()) {
                        if (s instanceof Setting.BoolSetting b) testMode = b.get();
                    }
                }

                List<StaffEntry> found = new ArrayList<>();
                if (mc.getNetworkHandler() != null) {
                    String selfName = mc.player.getName().getString();
                    for (PlayerListEntry entry : mc.getNetworkHandler().getPlayerList()) {
                        String nick = entry.getProfile().name();
                        if (nick.equalsIgnoreCase(selfName)) continue;

                        Team team = entry.getScoreboardTeam();
                        String prefix = team != null ? team.getPrefix().getString() : "";
                        String display = entry.getDisplayName() != null
                                ? entry.getDisplayName().getString()
                                : (prefix + nick);

                        String lower = display.toLowerCase(Locale.ROOT);
                        boolean isStaff = false;
                        for (String kw : STAFF_KEYWORDS) {
                            if (lower.contains(kw)) {
                                isStaff = true;
                                break;
                            }
                        }

                        if (isStaff) {
                            boolean vanish = entry.getGameMode() == GameMode.SPECTATOR || lower.contains("[v]");
                            found.add(new StaffEntry(display.replaceAll("§.", ""), vanish));
                        }
                    }
                }

                boolean inChat = mc.currentScreen instanceof ChatScreen;
                if (found.isEmpty() && (testMode || inChat)) {
                    found.add(new StaffEntry("[Moder] ExampleStaff", false));
                    found.add(new StaffEntry("[Admin] DemoAdmin", true));
                }

                if (found.isEmpty() && !inChat) {
                    this.width = 120;
                    this.height = 24;
                    return;
                }

                String header = "Staff Online (" + found.size() + ")";
                float maxW = FontUtil.getWidth(header, 0.85f);
                for (StaffEntry se : found) {
                    maxW = Math.max(maxW, FontUtil.getWidth(se.label() + (se.vanish() ? " [V]" : ""), 0.8f));
                }

                this.width = (int) Math.max(125, maxW + 24);
                this.height = 22 + found.size() * 13;

                Render2DUtil.drawRoundedPanel(context, getX(), getY(), width, height, 6, theme.background, theme.border);
                HudParticles.render(context, "staff", getX(), getY(), width, height, 1.0f, theme);

                FontUtil.drawAnimated(context, "staff_hdr", header, getX() + 8, getY() + 6, theme.accent, 0.85f);
                context.fill(getX() + 6, getY() + 18, getX() + width - 6, getY() + 19, theme.border);

                int sy = getY() + 22;
                for (StaffEntry se : found) {
                    int dotCol = se.vanish() ? 0xFFFBBF24 : 0xFF34D399;
                    Render2DUtil.drawRoundedRect(context, getX() + 8, sy + 3, 4, 4, 2, dotCol);
                    FontUtil.draw(context, se.label(), getX() + 16, sy, 0xFFF3DCEB, 0.8f);
                    if (se.vanish()) {
                        String v = "[V]";
                        float vw = FontUtil.getWidth(v, 0.75f);
                        FontUtil.draw(context, v, getX() + width - vw - 7, sy + 1, 0xFFFBBF24, 0.75f);
                    }
                    sy += 13;
                }
            }
        });

        // 7. Music (гладкие кнопки, hover-подсветка, мини-эквалайзер и реальное управление)
        WIDGETS.add(new HudWidget("Music", 315, 8) {
            private boolean draggingTimeline = false;

            @Override
            public void render(DrawContext context, ThemeManager.Theme theme) {
                MusicManager.tickRenderThread();
                MinecraftClient mc = MinecraftClient.getInstance();
                boolean inChat = mc.currentScreen instanceof ChatScreen;

                boolean showLyrics = true;
                boolean hideIdle = false;
                VisualModule mod = ModuleManager.get("Music");
                if (mod != null) {
                    for (Setting s : mod.getSettings()) {
                        if (s instanceof Setting.BoolSetting b && s.getName().equals("Показывать слова")) showLyrics = b.get();
                        if (s instanceof Setting.BoolSetting b && s.getName().equals("Скрывать без музыки")) hideIdle = b.get();
                    }
                }

                if (!MusicManager.hasActiveTrack()) {
                    if (hideIdle && !inChat) {
                        this.width = 160;
                        this.height = 28;
                        return;
                    }
                    String status = trimToWidth(MusicManager.getDebugStatus(), 180, 0.72f);
                    this.width = 195;
                    this.height = 36;
                    Render2DUtil.drawRoundedPanel(context, getX(), getY(), width, height, 6, theme.background, theme.border);
                    HudParticles.render(context, "music_idle", getX(), getY(), width, height, 1.0f, theme);
                    FontUtil.draw(context, "Включите музыку на ПК", getX() + 10, getY() + 7, 0xFFF3DCEB, 0.85f);
                    FontUtil.draw(context, status, getX() + 10, getY() + 20, theme.accent, 0.72f);
                    return;
                }

                MusicTrack track = MusicManager.getCurrent();
                this.width = 228;
                this.height = showLyrics ? 88 : 64;

                int x = getX();
                int y = getY();
                Render2DUtil.drawRoundedPanel(context, x, y, width, height, 7, theme.background, theme.border);
                HudParticles.render(context, "music_live", x, y, width, height, 1.0f, theme);

                // Координаты мыши для hover-подсветки кнопок в чате
                double mouseX = -1, mouseY = -1;
                if (inChat) {
                    int sw = mc.getWindow().getScaledWidth();
                    int sh = mc.getWindow().getScaledHeight();
                    mouseX = mc.mouse.getX() * sw / (double) Math.max(1, mc.getWindow().getWidth());
                    mouseY = mc.mouse.getY() * sh / (double) Math.max(1, mc.getWindow().getHeight());
                }

                // Рамка + обложка (40x40)
                Render2DUtil.drawRoundedPanel(context, x + 7, y + 7, 42, 42, 6, 0xFF231621, theme.border);
                Identifier cover = MusicManager.getCoverTexture(track);
                context.drawTexture(RenderPipelines.GUI_TEXTURED, cover, x + 8, y + 8, 0f, 0f, 40, 40, 64, 64, 64, 64, 0xFFFFFFFF);

                // Название + Исполнитель
                String title = trimToWidth(track.title, width - 86, 0.92f);
                String artist = trimToWidth(track.artist.isEmpty() ? "Медиа" : track.artist, width - 102, 0.76f);
                FontUtil.draw(context, title, x + 55, y + 8, 0xFFFFFFFF, 0.92f);
                FontUtil.draw(context, artist, x + 55, y + 20, 0xFFB090A6, 0.76f);

                // Кнопка Лайк ♥ (гладкая SDF-иконка)
                int likeBtnX = x + width - 22;
                int likeBtnY = y + 7;
                boolean likeHover = inChat && Render2DUtil.isHovered(mouseX, mouseY, likeBtnX - 2, likeBtnY - 2, 16, 16);
                if (likeHover) {
                    Render2DUtil.drawRoundedRect(context, likeBtnX - 2, likeBtnY - 2, 16, 16, 5, 0x33FFFFFF);
                }
                int likeCol = track.liked ? theme.accent : (likeHover ? 0xFFF3DCEB : 0xFF7D5872);
                Render2DUtil.drawHeartIcon(context, likeBtnX, likeBtnY, 12, likeCol);

                // Живой мини-эквалайзер справа (3 прыгающие полосочки)
                long now = System.currentTimeMillis();
                boolean playing = MusicManager.isPlaying();
                for (int b = 0; b < 3; b++) {
                    int bh = playing ? (3 + Math.round((float) (0.5 + 0.5 * Math.sin(now * 0.011 + b * 1.9)) * 6.0f)) : 2;
                    int bx = x + width - 19 + b * 4;
                    int by = y + 29 - bh;
                    Render2DUtil.drawRoundedRect(context, bx, by, 2, bh, 1, playing ? theme.accent : 0xFF6B4C63);
                }

                // Кнопки управления: <<  ▶/⏸  >>
                int ctrlX = x + 55;
                int ctrlY = y + 33;
                boolean prevHover = inChat && Render2DUtil.isHovered(mouseX, mouseY, ctrlX - 2, ctrlY - 2, 16, 16);
                boolean playHover = inChat && Render2DUtil.isHovered(mouseX, mouseY, ctrlX + 17, ctrlY - 2, 16, 16);
                boolean nextHover = inChat && Render2DUtil.isHovered(mouseX, mouseY, ctrlX + 36, ctrlY - 2, 16, 16);

                if (prevHover) Render2DUtil.drawRoundedRect(context, ctrlX - 2, ctrlY - 2, 16, 16, 5, 0x33FFFFFF);
                if (playHover) Render2DUtil.drawRoundedRect(context, ctrlX + 17, ctrlY - 2, 16, 16, 5, Render2DUtil.withAlpha(theme.accent, 60));
                if (nextHover) Render2DUtil.drawRoundedRect(context, ctrlX + 36, ctrlY - 2, 16, 16, 5, 0x33FFFFFF);

                Render2DUtil.drawPrevIcon(context, ctrlX, ctrlY, 12, prevHover ? 0xFFFFFFFF : 0xFFF3DCEB);
                if (playing) {
                    Render2DUtil.drawPauseIcon(context, ctrlX + 19, ctrlY, 12, theme.accent);
                } else {
                    Render2DUtil.drawPlayIcon(context, ctrlX + 19, ctrlY, 12, theme.accent);
                }
                Render2DUtil.drawNextIcon(context, ctrlX + 38, ctrlY, 12, nextHover ? 0xFFFFFFFF : 0xFFF3DCEB);

                // Время и полоса перемотки
                double pos = MusicManager.getPositionSec();
                double pct = Math.max(0.0, Math.min(1.0, pos / track.durationSec));
                String timeStr = MusicManager.formatTime(pos) + " / " + MusicManager.formatTime(track.durationSec);
                float tw = FontUtil.getWidth(timeStr, 0.72f);
                FontUtil.drawAnimated(context, "music_time", timeStr, x + width - tw - 9, ctrlY + 3, 0xFFB090A6, 0.72f);

                int barX = x + 9;
                int barY = y + 54;
                int barW = width - 18;
                int fillW = Math.max(4, (int) (barW * pct));
                Render2DUtil.drawRoundedRect(context, barX, barY, barW, 4, 2, 0xFF33202F);
                Render2DUtil.drawRoundedRect(context, barX, barY, fillW, 4, 2, theme.accent);
                Render2DUtil.drawRoundedRect(context, barX + fillW - 4, barY - 2, 8, 8, 4, 0xFFFFFFFF);

                if (showLyrics) {
                    String currentLine = trimToWidth(track.getCurrentLyric(pos), width - 18, 0.78f);
                    String nextLine = trimToWidth(track.getNextLyric(pos), width - 18, 0.7f);
                    FontUtil.draw(context, currentLine, x + 9, y + 64, theme.accent, 0.78f);
                    if (!nextLine.isEmpty()) {
                        FontUtil.draw(context, nextLine, x + 9, y + 75, 0xFF8C6B82, 0.7f);
                    }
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
            public boolean handleClick(double mouseX, double mouseY) {
                if (!MusicManager.hasActiveTrack()) return false;
                int x = getX();
                int y = getY();

                if (Render2DUtil.isHovered(mouseX, mouseY, x + width - 25, y + 4, 19, 19)) {
                    MusicManager.toggleLike();
                    ConfigManager.save();
                    return true;
                }

                int ctrlX = x + 55;
                int ctrlY = y + 33;
                if (Render2DUtil.isHovered(mouseX, mouseY, ctrlX - 2, ctrlY - 2, 16, 16)) {
                    MusicManager.prev();
                    return true;
                }
                if (Render2DUtil.isHovered(mouseX, mouseY, ctrlX + 17, ctrlY - 2, 16, 16)) {
                    MusicManager.togglePlay();
                    return true;
                }
                if (Render2DUtil.isHovered(mouseX, mouseY, ctrlX + 36, ctrlY - 2, 16, 16)) {
                    MusicManager.next();
                    return true;
                }

                int barX = x + 9;
                int barY = y + 50;
                int barW = width - 18;
                if (Render2DUtil.isHovered(mouseX, mouseY, barX - 3, barY, barW + 6, 13)) {
                    draggingTimeline = true;
                    MusicManager.seek((mouseX - barX) / (double) barW);
                    return true;
                }
                return false;
            }

            @Override
            public boolean handleDrag(double mouseX, double mouseY) {
                if (draggingTimeline && MusicManager.hasActiveTrack()) {
                    MusicManager.seek((mouseX - (getX() + 9)) / (double) (width - 18));
                    return true;
                }
                return false;
            }

            @Override
            public void handleRelease() { draggingTimeline = false; }
        });

        // 8. TargetHUD (непрозрачный фон + частицы внутри)
        WIDGETS.add(new HudWidget("TargetHUD", 315, 102) {
            private LivingEntity cachedTarget = null;
            private float anim = 0.0f;
            private float smoothHp = 20.0f;
            private float drainHp = 20.0f;
            private float smoothH = 54.0f;
            private long lastTimeMs = System.currentTimeMillis();

            @Override
            public void render(DrawContext context, ThemeManager.Theme theme) {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc.player == null) return;

                long now = System.currentTimeMillis();
                float dt = Math.min(0.05f, Math.max(0.001f, (now - lastTimeMs) / 1000.0f));
                lastTimeMs = now;
                float fast = 1.0f - (float) Math.exp(-13.0 * dt);
                float slow = 1.0f - (float) Math.exp(-4.5 * dt);

                boolean playersOnly = false;
                double showSec = 3.5;
                VisualModule mod = ModuleManager.get("TargetHUD");
                if (mod != null) {
                    for (Setting s : mod.getSettings()) {
                        if (s instanceof Setting.BoolSetting b && s.getName().equals("Только игроки")) playersOnly = b.get();
                        else if (s instanceof Setting.SliderSetting sl && s.getName().equals("Время показа")) showSec = sl.get();
                    }
                }

                LivingEntity target = TargetManager.getTarget(playersOnly, showSec);
                boolean inChat = mc.currentScreen instanceof ChatScreen;
                if (target == null && inChat) {
                    target = mc.player;
                }

                if (target != null && cachedTarget != target) {
                    cachedTarget = target;
                    float cur = target.getHealth() + target.getAbsorptionAmount();
                    smoothHp = cur;
                    drainHp = cur;
                }

                anim = AnimationUtil.lerp(anim, target != null ? 1.0f : 0.0f, fast);
                this.width = 172;

                if (anim < 0.02f || cachedTarget == null) {
                    this.height = 54;
                    if (target == null) cachedTarget = null;
                    return;
                }

                List<ItemStack> equippedArmor = new ArrayList<>();
                for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                    ItemStack st = cachedTarget.getEquippedStack(slot);
                    if (!st.isEmpty()) equippedArmor.add(st);
                }
                ItemStack offStack = cachedTarget.getEquippedStack(EquipmentSlot.OFFHAND);
                boolean hasBottomRow = !equippedArmor.isEmpty() || !offStack.isEmpty();

                float targetH = hasBottomRow ? 56.0f : 44.0f;
                smoothH = AnimationUtil.lerp(smoothH, targetH, fast);
                this.height = Math.round(smoothH);

                float eased = 1.0f - (float) Math.pow(1.0f - anim, 3.0);
                int slideY = Math.round((1.0f - eased) * 8.0f);
                int x = getX();
                int y = getY() + slideY;

                int bgAlpha = Math.round(255 * eased);
                int brdAlpha = Math.round(255 * eased);
                int txtAlpha = Math.round(255 * eased);

                Render2DUtil.drawRoundedPanel(context, x, y, width, height, 7,
                        Render2DUtil.withAlpha(theme.background, bgAlpha),
                        Render2DUtil.withAlpha(theme.border, brdAlpha));
                HudParticles.render(context, "target_hud", x, y, width, height, eased, theme);

                int faceSize = hasBottomRow ? 36 : 30;
                int faceX = x + 8;
                int faceY = y + (height - faceSize) / 2;
                Render2DUtil.drawRoundedPanel(context, faceX - 1, faceY - 1, faceSize + 2, faceSize + 2, 5,
                        Render2DUtil.withAlpha(0xFF281925, txtAlpha),
                        Render2DUtil.withAlpha(theme.border, brdAlpha));

                int tint = cachedTarget.hurtTime > 0
                        ? Render2DUtil.withAlpha(0xFFFF9AA2, txtAlpha)
                        : Render2DUtil.withAlpha(0xFFFFFFFF, txtAlpha);
                drawTargetFace(context, mc, cachedTarget, faceX, faceY, faceSize, tint, theme, txtAlpha);

                int infoX = faceX + faceSize + 8;
                int infoW = width - (infoX - x) - 8;
                String nameStr = trimToWidth(cachedTarget.getName().getString(), infoW - 44, 0.9f);
                FontUtil.draw(context, nameStr, infoX, y + 7, Render2DUtil.withAlpha(0xFFFFFFFF, txtAlpha), 0.9f);

                float maxHp = Math.max(1.0f, cachedTarget.getMaxHealth());
                float hp = Math.max(0.0f, cachedTarget.getHealth());
                float absorb = Math.max(0.0f, cachedTarget.getAbsorptionAmount());
                float totalHp = hp + absorb;

                smoothHp = AnimationUtil.lerp(smoothHp, totalHp, fast);
                drainHp = AnimationUtil.lerp(drainHp, totalHp, slow);
                if (drainHp < smoothHp) drainHp = smoothHp;

                String hpText = String.format(Locale.ROOT, "%.1f HP", totalHp);
                float hpTextW = FontUtil.getWidth(hpText, 0.78f);
                FontUtil.drawAnimated(context, "thud_hp", hpText, x + width - hpTextW - 8, y + 8,
                        Render2DUtil.withAlpha(theme.accent, txtAlpha), 0.78f);

                int barY = y + 21;
                int barH = 6;
                float hpPct = Math.max(0.0f, Math.min(1.0f, smoothHp / maxHp));
                float drainPct = Math.max(0.0f, Math.min(1.0f, drainHp / maxHp));

                Render2DUtil.drawRoundedRect(context, infoX, barY, infoW, barH, 3,
                        Render2DUtil.withAlpha(0xFF33202F, txtAlpha));

                int drainW = Math.round(infoW * drainPct);
                if (drainW > 2) {
                    Render2DUtil.drawRoundedRect(context, infoX, barY, drainW, barH, 3,
                            Render2DUtil.withAlpha(0xFFFBCFE8, Math.round(200 * eased)));
                }

                int hpW = Math.round(infoW * hpPct);
                if (hpW > 2) {
                    Render2DUtil.drawRoundedRect(context, infoX, barY, hpW, barH, 3,
                            Render2DUtil.withAlpha(theme.accent, txtAlpha));
                }

                if (hasBottomRow && height >= 50) {
                    int eqY = y + 32;
                    int slotX = infoX;

                    for (ItemStack st : equippedArmor) {
                        Render2DUtil.drawRoundedPanel(context, slotX, eqY, 16, 16, 4,
                                Render2DUtil.withAlpha(0xFF231621, txtAlpha),
                                Render2DUtil.withAlpha(theme.border, Math.round(160 * eased)));
                        if (eased > 0.25f) {
                            drawScaledItem(context, mc, st, slotX + 1, eqY + 1, 0.875f);
                        }
                        slotX += 18;
                    }

                    if (!offStack.isEmpty()) {
                        if (!equippedArmor.isEmpty()) {
                            context.fill(slotX + 1, eqY + 2, slotX + 2, eqY + 14,
                                    Render2DUtil.withAlpha(theme.border, brdAlpha));
                            slotX += 5;
                        }
                        Render2DUtil.drawRoundedPanel(context, slotX, eqY, 16, 16, 4,
                                Render2DUtil.withAlpha(0xFF341E30, txtAlpha),
                                Render2DUtil.withAlpha(theme.accent, brdAlpha));
                        if (eased > 0.25f) {
                            drawScaledItem(context, mc, offStack, slotX + 1, eqY + 1, 0.875f);
                        }
                    }
                }
            }

            @SuppressWarnings({"unchecked", "rawtypes"})
            private void drawTargetFace(DrawContext ctx, MinecraftClient mc, LivingEntity entity,
                                        int x, int y, int size, int tint, ThemeManager.Theme theme, int txtAlpha) {
                if (entity instanceof AbstractClientPlayerEntity playerTarget) {
                    Identifier skinTex = playerTarget.getSkin().body().texturePath();
                    ctx.drawTexture(RenderPipelines.GUI_TEXTURED, skinTex, x, y, 8f, 8f, size, size, 8, 8, 64, 64, tint);
                    ctx.drawTexture(RenderPipelines.GUI_TEXTURED, skinTex, x, y, 40f, 8f, size, size, 8, 8, 64, 64, tint);
                    return;
                }

                Identifier mobTex = null;
                try {
                    EntityRenderer renderer = mc.getEntityRenderDispatcher().getRenderer(entity);
                    if (renderer instanceof LivingEntityRenderer livingRenderer) {
                        var state = livingRenderer.getAndUpdateRenderState(entity, mc.getRenderTickCounter().getTickProgress(false));
                        if (state instanceof LivingEntityRenderState livingState) {
                            mobTex = livingRenderer.getTexture(livingState);
                        }
                    }
                } catch (Throwable ignored) {
                }

                if (mobTex != null) {
                    int[] texSize = getTextureSize(mc, mobTex);
                    String typeId = Registries.ENTITY_TYPE.getId(entity.getType()).getPath();
                    int[] uv = getMobFaceUv(typeId);
                    ctx.drawTexture(RenderPipelines.GUI_TEXTURED, mobTex,
                            x, y, (float) uv[0], (float) uv[1],
                            size, size, uv[2], uv[3], texSize[0], texSize[1], tint);
                    return;
                }

                String mobName = entity.getName().getString();
                String letter = mobName.isEmpty() ? "?" : mobName.substring(0, 1).toUpperCase();
                float lw = FontUtil.getWidth(letter, 1.4f);
                float lh = FontUtil.getHeight(1.4f);
                FontUtil.draw(ctx, letter, x + (size - lw) / 2f, y + (size - lh) / 2f,
                        Render2DUtil.withAlpha(theme.accent, txtAlpha), 1.4f);
            }

            private int[] getMobFaceUv(String id) {
                return switch (id) {
                    case "spider", "cave_spider" -> new int[]{40, 12, 8, 8};
                    case "cow", "mooshroom" -> new int[]{6, 6, 8, 8};
                    case "sheep" -> new int[]{8, 8, 6, 6};
                    case "chicken" -> new int[]{4, 6, 4, 6};
                    case "wolf" -> new int[]{4, 14, 6, 6};
                    case "cat", "ocelot" -> new int[]{5, 2, 5, 4};
                    case "bee" -> new int[]{10, 10, 7, 7};
                    case "phantom" -> new int[]{7, 7, 7, 3};
                    case "ghast", "warden" -> new int[]{16, 16, 16, 16};
                    case "ravager" -> new int[]{16, 16, 16, 20};
                    case "endermite", "silverfish" -> new int[]{2, 2, 4, 3};
                    case "villager", "wandering_trader", "witch", "pillager", "vindicator", "evoker", "illusioner", "iron_golem" -> new int[]{8, 8, 8, 10};
                    case "allay", "vex" -> new int[]{6, 6, 6, 6};
                    case "axolotl" -> new int[]{8, 8, 8, 5};
                    case "frog" -> new int[]{3, 5, 7, 3};
                    default -> new int[]{8, 8, 8, 8};
                };
            }

            private int[] getTextureSize(MinecraftClient mc, Identifier tex) {
                return MOB_TEX_SIZE_CACHE.computeIfAbsent(tex, id -> {
                    try {
                        var opt = mc.getResourceManager().getResource(id);
                        if (opt.isPresent()) {
                            try (var in = opt.get().getInputStream(); NativeImage img = NativeImage.read(in)) {
                                return new int[]{img.getWidth(), img.getHeight()};
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                    return new int[]{64, 64};
                });
            }

            private void drawScaledItem(DrawContext ctx, MinecraftClient mc, ItemStack st, int ix, int iy, float s) {
                Matrix3x2fStack mats = ctx.getMatrices();
                mats.pushMatrix();
                mats.translate(ix, iy);
                mats.scale(s, s);
                ctx.drawItem(st, 0, 0);
                ctx.drawStackOverlay(mc.textRenderer, st, 0, 0);
                mats.popMatrix();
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
        });
    }

    public static List<HudWidget> getWidgets() { return WIDGETS; }

    public static HudWidget get(String moduleName) {
        for (HudWidget w : WIDGETS) {
            if (w.getModuleName().equalsIgnoreCase(moduleName)) return w;
        }
        return null;
    }
}