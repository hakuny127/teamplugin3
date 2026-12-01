package com.kaiser.teamplugin;

import org.bukkit.entity.Player;

public interface EspManager {
    boolean isActive();
    void registerPlayer(Player player);
    void unregisterPlayer(Player player);
    void updateGlow(Player viewer, Player target);
    void refreshViewer(Player viewer);
    void refreshForPlayer(Player player);
    void refreshAll();
    void shutdown();

    class Disabled implements EspManager {
        @Override public boolean isActive() { return false; }
        @Override public void registerPlayer(Player player) {}
        @Override public void unregisterPlayer(Player player) {}
        @Override public void updateGlow(Player viewer, Player target) {}
        @Override public void refreshViewer(Player viewer) {}
        @Override public void refreshForPlayer(Player player) {}
        @Override public void refreshAll() {}
        @Override public void shutdown() {}
    }
}
