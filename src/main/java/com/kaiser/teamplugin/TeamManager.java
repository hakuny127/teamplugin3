package com.kaiser.teamplugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class TeamManager {
    private final TeamPlugin plugin;
    private final Map<String, TeamData> teamsById = new ConcurrentHashMap<>();
    private final Map<UUID, String> playerTeamIdMap = new ConcurrentHashMap<>();
    private final Map<UUID, String> pendingInvites = new ConcurrentHashMap<>();
    private final Map<String, List<UUID>> pendingJoinRequests = new ConcurrentHashMap<>();
    private final Set<UUID> espDisabledPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> teamChatPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> opSpectatorPlayers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, String> opChatTargetTeamMap = new ConcurrentHashMap<>();

    // 서버 전역 설정 (OP 관리자 패널에서 ON/OFF 가능, teams.yml 저장)
    private volatile boolean enemyHeadDropEnabled = true;
    private volatile boolean serverTeamLocked = false;

    private File dataFile;
    private FileConfiguration dataConfig;

    public TeamManager(TeamPlugin plugin) {
        this.plugin = plugin;
        loadTeams();
    }

    public void loadTeams() {
        dataFile = new File(plugin.getDataFolder(), "teams.yml");
        if (!dataFile.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                dataFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().warning("teams.yml 생성 실패: " + e.getMessage());
            }
        }
        dataConfig = YamlConfiguration.loadConfiguration(dataFile);
        teamsById.clear();
        playerTeamIdMap.clear();
        pendingJoinRequests.clear();

        this.enemyHeadDropEnabled = dataConfig.getBoolean("settings.enemy-head-drop", true);
        this.serverTeamLocked = dataConfig.getBoolean("settings.server-team-locked", false);

        ConfigurationSection section = dataConfig.getConfigurationSection("teams");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                String name = section.getString(id + ".name", "Team");
                String colorStr = section.getString(id + ".color", "AQUA");
                String leaderStr = section.getString(id + ".leader");
                boolean open = section.getBoolean(id + ".open", true);
                boolean ffProtected = section.getBoolean(id + ".friendly-fire-protected", true);
                int maxMembers = section.getInt(id + ".max-members", TeamData.DEFAULT_MAX_MEMBERS);
                List<String> memberStrs = section.getStringList(id + ".members");

                if (leaderStr == null) continue;
                UUID leaderId;
                try {
                    leaderId = UUID.fromString(leaderStr);
                } catch (IllegalArgumentException ex) {
                    plugin.getLogger().warning("teams.yml 손상된 팀장 UUID 건너뜀 (team=" + id + "): " + leaderStr);
                    continue;
                }
                TeamColor color = TeamColor.parse(colorStr);
                if (color == null) color = TeamColor.AQUA;

                int safeMax = Math.max(maxMembers, Math.max(1, memberStrs.size()));
                TeamData data = new TeamData(id, name, color, leaderId, open, ffProtected, safeMax);
                for (String mStr : memberStrs) {
                    try {
                        UUID mId = UUID.fromString(mStr);
                        data.addMember(mId);
                        playerTeamIdMap.put(mId, id);
                    } catch (IllegalArgumentException ex) {
                        plugin.getLogger().warning("teams.yml 손상된 팀원 UUID 건너뜀 (team=" + id + "): " + mStr);
                    }
                }
                playerTeamIdMap.put(leaderId, id);
                teamsById.put(id, data);
                syncScoreboardTeam(data);
            }
        }

        for (Player p : Bukkit.getOnlinePlayers()) {
            syncPlayerVisuals(p);
        }
    }

    public void saveTeams() {
        if (dataConfig == null || dataFile == null) return;
        dataConfig.set("settings.enemy-head-drop", enemyHeadDropEnabled);
        dataConfig.set("settings.server-team-locked", serverTeamLocked);
        dataConfig.set("teams", null);

        for (TeamData data : getAllTeams()) {
            String path = "teams." + data.getId();
            dataConfig.set(path + ".name", data.getName());
            dataConfig.set(path + ".color", data.getColor().name());
            dataConfig.set(path + ".leader", data.getLeader().toString());
            dataConfig.set(path + ".open", data.isOpen());
            dataConfig.set(path + ".friendly-fire-protected", data.isFriendlyFireProtected());
            dataConfig.set(path + ".max-members", data.getMaxMembers());
            List<String> members = new ArrayList<>();
            for (UUID uuid : data.getMembers()) {
                members.add(uuid.toString());
            }
            dataConfig.set(path + ".members", members);
        }

        try {
            dataConfig.save(dataFile);
        } catch (IOException e) {
            plugin.getLogger().warning("teams.yml 저장 실패: " + e.getMessage());
        }
    }

    // --- 서버 전역 설정 ---

    public boolean isEnemyHeadDropEnabled() {
        return enemyHeadDropEnabled;
    }

    public boolean toggleEnemyHeadDrop() {
        this.enemyHeadDropEnabled = !this.enemyHeadDropEnabled;
        saveTeams();
        return this.enemyHeadDropEnabled;
    }

    public boolean isServerTeamLocked() {
        return serverTeamLocked;
    }

    public boolean toggleServerTeamLocked() {
        this.serverTeamLocked = !this.serverTeamLocked;
        saveTeams();
        return this.serverTeamLocked;
    }

    public boolean isBlockedByServerLock(Player player) {
        return serverTeamLocked && (player == null || !player.isOp());
    }

    // --- 팀 조회 ---

    public List<TeamData> getAllTeams() {
        List<TeamData> list = new ArrayList<>(teamsById.values());
        list.sort(Comparator.comparing(TeamData::getName, String.CASE_INSENSITIVE_ORDER));
        return list;
    }

    public TeamData getTeamById(String id) {
        return id == null ? null : teamsById.get(id);
    }

    public TeamData getTeamByName(String name) {
        if (name == null) return null;
        String trimmed = name.trim();
        for (TeamData data : teamsById.values()) {
            if (data.getName().equalsIgnoreCase(trimmed)) {
                return data;
            }
        }
        return null;
    }

    public TeamData getPlayerTeam(UUID uuid) {
        String id = playerTeamIdMap.get(uuid);
        return id == null ? null : teamsById.get(id);
    }

    public boolean hasTeam(UUID uuid) {
        return playerTeamIdMap.containsKey(uuid);
    }

    public boolean areSameTeam(UUID p1, UUID p2) {
        if (p1 == null || p2 == null || p1.equals(p2)) return false;
        String t1 = playerTeamIdMap.get(p1);
        String t2 = playerTeamIdMap.get(p2);
        return t1 != null && t1.equals(t2);
    }

    public boolean areEnemyTeams(UUID p1, UUID p2) {
        if (p1 == null || p2 == null || p1.equals(p2)) return false;
        String t1 = playerTeamIdMap.get(p1);
        String t2 = playerTeamIdMap.get(p2);
        return t1 != null && t2 != null && !t1.equals(t2);
    }

    // --- 팀 생성 / 설정 변경 / 정원 변경 / 해체 ---

    public TeamData createTeam(String name, TeamColor color, boolean open, boolean friendlyFireProtected, int maxMembers, Player creator) {
        String cleanName = name.trim();
        if (cleanName.isEmpty() || cleanName.length() > 16) return null;
        if (hasTeam(creator.getUniqueId())) return null;
        if (getTeamByName(cleanName) != null) return null;
        if (color != null && color.isOpOnly() && !creator.isOp()) return null;

        int safeMax = Math.max(TeamData.MIN_MAX_MEMBERS, Math.min(TeamData.MAX_ALLOWED_MEMBERS, maxMembers));
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        TeamData data = new TeamData(id, cleanName, color != null ? color : TeamColor.AQUA,
                creator.getUniqueId(), open, friendlyFireProtected, safeMax);
        teamsById.put(id, data);
        playerTeamIdMap.put(creator.getUniqueId(), id);
        removeAllJoinRequestsFrom(creator.getUniqueId());

        syncScoreboardTeam(data);
        syncPlayerVisuals(creator);
        saveTeams();
        refreshEspAll();
        return data;
    }

    public boolean renameTeam(TeamData team, String newName) {
        String cleanName = newName.trim();
        if (cleanName.isEmpty() || cleanName.length() > 16) return false;
        TeamData existing = getTeamByName(cleanName);
        if (existing != null && !existing.getId().equals(team.getId())) return false;

        team.setName(cleanName);
        syncScoreboardTeam(team);
        for (UUID memberId : team.getMembers()) {
            Player p = Bukkit.getPlayer(memberId);
            if (p != null) {
                syncPlayerVisuals(p);
            }
        }
        saveTeams();
        return true;
    }

    public void setTeamColor(TeamData team, TeamColor color) {
        team.setColor(color);
        syncScoreboardTeam(team);
        for (UUID memberId : team.getMembers()) {
            Player p = Bukkit.getPlayer(memberId);
            if (p != null) {
                syncPlayerVisuals(p);
            }
        }
        saveTeams();
        refreshEspAll();
    }

    public void setTeamOpen(TeamData team, boolean open) {
        team.setOpen(open);
        saveTeams();
    }

    public boolean setTeamMaxMembers(TeamData team, int newMax) {
        if (team == null) return false;
        if (newMax < TeamData.MIN_MAX_MEMBERS || newMax > TeamData.MAX_ALLOWED_MEMBERS) return false;
        if (newMax < team.getMembers().size()) return false;
        team.setMaxMembers(newMax);
        saveTeams();
        return true;
    }

    public boolean toggleFriendlyFireProtected(TeamData team) {
        boolean next = !team.isFriendlyFireProtected();
        team.setFriendlyFireProtected(next);
        saveTeams();
        return next;
    }

    public boolean transferLeader(TeamData team, UUID newLeaderId) {
        if (team == null || !team.isMember(newLeaderId)) return false;
        if (team.getLeader().equals(newLeaderId)) return false;
        team.setLeader(newLeaderId);
        saveTeams();
        return true;
    }

    // --- 초대 시스템 (팀 -> 플레이어) ---

    public void invitePlayer(UUID target, TeamData team) {
        pendingInvites.put(target, team.getId());
    }

    public TeamData getPendingInvite(UUID target) {
        String teamId = pendingInvites.get(target);
        if (teamId == null) return null;
        TeamData team = teamsById.get(teamId);
        if (team == null) {
            pendingInvites.remove(target);
        }
        return team;
    }

    public void clearInvite(UUID target) {
        pendingInvites.remove(target);
    }

    // --- 입장 요청 시스템 (플레이어 -> 팀) ---

    public boolean addJoinRequest(TeamData team, UUID requesterId) {
        if (team == null || requesterId == null) return false;
        List<UUID> list = pendingJoinRequests.computeIfAbsent(team.getId(), k -> new CopyOnWriteArrayList<>());
        if (list.contains(requesterId)) {
            return false;
        }
        list.add(requesterId);
        return true;
    }

    public boolean hasJoinRequest(TeamData team, UUID requesterId) {
        if (team == null || requesterId == null) return false;
        List<UUID> list = pendingJoinRequests.get(team.getId());
        return list != null && list.contains(requesterId);
    }

    public boolean removeJoinRequest(TeamData team, UUID requesterId) {
        if (team == null || requesterId == null) return false;
        List<UUID> list = pendingJoinRequests.get(team.getId());
        if (list == null) return false;
        boolean removed = list.remove(requesterId);
        if (list.isEmpty()) {
            pendingJoinRequests.remove(team.getId());
            opChatTargetTeamMap.values().removeIf(id -> id.equals(team.getId()));
        }
        return removed;
    }

    public void removeAllJoinRequestsFrom(UUID requesterId) {
        if (requesterId == null) return;
        for (Map.Entry<String, List<UUID>> entry : pendingJoinRequests.entrySet()) {
            entry.getValue().remove(requesterId);
            if (entry.getValue().isEmpty()) {
                pendingJoinRequests.remove(entry.getKey());
            }
        }
    }

    public List<UUID> getJoinRequests(TeamData team) {
        if (team == null) return List.of();
        List<UUID> list = pendingJoinRequests.get(team.getId());
        if (list == null || list.isEmpty()) return List.of();
        // 이미 해당 팀원이 된 유저는 자동 정리
        list.removeIf(team::isMember);
        return Collections.unmodifiableList(new ArrayList<>(list));
    }

    // --- 승인 기반 팀 합류 (초대 수락 또는 입장 요청 수락으로만 호출) ---

    public enum JoinResult {
        SUCCESS,
        TEAM_NOT_FOUND,
        ALREADY_IN_TEAM,
        TEAM_FULL
    }

    public JoinResult approveJoinOrMove(UUID playerId, TeamData targetTeam) {
        if (targetTeam == null || !teamsById.containsKey(targetTeam.getId())) {
            return JoinResult.TEAM_NOT_FOUND;
        }
        TeamData current = getPlayerTeam(playerId);
        if (current != null && current.getId().equals(targetTeam.getId())) {
            return JoinResult.ALREADY_IN_TEAM;
        }
        if (targetTeam.isFull()) {
            return JoinResult.TEAM_FULL;
        }

        if (current != null) {
            removePlayerFromCurrentTeam(playerId, false, false);
        }

        targetTeam.addMember(playerId);
        playerTeamIdMap.put(playerId, targetTeam.getId());
        pendingInvites.remove(playerId);
        removeAllJoinRequestsFrom(playerId);

        syncScoreboardTeam(targetTeam);
        Player online = Bukkit.getPlayer(playerId);
        if (online != null && online.isOnline()) {
            syncPlayerVisuals(online);
        }
        plugin.getCompassManager().resetTarget(playerId);
        saveTeams();
        refreshEspAll();
        return JoinResult.SUCCESS;
    }

    public void removePlayerFromCurrentTeam(UUID uuid, boolean saveNow, boolean removeCompass) {
        TeamData team = getPlayerTeam(uuid);
        if (team == null) return;

        team.removeMember(uuid);
        playerTeamIdMap.remove(uuid);
        teamChatPlayers.remove(uuid);
        plugin.getCompassManager().resetTarget(uuid);

        Player p = Bukkit.getPlayer(uuid);
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        Team sbTeam = sb.getTeam(team.getScoreboardTeamName());
        if (sbTeam != null && p != null) {
            sbTeam.removeEntry(p.getName());
        }

        if (team.getMembers().isEmpty()) {
            teamsById.remove(team.getId());
            pendingJoinRequests.remove(team.getId());
            if (sbTeam != null) {
                sbTeam.unregister();
            }
        } else {
            if (team.getLeader().equals(uuid)) {
                team.setLeader(team.getMembers().getFirst());
            }
            syncScoreboardTeam(team);
        }

        if (p != null) {
            syncPlayerVisuals(p);
            if (removeCompass) {
                plugin.getCompassManager().reclaimCompassIfNeeded(p, true);
            }
        }
        if (saveNow) {
            saveTeams();
            refreshEspAll();
        }
    }


    // --- OP 딥 관리 (강제 팀 이동, 전체 팀 초기화, 랜덤 팀 자동 배정) ---

    /**
     * OP 강제 팀 이동/편입: 초대·요청·잠금을 무시하고 즉시 이동시키며, 정원이 꽉 찼다면 정원을 자동으로 1칸 늘려 편입
     */
    public boolean forceJoinOrMoveTeam(UUID playerId, TeamData targetTeam) {
        if (playerId == null || targetTeam == null || !teamsById.containsKey(targetTeam.getId())) {
            return false;
        }
        TeamData current = getPlayerTeam(playerId);
        if (current != null && current.getId().equals(targetTeam.getId())) {
            return false;
        }
        if (targetTeam.isFull()) {
            targetTeam.setMaxMembers(Math.min(TeamData.MAX_ALLOWED_MEMBERS, targetTeam.getMembers().size() + 1));
        }
        if (current != null) {
            removePlayerFromCurrentTeam(playerId, false, false);
        }

        targetTeam.addMember(playerId);
        playerTeamIdMap.put(playerId, targetTeam.getId());
        pendingInvites.remove(playerId);
        removeAllJoinRequestsFrom(playerId);

        syncScoreboardTeam(targetTeam);
        Player online = Bukkit.getPlayer(playerId);
        if (online != null && online.isOnline()) {
            syncPlayerVisuals(online);
        }
        plugin.getCompassManager().resetTarget(playerId);
        saveTeams();
        refreshEspAll();
        return true;
    }

    /**
     * OP 전체 팀 일괄 초기화 (모든 팀 삭제 + 스코어보드 정리 + 나침반 회수 + ESP 갱신)
     */
    public int resetAllTeams() {
        List<TeamData> all = new ArrayList<>(teamsById.values());
        int count = all.size();

        teamsById.clear();
        playerTeamIdMap.clear();
        pendingInvites.clear();
        pendingJoinRequests.clear();
        teamChatPlayers.clear();
        opChatTargetTeamMap.clear();

        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        for (Team sbTeam : new ArrayList<>(sb.getTeams())) {
            if (sbTeam.getName().startsWith("tp_")) {
                sbTeam.unregister();
            }
        }

        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.getCompassManager().resetTarget(p.getUniqueId());
            syncPlayerVisuals(p);
            plugin.getCompassManager().reclaimCompassIfNeeded(p, false);
        }

        saveTeams();
        refreshEspAll();
        return count;
    }

    /**
     * OP 랜덤 팀 자동 배정: 접속 중인 플레이어(OP 관전 모드 제외)를 지정한 팀 수로 균등 랜덤 배정
     */
    public List<TeamData> randomAssignTeams(int requestedTeamCount) {
        List<Player> pool = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (isOpSpectator(p)) continue;
            pool.add(p);
        }
        if (pool.size() < 2) return List.of();

        List<TeamColor> palette = TeamColor.getPublicColors();
        int teamCount = Math.max(2, Math.min(requestedTeamCount, Math.min(palette.size(), pool.size())));
        resetAllTeams();
        Collections.shuffle(pool);

        int maxPerTeam = Math.max(TeamData.DEFAULT_MAX_MEMBERS, (int) Math.ceil((double) pool.size() / teamCount) + 2);
        List<TeamData> createdTeams = new ArrayList<>(teamCount);

        for (int i = 0; i < teamCount; i++) {
            Player leader = pool.get(i);
            TeamColor color = palette.get(i % palette.size());
            String teamName = (i + 1) + "팀";
            TeamData td = createTeam(teamName, color, true, true, maxPerTeam, leader);
            if (td != null) {
                createdTeams.add(td);
            }
        }

        for (int i = teamCount; i < pool.size(); i++) {
            Player member = pool.get(i);
            TeamData target = createdTeams.get(i % createdTeams.size());
            forceJoinOrMoveTeam(member.getUniqueId(), target);
        }

        saveTeams();
        refreshEspAll();
        return createdTeams;
    }

    public void disbandTeam(TeamData team) {
        if (team == null) return;
        List<UUID> formerMembers = new ArrayList<>(team.getMembers());
        teamsById.remove(team.getId());
        pendingJoinRequests.remove(team.getId());
        opChatTargetTeamMap.values().removeIf(id -> id.equals(team.getId()));

        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        Team sbTeam = sb.getTeam(team.getScoreboardTeamName());
        if (sbTeam != null) {
            sbTeam.unregister();
        }

        for (UUID memberId : formerMembers) {
            playerTeamIdMap.remove(memberId);
            teamChatPlayers.remove(memberId);
            plugin.getCompassManager().resetTarget(memberId);
            Player p = Bukkit.getPlayer(memberId);
            if (p != null) {
                syncPlayerVisuals(p);
                p.sendMessage(prefix().append(Component.text("'" + team.getName() + "' 팀이 해체되었습니다.", NamedTextColor.YELLOW)));
                plugin.getCompassManager().reclaimCompassIfNeeded(p, true);
            }
        }
        saveTeams();
        refreshEspAll();
    }

    // --- ESP 토글 ---

    public boolean toggleEsp(UUID uuid) {
        boolean nowEnabled;
        if (espDisabledPlayers.contains(uuid)) {
            espDisabledPlayers.remove(uuid);
            nowEnabled = true;
        } else {
            espDisabledPlayers.add(uuid);
            nowEnabled = false;
        }
        Player p = Bukkit.getPlayer(uuid);
        if (p != null && plugin.getEspManager() != null) {
            plugin.getEspManager().refreshViewer(p);
        }
        return nowEnabled;
    }

    public boolean isEspEnabled(UUID uuid) {
        return !espDisabledPlayers.contains(uuid);
    }

    // --- 팀 전용 채팅 ---

    public boolean toggleTeamChat(UUID uuid) {
        if (teamChatPlayers.contains(uuid)) {
            teamChatPlayers.remove(uuid);
            return false;
        } else {
            teamChatPlayers.add(uuid);
            return true;
        }
    }

    public boolean isTeamChatEnabled(UUID uuid) {
        return teamChatPlayers.contains(uuid);
    }

    // --- OP 타 팀 채팅 대상 고정 및 원격 전송 ---

    public void setOpChatTargetTeam(Player op, TeamData team) {
        if (op == null || !op.isOp()) return;
        if (team == null) {
            opChatTargetTeamMap.remove(op.getUniqueId());
        } else {
            opChatTargetTeamMap.put(op.getUniqueId(), team.getId());
        }
    }

    public TeamData getOpChatTargetTeam(Player op) {
        if (op == null || !op.isOp()) return null;
        String teamId = opChatTargetTeamMap.get(op.getUniqueId());
        if (teamId == null) return null;
        TeamData team = teamsById.get(teamId);
        if (team == null) {
            opChatTargetTeamMap.remove(op.getUniqueId());
        }
        return team;
    }

    public void clearOpChatTargetTeam(UUID uuid) {
        if (uuid != null) {
            opChatTargetTeamMap.remove(uuid);
        }
    }

    public void sendTeamChatMessage(Player sender, String message) {
        TeamData targetTeam = getOpChatTargetTeam(sender);
        if (targetTeam == null) {
            targetTeam = getPlayerTeam(sender.getUniqueId());
        }
        if (targetTeam == null) {
            sender.sendMessage(prefix().append(Component.text("소속된 팀이 없어 팀 채팅을 보낼 수 없습니다.", NamedTextColor.RED)));
            teamChatPlayers.remove(sender.getUniqueId());
            return;
        }
        sendTeamChatToTeam(sender, targetTeam, message);
    }

    /**
     * 특정 팀의 팀 채팅 채널로 메시지 전송 (일반 유저: 본인 팀 / OP: 소속 무관 모든 팀 가능)
     */
    public void sendTeamChatToTeam(Player sender, TeamData targetTeam, String message) {
        if (sender == null || targetTeam == null || message == null || message.trim().isEmpty()) return;

        boolean isMember = targetTeam.isMember(sender.getUniqueId());
        if (!isMember && !sender.isOp()) {
            sender.sendMessage(prefix().append(Component.text("다른 팀의 팀 채팅은 OP(관리자)만 보낼 수 있습니다.", NamedTextColor.RED)));
            return;
        }

        Component senderTag = isMember
                ? Component.text(sender.getName(), NamedTextColor.WHITE)
                : Component.text("[OP] ", NamedTextColor.GOLD).append(Component.text(sender.getName(), NamedTextColor.WHITE));

        Component teamChatLine = Component.text("[팀채팅] ", NamedTextColor.AQUA)
                .append(Component.text("[" + targetTeam.getName() + "] ", targetTeam.getColor().getColor()))
                .append(senderTag)
                .append(Component.text(": ", NamedTextColor.GRAY))
                .append(Component.text(message.trim(), NamedTextColor.YELLOW));

        Component opSpyLine = Component.text("[관전]", NamedTextColor.DARK_RED)
                .append(teamChatLine);

        Set<UUID> recipients = new HashSet<>();
        for (UUID memberId : targetTeam.getMembers()) {
            Player m = Bukkit.getPlayer(memberId);
            if (m != null && m.isOnline()) {
                m.sendMessage(teamChatLine);
                recipients.add(memberId);
            }
        }

        // OP가 타 팀 채팅으로 보낸 경우 본인 화면에도 전송 내역 표시
        if (!recipients.contains(sender.getUniqueId())) {
            sender.sendMessage(teamChatLine);
            recipients.add(sender.getUniqueId());
        }

        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!recipients.contains(online.getUniqueId()) && isOpSpectator(online)) {
                online.sendMessage(opSpyLine);
            }
        }
    }

    // --- OP 전체 팀 관전 모드 ---

    public boolean toggleOpSpectator(Player player) {
        if (!player.isOp()) return false;
        boolean nowEnabled;
        if (opSpectatorPlayers.contains(player.getUniqueId())) {
            opSpectatorPlayers.remove(player.getUniqueId());
            nowEnabled = false;
            if (!hasTeam(player.getUniqueId())) {
                plugin.getCompassManager().reclaimCompassIfNeeded(player, true);
            }
        } else {
            opSpectatorPlayers.add(player.getUniqueId());
            nowEnabled = true;
        }

        plugin.getCompassManager().resetTarget(player.getUniqueId());
        if (plugin.getEspManager() != null) {
            plugin.getEspManager().refreshViewer(player);
        }
        return nowEnabled;
    }

    public boolean isOpSpectator(Player player) {
        return player != null && player.isOp() && opSpectatorPlayers.contains(player.getUniqueId());
    }

    public boolean isOpSpectatorFlag(UUID uuid) {
        return opSpectatorPlayers.contains(uuid);
    }

    // --- Scoreboard / Visuals ---

    public void syncScoreboardTeam(TeamData data) {
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        Team sbTeam = sb.getTeam(data.getScoreboardTeamName());
        if (sbTeam == null) {
            sbTeam = sb.registerNewTeam(data.getScoreboardTeamName());
        }

        sbTeam.color(data.getColor().getColor());
        sbTeam.prefix(Component.text("[" + data.getName() + "] ", data.getColor().getColor()));

        Set<String> validNames = new HashSet<>();
        for (UUID memberId : data.getMembers()) {
            Player online = Bukkit.getPlayer(memberId);
            if (online != null) {
                validNames.add(online.getName());
                if (!sbTeam.hasEntry(online.getName())) {
                    sbTeam.addEntry(online.getName());
                }
            }
        }

        for (String entry : new HashSet<>(sbTeam.getEntries())) {
            if (!validNames.contains(entry)) {
                sbTeam.removeEntry(entry);
            }
        }
    }

    public void syncPlayerVisuals(Player player) {
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        if (!player.getScoreboard().equals(sb)) {
            player.setScoreboard(sb);
        }

        if (player.isGlowing()) {
            player.setGlowing(false);
        }

        TeamData team = getPlayerTeam(player.getUniqueId());
        if (team != null) {
            syncScoreboardTeam(team);
            player.playerListName(
                    Component.text("[" + team.getName() + "] ", team.getColor().getColor())
                            .append(Component.text(player.getName(), NamedTextColor.WHITE))
            );
        } else {
            Team currentEntryTeam = sb.getEntryTeam(player.getName());
            if (currentEntryTeam != null && currentEntryTeam.getName().startsWith("tp_")) {
                currentEntryTeam.removeEntry(player.getName());
            }
            player.playerListName(Component.text(player.getName(), NamedTextColor.WHITE));
        }
    }

    private void refreshEspAll() {
        if (plugin.getEspManager() != null) {
            plugin.getEspManager().refreshAll();
        }
    }

    public void notifyTeam(TeamData team, Component message) {
        for (UUID memberId : team.getMembers()) {
            Player p = Bukkit.getPlayer(memberId);
            if (p != null && p.isOnline()) {
                p.sendMessage(prefix().append(message));
            }
        }
    }

    public Component prefix() {
        return Component.text("[팀] ", NamedTextColor.AQUA);
    }
}
