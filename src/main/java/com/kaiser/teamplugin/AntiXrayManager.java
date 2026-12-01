package com.kaiser.teamplugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachment;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class AntiXrayManager {
    private static final String PAPER_BYPASS_PERM = "paper.antixray.bypass";
    private static final String OREBFUSCATOR_BYPASS_PERM = "orebfuscator.bypass";

    public record PaperAntiXrayStatus(
            boolean configExists,
            boolean enabled,
            boolean usePermission,
            int engineMode,
            int maxBlockHeight
    ) {}

    private final TeamPlugin plugin;
    private final Set<UUID> bypassEnabledOps = ConcurrentHashMap.newKeySet();
    private final Map<UUID, PermissionAttachment> attachments = new ConcurrentHashMap<>();

    private File dataFile;
    private FileConfiguration dataConfig;

    // 서버가 부팅될 시점에 이미 Paper의 use-permission: true 가 로드되어 있었는지 기록
    private final boolean usePermissionActiveAtBoot;
    private volatile boolean restartRequiredForConfig = false;

    public AntiXrayManager(TeamPlugin plugin) {
        this.plugin = plugin;
        load();

        PaperAntiXrayStatus bootStatus = readPaperConfigStatus();
        this.usePermissionActiveAtBoot = bootStatus.configExists() && bootStatus.usePermission();

        // 서버 실행 시 config/paper-world-defaults.yml 및 월드별 paper-world.yml 의 use-permission: true 자동 점검/설정
        if (bootStatus.configExists() && !bootStatus.usePermission()) {
            boolean updated = enablePaperUsePermissionInConfig();
            if (updated) {
                this.restartRequiredForConfig = true;
                plugin.getLogger().warning("========================================================");
                plugin.getLogger().warning("[Anti-Xray] config/paper-world-defaults.yml 의 use-permission 을 true 로 자동 설정했습니다!");
                plugin.getLogger().warning("[Anti-Xray] OP 전용 Anti-Xray 해제가 전 높이(Y=-64~320)에서 완벽히 작동하려면");
                plugin.getLogger().warning("[Anti-Xray] 서버를 1회 재시작(stop -> start.bat) 해주세요!");
                plugin.getLogger().warning("========================================================");
            }
        } else if (bootStatus.configExists()) {
            // 월드별 개별 paper-world.yml 에 use-permission: false 가 남아있지 않도록 점검
            if (ensurePerWorldUsePermission()) {
                this.restartRequiredForConfig = true;
            }
        }

        for (Player p : Bukkit.getOnlinePlayers()) {
            syncPlayerPermission(p);
        }
    }

    public void load() {
        dataFile = new File(plugin.getDataFolder(), "antixray_op.yml");
        if (!dataFile.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                dataFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().warning("antixray_op.yml 생성 실패: " + e.getMessage());
            }
        }
        dataConfig = YamlConfiguration.loadConfiguration(dataFile);
        bypassEnabledOps.clear();
        for (String uuidStr : dataConfig.getStringList("bypass-ops")) {
            try {
                bypassEnabledOps.add(UUID.fromString(uuidStr));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public void save() {
        if (dataConfig == null || dataFile == null) return;
        List<String> list = new ArrayList<>();
        for (UUID uuid : bypassEnabledOps) {
            list.add(uuid.toString());
        }
        dataConfig.set("bypass-ops", list);
        try {
            dataConfig.save(dataFile);
        } catch (IOException e) {
            plugin.getLogger().warning("antixray_op.yml 저장 실패: " + e.getMessage());
        }
    }

    public boolean isBypassEnabled(Player player) {
        return player != null && player.isOp() && bypassEnabledOps.contains(player.getUniqueId());
    }

    public boolean isUsePermissionActiveAtBoot() {
        return usePermissionActiveAtBoot;
    }

    public boolean isRestartRequiredForConfig() {
        return restartRequiredForConfig || !usePermissionActiveAtBoot;
    }

    /**
     * OP 전용 Anti-Xray 해제 토글 (일반 유저는 절대 사용 불가)
     */
    public boolean toggleBypass(Player player) {
        if (player == null || !player.isOp()) return false;

        boolean nowEnabled;
        if (bypassEnabledOps.contains(player.getUniqueId())) {
            bypassEnabledOps.remove(player.getUniqueId());
            nowEnabled = false;
        } else {
            bypassEnabledOps.add(player.getUniqueId());
            nowEnabled = true;
        }

        save();
        syncPlayerPermission(player);
        refreshViewForOp(player);
        return nowEnabled;
    }

    /**
     * 모든 접속 플레이어에게 Anti-Xray 우회 권한을 엄격하게 동기화:
     * - 일반 유저(비 OP) : 무조건 paper.antixray.bypass = false 강제 부여 (절대 우회 불가!)
     * - OP + 해제 ON     : paper.antixray.bypass = true (전 높이·전 차원 Anti-Xray 완전 해제)
     * - OP + 해제 OFF    : paper.antixray.bypass = false (OP도 Anti-Xray 정상 적용)
     *
     * PlayerLoginEvent(LOWEST) 시점에도 호출하여 첫 청크가 전송되기 전에 권한이 확정되도록 보장합니다.
     */
    public void syncPlayerPermission(Player player) {
        if (player == null) return;

        boolean allowBypass = false;
        if (!player.isOp()) {
            if (bypassEnabledOps.remove(player.getUniqueId())) {
                save();
            }
        } else {
            allowBypass = bypassEnabledOps.contains(player.getUniqueId());
        }

        PermissionAttachment att = attachments.computeIfAbsent(
                player.getUniqueId(),
                id -> player.addAttachment(plugin)
        );
        att.setPermission(PAPER_BYPASS_PERM, allowBypass);
        att.setPermission(OREBFUSCATOR_BYPASS_PERM, allowBypass);
        player.recalculatePermissions();
    }

    public void cleanupAttachment(Player player) {
        if (player == null) return;
        PermissionAttachment att = attachments.remove(player.getUniqueId());
        if (att != null) {
            try {
                player.removeAttachment(att);
                player.recalculatePermissions();
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    /**
     * 주기적 감사:
     * - 온라인 중 /deop 된 유저가 우회 권한을 유지하지 못하도록 즉시 차단
     * - 일반 유저가 다른 플러그인 등으로 paper.antixray.bypass 를 얻지 못하도록 강제 false 유지
     */
    public void auditOnlinePlayers() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.isOp()) {
                boolean hadPerm = p.hasPermission(PAPER_BYPASS_PERM) || bypassEnabledOps.contains(p.getUniqueId());
                if (hadPerm || !attachments.containsKey(p.getUniqueId())) {
                    syncPlayerPermission(p);
                    if (hadPerm) {
                        refreshChunksForPlayer(p);
                    }
                }
            } else {
                boolean expected = bypassEnabledOps.contains(p.getUniqueId());
                if (p.hasPermission(PAPER_BYPASS_PERM) != expected || !attachments.containsKey(p.getUniqueId())) {
                    syncPlayerPermission(p);
                }
            }
        }
    }

    public void shutdown() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            cleanupAttachment(p);
        }
        attachments.clear();
        save();
    }

    /**
     * OP가 토글했을 때 시야 청크를 최대한 즉시 재전송:
     * 1) sendViewDistance 를 2로 잠시 낮췄다 5틱 뒤 기본값(-1)으로 복구해 외곽 청크 재전송 유도
     * 2) 바로 주변 청크 refreshChunk 호출
     */
    public void refreshViewForOp(Player op) {
        if (op == null || !op.isOnline() || !op.isOp()) return;
        refreshChunksForPlayer(op);
    }

    @SuppressWarnings("deprecation")
    private void refreshChunksForPlayer(Player player) {
        if (player == null || !player.isOnline()) return;

        World world = player.getWorld();
        Chunk center = player.getLocation().getChunk();
        int cx = center.getX();
        int cz = center.getZ();

        int refreshRadius = 4;
        for (int dx = -refreshRadius; dx <= refreshRadius; dx++) {
            for (int dz = -refreshRadius; dz <= refreshRadius; dz++) {
                if (world.isChunkLoaded(cx + dx, cz + dz)) {
                    world.refreshChunk(cx + dx, cz + dz);
                }
            }
        }

        // 외곽 청크를 Paper가 새 권한 기준으로 재전송하도록 sendViewDistance 리바운드
        try {
            player.setSendViewDistance(2);
            UUID playerId = player.getUniqueId();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Player live = Bukkit.getPlayer(playerId);
                if (live != null && live.isOnline()) {
                    live.setSendViewDistance(-1);
                }
            }, 5L);
        } catch (IllegalArgumentException | UnsupportedOperationException ignored) {
        }
    }

    public void onOpWorldChange(Player player) {
        if (player == null || !player.isOnline()) return;
        syncPlayerPermission(player);
    }

    // --- Paper config/paper-world-defaults.yml 상태 확인 및 use-permission 자동 활성화 ---

    public File getPaperWorldDefaultsFile() {
        return new File(Bukkit.getWorldContainer(), "config/paper-world-defaults.yml");
    }

    public PaperAntiXrayStatus readPaperConfigStatus() {
        File f = getPaperWorldDefaultsFile();
        if (!f.exists()) {
            return new PaperAntiXrayStatus(false, false, false, 1, 64);
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(f);
        boolean enabled = yml.getBoolean("anticheat.anti-xray.enabled", false);
        boolean usePerm = yml.getBoolean("anticheat.anti-xray.use-permission", false);
        int engineMode = yml.getInt("anticheat.anti-xray.engine-mode", 1);
        int maxBlockHeight = yml.getInt("anticheat.anti-xray.max-block-height", 64);
        return new PaperAntiXrayStatus(true, enabled, usePerm, engineMode, maxBlockHeight);
    }

    /**
     * config/paper-world-defaults.yml 및 월드별 paper-world.yml 의
     * anticheat.anti-xray.use-permission 을 true 로 안전하게 변경 (주석/포맷 보존)
     */
    public boolean enablePaperUsePermissionInConfig() {
        File f = getPaperWorldDefaultsFile();
        if (!f.exists()) return false;

        boolean changedMain = enableUsePermissionInSingleFile(f, true);
        boolean changedPerWorld = ensurePerWorldUsePermission();
        if (changedMain || changedPerWorld) {
            this.restartRequiredForConfig = true;
        }
        return changedMain || changedPerWorld || readPaperConfigStatus().usePermission();
    }

    /**
     * Paper Anti-Xray 전 높이 강력 차단 + OP 전용 우회 원클릭 설정:
     * enabled: true, engine-mode: 2, max-block-height: 320, use-permission: true
     */
    public boolean applyFullAntiXrayPresetInConfig() {
        File f = getPaperWorldDefaultsFile();
        if (!f.exists()) return false;

        boolean changed = false;
        changed |= setAntiXrayKeyInSingleFile(f, "enabled", "true", true);
        changed |= setAntiXrayKeyInSingleFile(f, "engine-mode", "2", true);
        changed |= setAntiXrayKeyInSingleFile(f, "max-block-height", "320", true);
        changed |= setAntiXrayKeyInSingleFile(f, "use-permission", "true", true);

        for (World world : Bukkit.getWorlds()) {
            File perWorld = new File(world.getWorldFolder(), "paper-world.yml");
            if (perWorld.exists()) {
                changed |= setAntiXrayKeyInSingleFile(perWorld, "use-permission", "true", false);
                changed |= setAntiXrayKeyInSingleFile(perWorld, "max-block-height", "320", false);
            }
        }
        if (changed) {
            this.restartRequiredForConfig = true;
        }
        PaperAntiXrayStatus st = readPaperConfigStatus();
        return changed || (st.enabled() && st.usePermission() && st.maxBlockHeight() >= 320);
    }

    private boolean setAntiXrayKeyInSingleFile(File f, String key, String value, boolean insertIfMissing) {
        try {
            List<String> lines = new ArrayList<>(Files.readAllLines(f.toPath(), StandardCharsets.UTF_8));
            boolean inAntiXray = false;
            int antiXrayLineIdx = -1;
            int antiXrayIndent = -1;
            int childIndent = -1;
            boolean foundKey = false;
            boolean changed = false;

            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;

                int indent = countLeadingSpaces(line);
                if (!inAntiXray) {
                    if (trimmed.equals("anti-xray:")) {
                        inAntiXray = true;
                        antiXrayLineIdx = i;
                        antiXrayIndent = indent;
                    }
                } else {
                    if (indent <= antiXrayIndent) {
                        break;
                    }
                    if (childIndent == -1) {
                        childIndent = indent;
                    }
                    if (trimmed.startsWith(key + ":")) {
                        foundKey = true;
                        String targetLine = line.substring(0, indent) + key + ": " + value;
                        if (!trimmed.equals(key + ": " + value)) {
                            lines.set(i, targetLine);
                            changed = true;
                        }
                        break;
                    }
                }
            }

            if (!foundKey && insertIfMissing && antiXrayLineIdx >= 0) {
                int pad = childIndent > antiXrayIndent ? childIndent : antiXrayIndent + 2;
                lines.add(antiXrayLineIdx + 1, " ".repeat(pad) + key + ": " + value);
                changed = true;
            }

            if (changed) {
                Files.write(f.toPath(), lines, StandardCharsets.UTF_8);
            }
            return changed;
        } catch (IOException e) {
            plugin.getLogger().warning(f.getName() + " (" + key + ") 수정 실패: " + e.getMessage());
            return false;
        }
    }

    private boolean ensurePerWorldUsePermission() {
        boolean anyChanged = false;
        for (World world : Bukkit.getWorlds()) {
            File perWorld = new File(world.getWorldFolder(), "paper-world.yml");
            if (perWorld.exists()) {
                if (enableUsePermissionInSingleFile(perWorld, false)) {
                    anyChanged = true;
                }
            }
        }
        return anyChanged;
    }

    private boolean enableUsePermissionInSingleFile(File f, boolean insertIfMissing) {
        try {
            List<String> lines = new ArrayList<>(Files.readAllLines(f.toPath(), StandardCharsets.UTF_8));
            boolean inAntiXray = false;
            int antiXrayLineIdx = -1;
            int antiXrayIndent = -1;
            int childIndent = -1;
            boolean foundKey = false;
            boolean changed = false;

            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;

                int indent = countLeadingSpaces(line);
                if (!inAntiXray) {
                    if (trimmed.equals("anti-xray:")) {
                        inAntiXray = true;
                        antiXrayLineIdx = i;
                        antiXrayIndent = indent;
                    }
                } else {
                    if (indent <= antiXrayIndent) {
                        break;
                    }
                    if (childIndent == -1) {
                        childIndent = indent;
                    }
                    if (trimmed.startsWith("use-permission:")) {
                        foundKey = true;
                        if (!trimmed.equals("use-permission: true")) {
                            lines.set(i, line.substring(0, indent) + "use-permission: true");
                            changed = true;
                        }
                        break;
                    }
                }
            }

            if (!foundKey && insertIfMissing && antiXrayLineIdx >= 0) {
                int pad = childIndent > antiXrayIndent ? childIndent : antiXrayIndent + 2;
                lines.add(antiXrayLineIdx + 1, " ".repeat(pad) + "use-permission: true");
                changed = true;
            }

            if (changed) {
                Files.write(f.toPath(), lines, StandardCharsets.UTF_8);
            }
            return changed;
        } catch (IOException e) {
            plugin.getLogger().warning(f.getName() + " 수정 실패: " + e.getMessage());
            return false;
        }
    }

    private int countLeadingSpaces(String s) {
        int i = 0;
        while (i < s.length() && s.charAt(i) == ' ') i++;
        return i;
    }

    public void sendStatusFeedback(Player op, boolean nowEnabled) {
        PaperAntiXrayStatus status = readPaperConfigStatus();
        op.sendMessage(plugin.getTeamManager().prefix().append(Component.text(
                nowEnabled
                        ? "⛏ [OP] Anti-Xray 해제(OP 전용): ON (일반 유저는 무조건 Anti-Xray 적용)"
                        : "⛏ [OP] Anti-Xray 해제(OP 전용): OFF (OP도 Anti-Xray 정상 적용)",
                nowEnabled ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));

        if (nowEnabled) {
            if (!usePermissionActiveAtBoot) {
                if (!status.usePermission()) {
                    enablePaperUsePermissionInConfig();
                }
                op.sendMessage(plugin.getTeamManager().prefix().append(Component.text(
                        "⚠ Paper 설정(use-permission: true)이 방금 적용되었습니다. 서버를 1회 재시작(stop -> start.bat)해야 지하(Y="
                                + status.maxBlockHeight() + " 이하)까지 가짜 광물이 완전히 사라집니다!",
                        NamedTextColor.RED)));
            } else {
                op.sendMessage(plugin.getTeamManager().prefix().append(Component.text(
                        "ℹ 이미 로드된 발밑 청크에 가짜 광물이 남아있다면 서버에 1회 재접속하거나 3청크 이상 이동하면 즉시 사라집니다.",
                        NamedTextColor.AQUA)));
            }
        }
    }
}
