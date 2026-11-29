package ru.alphavisuals.core;

public enum Category {
    VISUALS("Визуалы"),
    HUD("HUD"),
    UTILITIES("Утилиты"),
    PETS("Питомцы"),
    COSMETICS("Косметика");

    private final String title;

    Category(String title) {
        this.title = title;
    }

    public String getTitle() {
        return title;
    }
}