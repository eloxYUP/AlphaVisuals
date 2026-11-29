package ru.alphavisuals.render;

public class AnimationUtil {
    public static float lerp(float current, float target, float speed) {
        return current + (target - current) * Math.min(1.0f, speed);
    }
}