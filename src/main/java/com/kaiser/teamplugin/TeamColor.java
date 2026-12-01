package com.kaiser.teamplugin;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.List;

public enum TeamColor {
    RED("빨강", NamedTextColor.RED, Color.fromRGB(255, 85, 85), false),
    GOLD("주황", NamedTextColor.GOLD, Color.fromRGB(255, 170, 0), false),
    YELLOW("노랑", NamedTextColor.YELLOW, Color.fromRGB(255, 255, 85), false),
    GREEN("연두", NamedTextColor.GREEN, Color.fromRGB(85, 255, 85), false),
    DARK_GREEN("초록", NamedTextColor.DARK_GREEN, Color.fromRGB(0, 170, 0), false),
    AQUA("하늘", NamedTextColor.AQUA, Color.fromRGB(85, 255, 255), false),
    DARK_AQUA("청록", NamedTextColor.DARK_AQUA, Color.fromRGB(0, 170, 170), false),
    BLUE("파랑", NamedTextColor.BLUE, Color.fromRGB(85, 85, 255), false),
    LIGHT_PURPLE("분홍", NamedTextColor.LIGHT_PURPLE, Color.fromRGB(255, 85, 255), false),
    DARK_PURPLE("보라", NamedTextColor.DARK_PURPLE, Color.fromRGB(170, 0, 170), false),
    WHITE("하양", NamedTextColor.WHITE, Color.fromRGB(255, 255, 255), false),
    GRAY("회색", NamedTextColor.GRAY, Color.fromRGB(170, 170, 170), false),
    DARK_RED("적붉은색", NamedTextColor.DARK_RED, Color.fromRGB(170, 0, 0), true,
            "적붉은", "진빨강", "검붉은색", "다크레드", "적홍", "크림슨", "crimson");

    private final String koreanName;
    private final NamedTextColor color;
    private final Color bukkitColor;
    private final boolean opOnly;
    private final String[] aliases;

    TeamColor(String koreanName, NamedTextColor color, Color bukkitColor, boolean opOnly, String... aliases) {
        this.koreanName = koreanName;
        this.color = color;
        this.bukkitColor = bukkitColor;
        this.opOnly = opOnly;
        this.aliases = aliases;
    }

    public String getKoreanName() {
        return koreanName;
    }

    public String getDisplayLabel() {
        return opOnly ? koreanName + " [OP]" : koreanName;
    }

    public NamedTextColor getColor() {
        return color;
    }

    public Color getBukkitColor() {
        return bukkitColor;
    }

    public boolean isOpOnly() {
        return opOnly;
    }

    public boolean canUse(CommandSender sender) {
        return !opOnly || (sender != null && sender.isOp());
    }

    public static List<TeamColor> getPublicColors() {
        List<TeamColor> list = new ArrayList<>();
        for (TeamColor tc : values()) {
            if (!tc.opOnly) {
                list.add(tc);
            }
        }
        return list;
    }

    public static List<TeamColor> getAvailableColors(CommandSender sender) {
        List<TeamColor> list = new ArrayList<>();
        for (TeamColor tc : values()) {
            if (tc.canUse(sender)) {
                list.add(tc);
            }
        }
        return list;
    }

    public static TeamColor parse(String input) {
        if (input == null) return null;
        String trimmed = input.trim();
        for (TeamColor tc : values()) {
            if (tc.name().equalsIgnoreCase(trimmed) || tc.koreanName.equalsIgnoreCase(trimmed)) {
                return tc;
            }
            for (String alias : tc.aliases) {
                if (alias.equalsIgnoreCase(trimmed)) {
                    return tc;
                }
            }
        }
        return null;
    }
}
