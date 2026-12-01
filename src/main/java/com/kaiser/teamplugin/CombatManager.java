package com.kaiser.teamplugin;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class CombatManager {
    public static final int DEFAULT_COMBAT_SECONDS = 30;
    public static final int DEFAULT_PENALTY_SECONDS = 20;
    public static final int SLOWNESS_AMPLIFIER = 2; // 구속 III

    private static final Set<String> BLOCKED_ESCAPE_COMMANDS = Set.of(
            "spawn", "home", "homes", "tpa", "tpaccept", "warp", "back",
            "hub", "lobby", "server", "rtp", "wild"
    );

    private static class CombatSession {
        volatile long expiresAt;
        volatile String opponentName;
        final BossBar bossBar;

        CombatSession(long expiresAt, String opponentName, BossBar bossBar) {
            this.expiresAt = expiresAt;
            this.opponentName = opponentName;
            this.bossBar = bossBar;
        }
    }

    private record PendingPenalty(String playerName, String opponentName, long quitTime) {}

    private final TeamPlugin plugin;
    private final Map<UUID, CombatSession> activeCombat = new ConcurrentHashMap<>();
    private final Map<UUID, PendingPenalty> pendingPenalties = new ConcurrentHashMap<>();

    private File dataFile;
    private FileConfiguration dataConfig;

    private volatile boolean enabled = true;
    private volatile int combatSeconds = DEFAULT_COMBAT_SECONDS;
    private volatile int penaltySeconds = DEFAULT_PENALTY_SECONDS;

    public CombatManager(TeamPlugin plugin) {
        this.plugin = plugin;
        load();
    }

    public void load() {
        dataFile = new File(plugin.getDataFolder(), "combat_penalties.yml");
        if (!dataFile.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                dataFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().warning("combat_penalties.yml 생성 실패: " + e.getMessage());
            }
        }
        dataConfig = YamlConfiguration.loadConfiguration(dataFile);
        this.enabled = dataConfig.getBoolean("settings.enabled", true);
        this.combatSeconds = Math.max(5, Math.min(300, dataConfig.getInt("settings.combat-seconds", DEFAULT_COMBAT_SECONDS)));
        this.penaltySeconds = Math.max(5, Math.min(300, dataConfig.getInt("settings.penalty-seconds", DEFAULT_PENALTY_SECONDS)));

        pendingPenalties.clear();
        ConfigurationSection sec = dataConfig.getConfigurationSection("pending-penalties");
        if (sec != null) {
            for (String uuidStr : sec.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(uuidStr);
                    String name = sec.getString(uuidStr + ".name", "알수없음");
                    String opp = sec.getString(uuidStr + ".opponent", "상대");
                    long quitTime = sec.getLong(uuidStr + ".quit-time", System.currentTimeMillis());
                    pendingPenalties.put(uuid, new PendingPenalty(name, opp, quitTime));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        save();
    }

    public void save() {
        if (dataConfig == null || dataFile == null) return;
        dataConfig.set("settings.enabled", enabled);
        dataConfig.set("settings.combat-seconds", combatSeconds);
        dataConfig.set("settings.penalty-seconds", penaltySeconds);

        dataConfig.set("pending-penalties", null);
        for (Map.Entry<UUID, PendingPenalty> entry : pendingPenalties.entrySet()) {
            String path = "pending-penalties." + entry.getKey();
            PendingPenalty pp = entry.getValue();
            dataConfig.set(path + ".name", pp.playerName());
            dataConfig.set(path + ".opponent", pp.opponentName());
            dataConfig.set(path + ".quit-time", pp.quitTime());
        }
        try {
            dataConfig.save(dataFile);
        } catch (IOException e) {
            plugin.getLogger().warning("combat_penalties.yml 저장 실패: " + e.getMessage());
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean toggleEnabled() {
        this.enabled = !this.enabled;
        if (!this.enabled) {
            clearAllActiveCombat();
        }
        save();
        return this.enabled;
    }

    public int getCombatSeconds() {
        return combatSeconds;
    }

    public int getPenaltySeconds() {
        return penaltySeconds;
    }

    public boolean isInCombat(UUID playerId) {
        if (!enabled || playerId == null) return false;
        CombatSession session = activeCombat.get(playerId);
        return session != null && System.currentTimeMillis() < session.expiresAt;
    }

    public long getRemainingSeconds(UUID playerId) {
        CombatSession session = activeCombat.get(playerId);
        if (session == null) return 0L;
        long remMs = session.expiresAt - System.currentTimeMillis();
        if (remMs <= 0L) return 0L;
        return (remMs + 999L) / 1000L;
    }

    public boolean hasPendingPenalty(UUID playerId) {
        return playerId != null && pendingPenalties.containsKey(playerId);
    }

    public boolean clearPendingPenalty(UUID playerId) {
        if (playerId == null) return false;
        boolean removed = pendingPenalties.remove(playerId) != null;
        if (removed) {
            save();
        }
        return removed;
    }

    /**
     * PvP 발생 시 공격자·피해자 양쪽 모두 전투 상태(30초)로 진입/갱신
     */
    public void tagPvp(Player attacker, Player victim) {
        if (!enabled || attacker == null || victim == null) return;
        if (attacker.getUniqueId().equals(victim.getUniqueId())) return;
        if (!attacker.isOnline() || !victim.isOnline()) return;

        TeamManager tm = plugin.getTeamManager();
        if (tm.isOpSpectator(attacker) || tm.isOpSpectator(victim)) return;
        if (attacker.getGameMode() == GameMode.SPECTATOR || victim.getGameMode() == GameMode.SPECTATOR) return;

        tagSinglePlayer(attacker, victim.getName(), true);
        tagSinglePlayer(victim, attacker.getName(), true);
    }

    /**
     * 단일 플레이어를 전투 상태(30초)로 진입 또는 30초로 초기화
     */
    public void tagSinglePlayer(Player player, String opponentName, boolean sendEnterChat) {
        if (!enabled || player == null || !player.isOnline()) return;
        if (plugin.getTeamManager().isOpSpectator(player) || player.getGameMode() == GameMode.SPECTATOR) return;

        long now = System.currentTimeMillis();
        long expiresAt = now + (combatSeconds * 1000L);

        CombatSession existing = activeCombat.get(player.getUniqueId());
        if (existing != null && now < existing.expiresAt) {
            // 이미 전투 중이면 타이머만 다시 30초로 복귀 (채팅 도배 방지)
            existing.expiresAt = expiresAt;
            existing.opponentName = opponentName;
            updateBossBar(existing, combatSeconds);
            return;
        }

        if (existing != null) {
            player.hideBossBar(existing.bossBar);
        }

        BossBar bar = BossBar.bossBar(
                buildBossBarTitle(combatSeconds),
                1.0f,
                BossBar.Color.RED,
                BossBar.Overlay.PROGRESS
        );
        CombatSession session = new CombatSession(expiresAt, opponentName, bar);
        activeCombat.put(player.getUniqueId(), session);
        player.showBossBar(bar);

        if (sendEnterChat) {
            player.sendMessage(plugin.getTeamManager().prefix()
                    .append(Component.text("⚔ [PvP 전투 시작] ", NamedTextColor.RED, TextDecoration.BOLD))
                    .append(Component.text(opponentName + "님과 전투 중입니다! ", NamedTextColor.YELLOW).decoration(TextDecoration.BOLD, false))
                    .append(Component.text(combatSeconds + "초간 서버에서 나가지 마세요! ", NamedTextColor.RED).decoration(TextDecoration.BOLD, false))
                    .append(Component.text("(이탈 시 재접속할 때 구속·실명 패널티 + 전체 채팅에 위치 공개)", NamedTextColor.GRAY).decoration(TextDecoration.BOLD, false)));
        }
    }

    /**
     * 5틱마다 전투 타이머 BossBar 갱신 및 30초 만료 시 전투 상태 해제
     */
    public void tickCombat() {
        if (activeCombat.isEmpty()) return;

        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, CombatSession> entry : new ArrayList<>(activeCombat.entrySet())) {
            UUID playerId = entry.getKey();
            CombatSession session = entry.getValue();
            Player player = Bukkit.getPlayer(playerId);

            if (player == null || !player.isOnline()) {
                activeCombat.remove(playerId);
                continue;
            }

            long remMs = session.expiresAt - now;
            if (remMs <= 0L) {
                activeCombat.remove(playerId);
                player.hideBossBar(session.bossBar);
                player.sendMessage(plugin.getTeamManager().prefix()
                        .append(Component.text("✔ [PvP 종료] ", NamedTextColor.GREEN, TextDecoration.BOLD))
                        .append(Component.text("전투 상태가 해제되었습니다. 이제 안전하게 서버에서 나갈 수 있습니다.", NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false)));
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.4f);
            } else {
                long remSec = (remMs + 999L) / 1000L;
                float progress = Math.max(0.0f, Math.min(1.0f, (float) remMs / (combatSeconds * 1000.0f)));
                session.bossBar.name(buildBossBarTitle(remSec));
                session.bossBar.progress(progress);
            }
        }
    }

    private void updateBossBar(CombatSession session, long remSec) {
        session.bossBar.name(buildBossBarTitle(remSec));
        session.bossBar.progress(1.0f);
    }

    private Component buildBossBarTitle(long remSec) {
        return Component.text("⚔ PvP 전투 중! 서버에서 나가지 마세요! — ", NamedTextColor.RED, TextDecoration.BOLD)
                .append(Component.text(remSec + "초 남음", NamedTextColor.YELLOW, TextDecoration.BOLD))
                .append(Component.text(" (이탈 시 구속·실명·위치 공개)", NamedTextColor.GRAY).decoration(TextDecoration.BOLD, false));
    }

    /**
     * 사망 등으로 전투 상태를 패널티 없이 정상 해제
     */
    public void clearCombat(Player player, boolean notify) {
        if (player == null) return;
        CombatSession session = activeCombat.remove(player.getUniqueId());
        if (session != null) {
            player.hideBossBar(session.bossBar);
            if (notify && player.isOnline()) {
                player.sendMessage(plugin.getTeamManager().prefix()
                        .append(Component.text("전투 상태가 해제되었습니다.", NamedTextColor.GREEN)));
            }
        }
    }

    public void clearAllActiveCombat() {
        for (Map.Entry<UUID, CombatSession> entry : new ArrayList<>(activeCombat.entrySet())) {
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p != null && p.isOnline()) {
                p.hideBossBar(entry.getValue().bossBar);
            }
        }
        activeCombat.clear();
    }

    /**
     * PvP 전투 도중 도주용 텔레포트/로비 명령어 차단 (일반 유저)
     */
    public boolean isBlockedEscapeCommand(Player player, String rawMessage) {
        if (!enabled || player == null || player.isOp()) return false;
        if (!isInCombat(player.getUniqueId())) return false;
        if (rawMessage == null || !rawMessage.startsWith("/")) return false;

        String cmdLine = rawMessage.substring(1).trim();
        if (cmdLine.isEmpty()) return false;
        String baseCmd = cmdLine.split("\s+")[0].toLowerCase(Locale.ROOT);
        int colonIdx = baseCmd.indexOf(':');
        if (colonIdx >= 0 && colonIdx < baseCmd.length() - 1) {
            baseCmd = baseCmd.substring(colonIdx + 1);
        }
        return BLOCKED_ESCAPE_COMMANDS.contains(baseCmd);
    }

    /**
     * PvP 전투 중 서버 퇴장 감지 -> 재접속 패널티 영구 기록 & 전체 경고 방송
     */
    public void handlePlayerQuit(Player player) {
        if (player == null) return;
        CombatSession session = activeCombat.remove(player.getUniqueId());
        if (session == null) return;

        player.hideBossBar(session.bossBar);

        if (!enabled) return;
        if (Bukkit.isStopping()) return;
        if (player.isDead()) return;
        if (plugin.getTeamManager().isOpSpectator(player)) return;
        if (System.currentTimeMillis() >= session.expiresAt) return;

        // 전투 중 이탈 확정 -> combat_penalties.yml에 즉시 영구 저장
        pendingPenalties.put(
                player.getUniqueId(),
                new PendingPenalty(player.getName(), session.opponentName, System.currentTimeMillis())
        );
        save();

        TeamData team = plugin.getTeamManager().getPlayerTeam(player.getUniqueId());
        Component nameComp = team != null
                ? Component.text("[" + team.getName() + "] " + player.getName(), team.getColor().getColor())
                : Component.text(player.getName(), NamedTextColor.WHITE);

        Bukkit.broadcast(plugin.getTeamManager().prefix()
                .append(Component.text("⚠ [PvP 이탈] ", NamedTextColor.DARK_RED, TextDecoration.BOLD))
                .append(nameComp.decoration(TextDecoration.BOLD, false))
                .append(Component.text("님이 PvP 도중 서버에서 나갔습니다! ", NamedTextColor.RED).decoration(TextDecoration.BOLD, false))
                .append(Component.text("(재접속 시 구속·실명 패널티 및 위치 공개 예정)", NamedTextColor.YELLOW).decoration(TextDecoration.BOLD, false)));
    }

    /**
     * PvP 이탈자가 서버에 재접속했을 때:
     * 1) 구속 III + 실명 패널티 적용
     * 2) 현재 차원 및 정확한 좌표(X, Y, Z)를 서버 전체 채팅에 공개
     * 3) 패널티 회피용 즉시 재이탈 방지를 위해 30초 전투 상태 재적용
     */
    public void handlePlayerJoin(Player player) {
        if (player == null) return;
        PendingPenalty penalty = pendingPenalties.remove(player.getUniqueId());
        if (penalty == null) return;

        save();

        UUID playerId = player.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player online = Bukkit.getPlayer(playerId);
            if (online == null || !online.isOnline()) return;

            int durationTicks = penaltySeconds * 20;
            online.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, durationTicks, SLOWNESS_AMPLIFIER, false, true, true));
            online.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, durationTicks, 0, false, true, true));

            Location loc = online.getLocation();
            String worldLabel = CompassManager.formatWorldName(loc.getWorld());
            String coordStr = String.format("%s (X: %d, Y: %d, Z: %d)",
                    worldLabel, loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());

            TeamData team = plugin.getTeamManager().getPlayerTeam(online.getUniqueId());
            Component nameComp = team != null
                    ? Component.text("[" + team.getName() + "] " + online.getName(), team.getColor().getColor())
                    : Component.text(online.getName(), NamedTextColor.WHITE);

            Bukkit.broadcast(plugin.getTeamManager().prefix()
                    .append(Component.text("🚨 [PvP 이탈 패널티] ", NamedTextColor.DARK_RED, TextDecoration.BOLD))
                    .append(nameComp.decoration(TextDecoration.BOLD, false))
                    .append(Component.text("님이 재접속했습니다! ", NamedTextColor.RED).decoration(TextDecoration.BOLD, false))
                    .append(Component.text("(구속 III · 실명 " + penaltySeconds + "초 적용)", NamedTextColor.YELLOW).decoration(TextDecoration.BOLD, false)));

            Bukkit.broadcast(plugin.getTeamManager().prefix()
                    .append(Component.text("📍 이탈자 위치 공개: ", NamedTextColor.GOLD, TextDecoration.BOLD))
                    .append(nameComp.decoration(TextDecoration.BOLD, false))
                    .append(Component.text(" → ", NamedTextColor.GRAY).decoration(TextDecoration.BOLD, false))
                    .append(Component.text(coordStr, NamedTextColor.AQUA, TextDecoration.BOLD)));

            online.sendMessage(plugin.getTeamManager().prefix()
                    .append(Component.text("⛔ PvP 중 서버에서 나간 패널티로 구속 III, 실명(" + penaltySeconds
                            + "초)이 적용되었으며 현재 좌표가 전체 채팅에 공개되었습니다!", NamedTextColor.RED)));
            online.playSound(online.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.7f, 1.0f);

            for (Player other : Bukkit.getOnlinePlayers()) {
                if (!other.getUniqueId().equals(online.getUniqueId())) {
                    other.playSound(other.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.5f);
                }
            }

            // 재접속 직후 다시 도망가는 꼼수 방지를 위해 30초 전투 상태 재부여
            if (enabled) {
                tagSinglePlayer(online, "PvP 이탈 패널티", false);
            }
        }, 10L);
    }

    public void shutdown() {
        clearAllActiveCombat();
        save();
    }
}
