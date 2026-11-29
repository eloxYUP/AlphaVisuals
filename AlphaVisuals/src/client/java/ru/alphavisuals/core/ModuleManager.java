package ru.alphavisuals.core;

import net.minecraft.item.Items;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

public class ModuleManager {
    private static final List<VisualModule> MODULES = new ArrayList<>();

    public static void init() {
        MODULES.clear();

        // Визуалы
        VisualModule targetArray = register(new VisualModule("TargetArray", "3D-обозначение атакуемой цели", Category.VISUALS, true));
        targetArray.add(new Setting.ModeSetting("Режим", "Кольцо", "Кольцо", "Призраки", "Ромбы", "Бокс", "Маркер"));
        targetArray.add(new Setting.ColorSetting("Цвет", 0xFFF472B6));
        targetArray.add(new Setting.SliderSetting("Размер", 1.0, 0.6, 1.6, 0.05));
        targetArray.add(new Setting.SliderSetting("Скорость", 1.0, 0.4, 2.5, 0.1));
        targetArray.add(new Setting.BoolSetting("Только игроки", false));

        VisualModule animHit = register(new VisualModule("AnimationHit", "Свои удары и положение руки", Category.VISUALS, true));
        animHit.add(new Setting.ModeSetting("Режим", "Swipe",
                "Swipe", "Smooth", "Spin", "Block", "Bonk", "Katana", "Knife", "Sigma"));
        animHit.add(new Setting.SliderSetting("Позиция X", 0.0, -0.6, 0.6, 0.05));
        animHit.add(new Setting.SliderSetting("Позиция Y", 0.0, -0.6, 0.6, 0.05));
        animHit.add(new Setting.SliderSetting("Позиция Z", 0.0, -0.6, 0.6, 0.05));
        animHit.add(new Setting.SliderSetting("Размер", 1.0, 0.5, 1.5, 0.05));
        animHit.add(new Setting.SliderSetting("Скорость удара", 1.0, 0.4, 2.5, 0.1));

        VisualModule blockOverlay = register(new VisualModule("BlockOverlay", "Подсветка блока под прицелом", Category.VISUALS, true));
        blockOverlay.add(new Setting.ColorSetting("Цвет", 0xFFF472B6));
        blockOverlay.add(new Setting.ModeSetting("Режим", "Заливка + Контур", "Заливка + Контур", "Только контур", "Только заливка"));
        blockOverlay.add(new Setting.SliderSetting("Прозрачность", 0.35, 0.1, 0.9, 0.05));

        VisualModule hat = register(new VisualModule("China Hat", "Светящаяся шляпа (F5)", Category.VISUALS, false));
        hat.add(new Setting.ColorSetting("Цвет", 0xFFF472B6));
        hat.add(new Setting.SliderSetting("Высота", 0.32, 0.15, 0.6, 0.02));
        hat.add(new Setting.SliderSetting("Радиус", 0.65, 0.4, 1.0, 0.05));
        hat.add(new Setting.BoolSetting("От первого лица", false));

        VisualModule jumpCircles = register(new VisualModule("Jump Circles", "Кольца на земле при прыжке", Category.VISUALS, true));
        jumpCircles.add(new Setting.ModeSetting("Режим", "Круг", "Круг", "Волна", "Звезда", "Портал", "Частицы", "Квадрат"));
        jumpCircles.add(new Setting.ColorSetting("Цвет", 0xFFF472B6));
        jumpCircles.add(new Setting.SliderSetting("Радиус", 1.25, 0.5, 2.5, 0.05));
        jumpCircles.add(new Setting.SliderSetting("Скорость", 1.0, 0.5, 2.0, 0.1));

        VisualModule customFog = register(new VisualModule("Custom Fog", "Цветной туман мира", Category.VISUALS, false));
        customFog.add(new Setting.ColorSetting("Цвет", 0xFFF472B6));
        customFog.add(new Setting.SliderSetting("Дальность", 45.0, 10.0, 140.0, 2.0));

        register(new VisualModule("Fullbright", "Яркость в темноте", Category.VISUALS, true));

        VisualModule zoom = register(new VisualModule("Zoom", "Плавный зум камеры (C)", Category.VISUALS, true));
        zoom.add(new Setting.SliderSetting("Множитель", 3.0, 1.5, 8.0, 0.5));
        zoom.add(new Setting.SliderSetting("Плавность", 0.25, 0.08, 0.6, 0.02));
        zoom.add(new Setting.ModeSetting("Режим", "Удерживать", "Удерживать", "Переключать"));

        VisualModule lightning = register(new VisualModule("Lightning", "Молнии по земле", Category.VISUALS, true));
        lightning.add(new Setting.ColorSetting("Цвет", 0xFFF472B6));
        lightning.add(new Setting.BoolSetting("Случайные в мире", true));
        lightning.add(new Setting.BoolSetting("Молния при убийстве", true));
        lightning.add(new Setting.SliderSetting("Частота (сек)", 3.0, 0.5, 10.0, 0.5));
        lightning.add(new Setting.SliderSetting("Разветвления", 4.0, 1.0, 7.0, 1.0));
        lightning.add(new Setting.BoolSetting("Звук грома", true));

        // HUD
        VisualModule targetHud = register(new VisualModule("TargetHUD", "Лицо, ник, ХП, броня и левая рука цели", Category.HUD, true));
        targetHud.add(new Setting.BoolSetting("Только игроки", false));
        targetHud.add(new Setting.SliderSetting("Время показа", 3.5, 1.0, 8.0, 0.5));

        VisualModule watermark = register(new VisualModule("Watermark", "Верхняя панель + FPS", Category.HUD, true));
        watermark.add(new Setting.BoolSetting("Показывать FPS", true));
        watermark.add(new Setting.BoolSetting("Показывать ник", true));
        watermark.add(new Setting.SliderSetting("Масштаб", 1.0, 0.7, 1.5, 0.05));

        VisualModule coords = register(new VisualModule("Coordinates", "Координаты XYZ", Category.HUD, true));
        coords.add(new Setting.BoolSetting("Показывать направление", true));

        VisualModule keystrokes = register(new VisualModule("Keystrokes", "Клавиши WASD + Space", Category.HUD, true));
        keystrokes.add(new Setting.BoolSetting("Показывать Space", true));

        VisualModule armor = register(new VisualModule("Armor", "Броня и прочность в %", Category.HUD, true));
        armor.add(new Setting.ModeSetting("Вид", "Горизонтально", "Горизонтально", "Вертикально"));
        armor.add(new Setting.BoolSetting("Показывать руки", false));

        VisualModule potions = register(new VisualModule("Potions", "Эффекты и таймер", Category.HUD, true));
        potions.add(new Setting.BoolSetting("Показывать иконки", true));

        VisualModule staffList = register(new VisualModule("StaffList", "Модераторы онлайн", Category.HUD, true));
        staffList.add(new Setting.BoolSetting("Тестовый режим", true));

        VisualModule music = register(new VisualModule("Music", "Музыка с ПК + слова", Category.HUD, true));
        music.add(new Setting.BoolSetting("Показывать слова", true));
        music.add(new Setting.BoolSetting("Скрывать без музыки", false));

        // Утилиты
        VisualModule autoSwap = register(new VisualModule("AutoSwap", "Быстрая смена 2 предметов по клавише", Category.UTILITIES, false));
        autoSwap.add(new Setting.KeySetting("Клавиша смены", GLFW.GLFW_KEY_F));
        autoSwap.add(new Setting.ItemSetting("Предмет 1", Items.TOTEM_OF_UNDYING));
        autoSwap.add(new Setting.ItemSetting("Предмет 2", Items.SHIELD));
        autoSwap.add(new Setting.ModeSetting("Куда", "Левая рука", "Левая рука", "Правая рука"));

        VisualModule autoLeave = register(new VisualModule("AutoLeave", "Мгновенная команда выхода по клавише", Category.UTILITIES, false));
        autoLeave.add(new Setting.KeySetting("Клавиша выхода", GLFW.GLFW_KEY_UNKNOWN));
        autoLeave.add(new Setting.ModeSetting("Команда", "/spawn", "/spawn", "/home", "/hub", "/lobby"));
        autoLeave.add(new Setting.BoolSetting("Выключать после", false));

        VisualModule gps = register(new VisualModule("GPS", "Стрелка к координатам (.gps x z)", Category.UTILITIES, false));
        gps.add(new Setting.BoolSetting("Авто-стоп у цели", true));

        VisualModule discordRpc = register(new VisualModule("DiscordRPC", "Статус в Discord (ник, сервер, иконка)", Category.UTILITIES, true));
        discordRpc.add(new Setting.BoolSetting("Показывать ник", true));
        discordRpc.add(new Setting.BoolSetting("Показывать сервер", true));
        discordRpc.add(new Setting.BoolSetting("Голова скина", true));

        register(new VisualModule("OnlineSync", "Видеть косметику других игроков AlphaVisuals", Category.UTILITIES, true));

        // Питомцы
        register(new VisualModule("Собака", "Бегает рядом и бросается при ударе", Category.PETS, true))
                .add(new Setting.SliderSetting("Размер", 1.0, 0.5, 1.8, 0.05));
        register(new VisualModule("Кот", "Котик с длинным хвостом и когтями", Category.PETS, false))
                .add(new Setting.SliderSetting("Размер", 1.0, 0.5, 1.8, 0.05));
        register(new VisualModule("Дракон", "Летающий дракон с крыльями", Category.PETS, false))
                .add(new Setting.SliderSetting("Размер", 1.0, 0.5, 1.8, 0.05));
        register(new VisualModule("Ангел", "Бело-золотой ангелочек с нимбом", Category.PETS, false))
                .add(new Setting.SliderSetting("Размер", 1.0, 0.5, 1.8, 0.05));
        register(new VisualModule("Демон", "Чертёнок с рогами и крыльями", Category.PETS, false))
                .add(new Setting.SliderSetting("Размер", 1.0, 0.5, 1.8, 0.05));
        register(new VisualModule("Дух", "Светящийся дух со шлейфом", Category.PETS, false))
                .add(new Setting.SliderSetting("Размер", 1.0, 0.5, 1.8, 0.05));
        register(new VisualModule("Медведь", "Мощный мишка-защитник", Category.PETS, false))
                .add(new Setting.SliderSetting("Размер", 1.0, 0.5, 1.8, 0.05));

        // Косметика (1 на голову + 1 крылья/на тело, без настроек)
        register(new VisualModule("Demon Head", "[Голова] Рога демона и глаза (F5)", Category.COSMETICS, true))
                .withSlot(VisualModule.CosmeticSlot.HEAD);
        register(new VisualModule("Demon Wings", "[Крылья] Крылья демона (F5)", Category.COSMETICS, true))
                .withSlot(VisualModule.CosmeticSlot.WINGS);
        register(new VisualModule("Angel Halo", "[Голова] Ободок ангела (F5)", Category.COSMETICS, false))
                .withSlot(VisualModule.CosmeticSlot.HEAD);
        register(new VisualModule("Angel Wings", "[Крылья] Крылья ангела (F5)", Category.COSMETICS, false))
                .withSlot(VisualModule.CosmeticSlot.WINGS);
        register(new VisualModule("Dragon Head", "[Голова] Маска и рога дракона (F5)", Category.COSMETICS, false))
                .withSlot(VisualModule.CosmeticSlot.HEAD);
        register(new VisualModule("Dragon Wings", "[Крылья] Крылья дракона (F5)", Category.COSMETICS, false))
                .withSlot(VisualModule.CosmeticSlot.WINGS);
    }

