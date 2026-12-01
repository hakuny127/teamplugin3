package com.kaiser.teamplugin;

import com.destroystokyo.paper.profile.PlayerProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockState;
import org.bukkit.block.Skull;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class HeadManager {
    public static final int DEFAULT_HEAD_DROP_COOLDOWN_SECONDS = 120; // 기본 2분(120초) 머리 드롭 제한
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public record EnemyHeadInfo(
            UUID victimUuid,
            String victimName,
            String victimTeamName,
            TeamColor victimTeamColor,
            String killerName,
            String killerTeamName,
            TeamColor killerTeamColor,
            String timeStr
    ) {}

    private final NamespacedKey keyVictimUuid;
    private final NamespacedKey keyVictimName;
    private final NamespacedKey keyVictimTeamName;
    private final NamespacedKey keyVictimTeamColor;
    private final NamespacedKey keyKillerName;
    private final NamespacedKey keyKillerTeamName;
    private final NamespacedKey keyKillerTeamColor;
    private final NamespacedKey keyTime;

    private final TeamPlugin plugin;
    private final Map<UUID, Long> headDropBlockedUntil = new ConcurrentHashMap<>();
    private volatile int headDropCooldownSeconds = DEFAULT_HEAD_DROP_COOLDOWN_SECONDS;
    private File settingsFile;
    private FileConfiguration settingsConfig;

    public HeadManager(TeamPlugin plugin) {
        this.plugin = plugin;
        this.keyVictimUuid = new NamespacedKey(plugin, "enemy_head_victim_uuid");
        this.keyVictimName = new NamespacedKey(plugin, "enemy_head_victim_name");
        this.keyVictimTeamName = new NamespacedKey(plugin, "enemy_head_victim_team_name");
        this.keyVictimTeamColor = new NamespacedKey(plugin, "enemy_head_victim_team_color");
        this.keyKillerName = new NamespacedKey(plugin, "enemy_head_killer_name");
        this.keyKillerTeamName = new NamespacedKey(plugin, "enemy_head_killer_team_name");
        this.keyKillerTeamColor = new NamespacedKey(plugin, "enemy_head_killer_team_color");
        this.keyTime = new NamespacedKey(plugin, "enemy_head_time");
        loadSettings();
    }

    public void loadSettings() {
        settingsFile = new File(plugin.getDataFolder(), "head_settings.yml");
        if (!settingsFile.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                settingsFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().warning("head_settings.yml 생성 실패: " + e.getMessage());
            }
        }
        settingsConfig = YamlConfiguration.loadConfiguration(settingsFile);
        this.headDropCooldownSeconds = Math.max(0, Math.min(3600,
                settingsConfig.getInt("head-drop-cooldown-seconds", DEFAULT_HEAD_DROP_COOLDOWN_SECONDS)));
        saveSettings();
    }

    public void saveSettings() {
        if (settingsConfig == null || settingsFile == null) return;
        settingsConfig.set("head-drop-cooldown-seconds", headDropCooldownSeconds);
        try {
            settingsConfig.save(settingsFile);
        } catch (IOException e) {
            plugin.getLogger().warning("head_settings.yml 저장 실패: " + e.getMessage());
        }
    }

    public int getHeadDropCooldownSeconds() {
        return headDropCooldownSeconds;
    }

    public void setHeadDropCooldownSeconds(int seconds) {
        this.headDropCooldownSeconds = Math.max(0, Math.min(3600, seconds));
        if (this.headDropCooldownSeconds == 0) {
            headDropBlockedUntil.clear();
        }
        saveSettings();
    }

    /**
     * 해당 플레이어에게 머리 드롭 차단 쿨타임(기본 2분 = 120초) 적용
     * - 적 머리 사용(만회 나침반 발동) 시 사용자·대상 모두 적용
     * - PvP로 머리가 1회 드롭된 직후 피해자에게도 적용
     */
    public void applyHeadDropCooldown(UUID playerId) {
        if (playerId == null || headDropCooldownSeconds <= 0) return;
        long newUntil = System.currentTimeMillis() + (headDropCooldownSeconds * 1000L);
        headDropBlockedUntil.merge(playerId, newUntil, Math::max);
    }

    public long getHeadDropCooldownRemainingSeconds(UUID playerId) {
        if (playerId == null || headDropCooldownSeconds <= 0) return 0L;
        Long until = headDropBlockedUntil.get(playerId);
        if (until == null) return 0L;
        long remMs = until - System.currentTimeMillis();
        if (remMs <= 0L) {
            headDropBlockedUntil.remove(playerId, until);
            return 0L;
        }
        return (remMs + 999L) / 1000L;
    }

    public boolean isHeadDropBlocked(UUID playerId) {
        return getHeadDropCooldownRemainingSeconds(playerId) > 0L;
    }

    public boolean clearHeadDropCooldown(UUID playerId) {
        if (playerId == null) return false;
        return headDropBlockedUntil.remove(playerId) != null;
    }

    public void clearAllHeadDropCooldowns() {
        headDropBlockedUntil.clear();
    }

    /**
     * PvP 처치 시 적 머리 생성 (무소속 플레이어 포함 안전 처리)
     */
    public ItemStack createEnemyHead(Player victim, TeamData victimTeam, Player killer, TeamData killerTeam) {
        String timeStr = LocalDateTime.now().format(TIME_FMT);
        String vTeamName = victimTeam != null ? victimTeam.getName() : "무소속";
        TeamColor vTeamColor = victimTeam != null ? victimTeam.getColor() : TeamColor.GRAY;
        String kTeamName = killerTeam != null ? killerTeam.getName() : "무소속";
        TeamColor kTeamColor = killerTeam != null ? killerTeam.getColor() : TeamColor.GRAY;

        EnemyHeadInfo info = new EnemyHeadInfo(
                victim.getUniqueId(),
                victim.getName(),
                vTeamName,
                vTeamColor,
                killer.getName(),
                kTeamName,
                kTeamColor,
                timeStr
        );
        return buildEnemyHeadItem(info, victim.getPlayerProfile());
    }

    /**
     * OP 테스트/지급용 적 머리 생성
     */
    public ItemStack createAdminTestHead(Player target, TeamData targetTeam, Player issuer) {
        String timeStr = LocalDateTime.now().format(TIME_FMT);
        String vTeamName = targetTeam != null ? targetTeam.getName() : "무소속";
        TeamColor vTeamColor = targetTeam != null ? targetTeam.getColor() : TeamColor.GRAY;

        EnemyHeadInfo info = new EnemyHeadInfo(
                target.getUniqueId(),
                target.getName(),
                vTeamName,
                vTeamColor,
                issuer.getName(),
                "OP지급",
                TeamColor.GOLD,
                timeStr
        );
        return buildEnemyHeadItem(info, target.getPlayerProfile());
    }

    public ItemStack buildEnemyHeadItem(EnemyHeadInfo info, PlayerProfile profile) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD, 1);
        if (head.getItemMeta() instanceof SkullMeta meta) {
            if (profile != null) {
                meta.setPlayerProfile(profile);
            } else {
                Player online = Bukkit.getPlayer(info.victimUuid());
                if (online != null) {
                    meta.setPlayerProfile(online.getPlayerProfile());
                } else {
                    meta.setPlayerProfile(Bukkit.createProfile(info.victimUuid(), info.victimName()));
                }
            }

            TeamColor vColor = info.victimTeamColor() != null ? info.victimTeamColor() : TeamColor.RED;
            TeamColor kColor = info.killerTeamColor() != null ? info.killerTeamColor() : TeamColor.WHITE;

            meta.displayName(
                    Component.text("[" + info.victimTeamName() + "] ", vColor.getColor())
                            .append(Component.text(info.victimName() + "의 머리", NamedTextColor.WHITE))
                            .decoration(TextDecoration.ITALIC, false)
            );
            meta.lore(List.of(
                    Component.text("• 소속 팀: ", NamedTextColor.GRAY)
                            .append(Component.text("[" + info.victimTeamName() + "]", vColor.getColor()))
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("• 처치자: ", NamedTextColor.GRAY)
                            .append(Component.text("[" + info.killerTeamName() + "] ", kColor.getColor()))
                            .append(Component.text(info.killerName(), NamedTextColor.WHITE))
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("• 처치 일시: " + info.timeStr(), NamedTextColor.DARK_GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("• 허공에 Shift+우클릭: 머리 소비 → 20초 만회 나침반 + 임시 ESP", NamedTextColor.GOLD)
                            .decoration(TextDecoration.ITALIC, false)
            ));

            writeInfoToPdc(meta.getPersistentDataContainer(), info);
            head.setItemMeta(meta);
        }
        return head;
    }

    public boolean isEnemyHead(ItemStack item) {
        if (item == null || item.getType() != Material.PLAYER_HEAD) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        if (meta.getPersistentDataContainer().has(keyVictimUuid, PersistentDataType.STRING)) {
            return true;
        }
        return readLegacyEnemyHead(meta) != null;
    }

    public EnemyHeadInfo readFromItem(ItemStack item) {
        if (item == null || item.getType() != Material.PLAYER_HEAD) return null;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return null;
        EnemyHeadInfo info = readInfoFromPdc(meta.getPersistentDataContainer());
        if (info != null) return info;
        return readLegacyEnemyHead(meta);
    }

    /**
     * 구버전(v1.3~v1.4)에서 드롭된 적 머리도 만회 나침반 및 설치/파괴 보존이 작동하도록 호환 판독
     */
    private EnemyHeadInfo readLegacyEnemyHead(ItemMeta meta) {
        if (!(meta instanceof SkullMeta skullMeta)) return null;
        List<Component> lore = skullMeta.lore();
        if (lore == null || lore.isEmpty()) return null;

        boolean hasTeamLore = false;
        for (Component line : lore) {
            String plain = PlainTextComponentSerializer.plainText().serialize(line);
            if (plain.contains("소속 팀") || plain.contains("처치자")) {
                hasTeamLore = true;
                break;
            }
        }
        if (!hasTeamLore) return null;

        PlayerProfile profile = skullMeta.getPlayerProfile();
        UUID uuid = profile != null ? profile.getId() : null;
        String name = profile != null ? profile.getName() : null;
        if (uuid == null && skullMeta.getOwningPlayer() != null) {
            uuid = skullMeta.getOwningPlayer().getUniqueId();
            if (name == null) name = skullMeta.getOwningPlayer().getName();
        }
        if (uuid == null) return null;
        if (name == null || name.isBlank()) name = "알수없음";

        return new EnemyHeadInfo(uuid, name, "적팀", TeamColor.RED, "알수없음", "팀", TeamColor.WHITE, "");
    }

    public void copyItemToPlacedSkull(ItemStack item, BlockState placedState) {
        if (!(placedState instanceof Skull skull)) return;
        EnemyHeadInfo info = readFromItem(item);
        if (info == null) return;

        writeInfoToPdc(skull.getPersistentDataContainer(), info);
        if (item.getItemMeta() instanceof SkullMeta meta && meta.getPlayerProfile() != null) {
            skull.setPlayerProfile(meta.getPlayerProfile());
        }
        skull.update(true, false);
    }

    public boolean isEnemySkullBlock(BlockState state) {
        if (!(state instanceof Skull skull)) return false;
        return skull.getPersistentDataContainer().has(keyVictimUuid, PersistentDataType.STRING);
    }

    public ItemStack rebuildFromSkullBlock(BlockState state) {
        if (!(state instanceof Skull skull)) return null;
        EnemyHeadInfo info = readInfoFromPdc(skull.getPersistentDataContainer());
        if (info == null) return null;
        return buildEnemyHeadItem(info, skull.getPlayerProfile());
    }

    private void writeInfoToPdc(PersistentDataContainer pdc, EnemyHeadInfo info) {
        pdc.set(keyVictimUuid, PersistentDataType.STRING, info.victimUuid().toString());
        pdc.set(keyVictimName, PersistentDataType.STRING, info.victimName());
        pdc.set(keyVictimTeamName, PersistentDataType.STRING, info.victimTeamName());
        pdc.set(keyVictimTeamColor, PersistentDataType.STRING, info.victimTeamColor().name());
        pdc.set(keyKillerName, PersistentDataType.STRING, info.killerName());
        pdc.set(keyKillerTeamName, PersistentDataType.STRING, info.killerTeamName());
        pdc.set(keyKillerTeamColor, PersistentDataType.STRING, info.killerTeamColor().name());
        pdc.set(keyTime, PersistentDataType.STRING, info.timeStr());
    }

    private EnemyHeadInfo readInfoFromPdc(PersistentDataContainer pdc) {
        String uuidStr = pdc.get(keyVictimUuid, PersistentDataType.STRING);
        if (uuidStr == null) return null;
        UUID victimUuid;
        try {
            victimUuid = UUID.fromString(uuidStr);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        String victimName = pdc.getOrDefault(keyVictimName, PersistentDataType.STRING, "알수없음");
        String victimTeamName = pdc.getOrDefault(keyVictimTeamName, PersistentDataType.STRING, "무소속");
        TeamColor victimTeamColor = TeamColor.parse(pdc.get(keyVictimTeamColor, PersistentDataType.STRING));
        if (victimTeamColor == null) victimTeamColor = TeamColor.GRAY;

        String killerName = pdc.getOrDefault(keyKillerName, PersistentDataType.STRING, "알수없음");
        String killerTeamName = pdc.getOrDefault(keyKillerTeamName, PersistentDataType.STRING, "무소속");
        TeamColor killerTeamColor = TeamColor.parse(pdc.get(keyKillerTeamColor, PersistentDataType.STRING));
        if (killerTeamColor == null) killerTeamColor = TeamColor.GRAY;

        String timeStr = pdc.getOrDefault(keyTime, PersistentDataType.STRING, "");
        return new EnemyHeadInfo(
                victimUuid, victimName, victimTeamName, victimTeamColor,
                killerName, killerTeamName, killerTeamColor, timeStr
        );
    }
}
