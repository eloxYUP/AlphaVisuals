package ru.alphavisuals.theme;

public class ThemeManager {
    public static class Theme {
        public final int accent = 0xFFF472B6;      // Розовый акцент
        public final int background = 0xFF140D13;  // Полностью непрозрачный тёмный фон
        public final int card = 0xFF1E141D;        // Полностью непрозрачные карточки
        public final int border = 0xFF4D2944;      // Розоватая обводка
    }

    private static final Theme PINK_THEME = new Theme();

    public static Theme getCurrent() {
        return PINK_THEME;
    }
}