    private static VisualModule register(VisualModule module) {
        // Все функции выключены при самом первом запуске (кроме OnlineSync, чтобы видеть косметику друзей)
        if (!module.getName().equals("OnlineSync")) {
            module.setEnabled(false);
            module.toggleAnim = 0.0f;
        }
        MODULES.add(module);
        return module;
    }

    public static void toggle(VisualModule mod) {
        if (mod == null) return;
        mod.toggle();
        if (mod.isEnabled() && mod.getCosmeticSlot() != VisualModule.CosmeticSlot.NONE) {
            for (VisualModule other : MODULES) {
                if (other != mod && other.getCosmeticSlot() == mod.getCosmeticSlot()) {
                    other.setEnabled(false);
                }
            }
        }
    }

    public static void enforceCosmeticSlots() {
        boolean hasHead = false;
        boolean hasWings = false;
        for (VisualModule mod : MODULES) {
            if (!mod.isEnabled()) continue;
            if (mod.getCosmeticSlot() == VisualModule.CosmeticSlot.HEAD) {
                if (hasHead) mod.setEnabled(false);
                else hasHead = true;
            } else if (mod.getCosmeticSlot() == VisualModule.CosmeticSlot.WINGS) {
                if (hasWings) mod.setEnabled(false);
                else hasWings = true;
            }
        }
    }

    public static List<VisualModule> getAll() { return MODULES; }

    public static List<VisualModule> getByCategory(Category category) {
        return MODULES.stream().filter(m -> m.getCategory() == category).toList();
    }

    public static VisualModule get(String name) {
        for (VisualModule module : MODULES) {
            if (module.getName().equalsIgnoreCase(name)) return module;
        }
        return null;
    }

    public static boolean isEnabled(String name) {
        VisualModule m = get(name);
        return m != null && m.isEnabled();
    }
}