package com.kaiser.teamplugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

public class TeamCommand implements CommandExecutor, TabCompleter {
    private final TeamPlugin plugin;
    private final TeamManager manager;
    private final TeamDialogUI dialogUI;

    public TeamCommand(TeamPlugin plugin, TeamManager manager, TeamDialogUI dialogUI) {
        this.plugin = plugin;
        this.manager = manager;
        this.dialogUI = dialogUI;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("플레이어만 사용할 수 있는 명령어입니다.");
            return true;
        }

        if (command.getName().equalsIgnoreCase("tc")) {
            handleTeamChatCommand(player, args, 0);
            return true;
        }

        if (args.length == 0) {
            dialogUI.openTeamPanel(player);
            return true;
        }

        String sub = args[0].toLowerCase();

        switch (sub) {
            case "panel", "패널", "ui", "menu", "메뉴" -> dialogUI.openTeamPanel(player);

            case "settings", "setting", "설정" -> dialogUI.openTeamSettingsPanel(player);

            case "admin", "관리", "oppanel" -> dialogUI.openOpAdminPanel(player);

            case "world", "월드" -> dialogUI.openWorldControlPanel(player);

            case "border", "worldborder", "월드보더", "보더" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                WorldControlManager wcm = plugin.getWorldControlManager();
                if (args.length < 2) {
                    dialogUI.openWorldBorderSizeDialog(player);
                    return true;
                }
                String opt = args[1].toLowerCase();
                if (opt.equals("center") || opt.equals("중심")) {
                    if (!wcm.setWorldBorderCenterFromPlayer(player)) {
                        player.sendMessage(manager.prefix().append(Component.text(
                                "엔드 차원은 드래곤 섬 보호를 위해 항상 중심 (0, 0)으로 고정됩니다. 오버월드 또는 네더에서 실행해주세요.",
                                NamedTextColor.RED)));
                        return true;
                    }
                    player.sendMessage(manager.prefix().append(Component.text(
                            "월드보더 중심이 변경되었습니다! (오버월드 기준 X:" + Math.round(wcm.getBorderCenterX())
                                    + ", Z:" + Math.round(wcm.getBorderCenterZ()) + ")",
                            NamedTextColor.GREEN)));
                    return true;
                }
                if (opt.equals("netherscale") || opt.equals("네더축척") || opt.equals("네더비율")) {
                    boolean next = wcm.toggleNetherScale8();
                    long nSize = Math.round(wcm.getNetherBorderSize());
                    Bukkit.broadcast(manager.prefix().append(Component.text(
                            "🔥 네더 월드보더 1:8 축척: " + (next ? "ON" : "OFF")
                                    + " (현재 네더 보더: " + nSize + " x " + nSize + ")",
                            next ? NamedTextColor.GOLD : NamedTextColor.YELLOW)));
                    return true;
                }
                if (opt.equals("reset") || opt.equals("초기화")) {
                    wcm.resetWorldBorderDefault();
                    Bukkit.broadcast(manager.prefix().append(Component.text(
                            "전 차원 월드보더(10000x10000, 중심 0,0) 및 스폰 분포도가 기본값으로 복원되었습니다.", NamedTextColor.YELLOW)));
                    return true;
                }
                double size;
                long seconds = 0L;
                try {
                    size = Double.parseDouble(args[1]);
                } catch (NumberFormatException ex) {
                    player.sendMessage(manager.prefix().append(Component.text("사용법: /team border <크기|center|reset> [축소시간(초)]", NamedTextColor.RED)));
                    return true;
                }
                if (size < WorldControlManager.MIN_BORDER_SIZE || size > WorldControlManager.MAX_BORDER_SIZE) {
                    player.sendMessage(manager.prefix().append(Component.text("월드보더 크기는 100 이상으로 입력해주세요.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length >= 3) {
                    try {
                        seconds = Math.max(0L, Long.parseLong(args[2]));
                    } catch (NumberFormatException ex) {
                        player.sendMessage(manager.prefix().append(Component.text("시간은 0 이상의 정수(초)로 입력해주세요.", NamedTextColor.RED)));
                        return true;
                    }
                }
                wcm.setWorldBorderSize(size, seconds);
                long rounded = Math.round(size);
                String timeMsg = seconds > 0 ? " (" + seconds + "초 동안 서서히 변경)" : " (즉시 적용)";
                long netherRounded = Math.round(wcm.getNetherBorderSize());
                Bukkit.broadcast(manager.prefix().append(Component.text(
                        "🌐 전 차원 월드보더가 설정되었습니다! (오버월드/엔드: " + rounded + "x" + rounded
                                + " | 네더: " + netherRounded + "x" + netherRounded + ")" + timeMsg, NamedTextColor.AQUA)));
            }

            case "spawn", "spreadrange", "스폰", "스폰범위", "분포도" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                WorldControlManager wcm = plugin.getWorldControlManager();
                if (args.length < 2) {
                    dialogUI.openSpawnSpreadDialog(player);
                    return true;
                }
                String opt = args[1].toLowerCase();
                if (opt.equals("toggle") || opt.equals("토글")) {
                    boolean next = wcm.toggleAutoSpread();
                    player.sendMessage(manager.prefix().append(Component.text(
                            "자동 원거리 스폰: " + (next ? "ON" : "OFF"),
                            next ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
                    return true;
                }
                int radius;
                int minDist = wcm.getMinPlayerDistance();
                try {
                    radius = Integer.parseInt(args[1]);
                    if (args.length >= 3) {
                        minDist = Integer.parseInt(args[2]);
                    }
                } catch (NumberFormatException ex) {
                    player.sendMessage(manager.prefix().append(Component.text("사용법: /team spawn <분포반경> [플레이어간최소거리] (예: /team spawn 4500 1500)", NamedTextColor.RED)));
                    return true;
                }
                if (radius < WorldControlManager.MIN_SPREAD_RADIUS || minDist < 50) {
                    player.sendMessage(manager.prefix().append(Component.text("분포 반경은 " + WorldControlManager.MIN_SPREAD_RADIUS + " 이상, 최소 거리는 50 이상이어야 합니다.", NamedTextColor.RED)));
                    return true;
                }
                wcm.setSpreadSettings(radius, minDist);
                player.sendMessage(manager.prefix().append(Component.text(
                        "📏 스폰 분포도가 설정되었습니다! (분포 반경: ±" + wcm.getEffectiveSpreadRadius()
                                + "m / 플레이어 간 최소 거리: " + wcm.getMinPlayerDistance() + "m)",
                        NamedTextColor.GREEN)));
            }

            case "spread", "분산", "랜덤스폰" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                int count = plugin.getWorldControlManager().spreadAllOnlinePlayers(player);
                if (count == -1) {
                    player.sendMessage(manager.prefix().append(Component.text("이미 전체 플레이어 분산이 진행 중입니다. 잠시만 기다려주세요.", NamedTextColor.YELLOW)));
                } else if (count == 0) {
                    player.sendMessage(manager.prefix().append(Component.text("분산할 온라인 플레이어가 없습니다. (OP 관전자는 제외)", NamedTextColor.YELLOW)));
                }
            }

            case "forcedelete", "강제삭제", "팀삭제" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length < 2) {
                    dialogUI.openOpManageTeamsDialog(player);
                    return true;
                }
                TeamData target = manager.getTeamByName(args[1]);
                if (target == null) {
                    player.sendMessage(manager.prefix().append(Component.text("'" + args[1] + "' 팀을 찾을 수 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                String tName = target.getName();
                manager.disbandTeam(target);
                player.sendMessage(manager.prefix().append(Component.text("[OP] [" + tName + "] 팀을 강제 삭제했습니다.", NamedTextColor.YELLOW)));
            }

            case "forcemove", "강제이동", "강제변경" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length < 2) {
                    dialogUI.openOpForceMovePlayerDialog(player);
                    return true;
                }
                Player targetPlayer = Bukkit.getPlayerExact(args[1]);
                if (targetPlayer == null) {
                    player.sendMessage(manager.prefix().append(Component.text("온라인 플레이어 '" + args[1] + "'님을 찾을 수 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length < 3) {
                    dialogUI.openOpForceMoveTargetTeamDialog(player, targetPlayer.getUniqueId());
                    return true;
                }
                if (args[2].equalsIgnoreCase("none") || args[2].equalsIgnoreCase("없음") || args[2].equalsIgnoreCase("무소속")) {
                    manager.removePlayerFromCurrentTeam(targetPlayer.getUniqueId(), true, true);
                    player.sendMessage(manager.prefix().append(Component.text("[OP] " + targetPlayer.getName() + "님을 무소속으로 변경했습니다.", NamedTextColor.YELLOW)));
                    targetPlayer.sendMessage(manager.prefix().append(Component.text("[OP] 관리자에 의해 팀에서 제외되었습니다.", NamedTextColor.RED)));
                    return true;
                }
                TeamData dest = manager.getTeamByName(args[2]);
                if (dest == null) {
                    player.sendMessage(manager.prefix().append(Component.text("'" + args[2] + "' 팀을 찾을 수 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                if (manager.forceJoinOrMoveTeam(targetPlayer.getUniqueId(), dest)) {
                    player.sendMessage(manager.prefix().append(Component.text("[OP] " + targetPlayer.getName() + "님을 [" + dest.getName() + "] 팀으로 강제 변경했습니다.", NamedTextColor.GREEN)));
                    manager.notifyTeam(dest, Component.text("[OP] 관리자가 " + targetPlayer.getName() + "님을 팀으로 강제 배정했습니다.", NamedTextColor.GOLD));
                    targetPlayer.sendMessage(manager.prefix().append(Component.text("[OP] 관리자에 의해 [" + dest.getName() + "] 팀으로 강제 변경되었습니다.", NamedTextColor.GOLD)));
                } else {
                    player.sendMessage(manager.prefix().append(Component.text("이미 해당 팀에 소속된 플레이어입니다.", NamedTextColor.YELLOW)));
                }
            }

            case "random", "랜덤배정", "랜덤팀" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length < 2) {
                    dialogUI.openOpRandomAssignDialog(player);
                    return true;
                }
                int teamCount;
                try {
                    teamCount = Integer.parseInt(args[1]);
                } catch (NumberFormatException ex) {
                    player.sendMessage(manager.prefix().append(Component.text("사용법: /team random <팀수(2~12)>", NamedTextColor.RED)));
                    return true;
                }
                int maxRandomTeams = TeamColor.getPublicColors().size();
                if (teamCount < 2 || teamCount > maxRandomTeams) {
                    player.sendMessage(manager.prefix().append(Component.text("팀 개수는 2 ~ " + maxRandomTeams + " 사이로 입력해주세요.", NamedTextColor.RED)));
                    return true;
                }
                List<TeamData> created = manager.randomAssignTeams(teamCount);
                if (created.isEmpty()) {
                    player.sendMessage(manager.prefix().append(Component.text("랜덤 배정하려면 OP 관전자를 제외하고 최소 2명 이상 접속해 있어야 합니다.", NamedTextColor.RED)));
                    return true;
                }
                Bukkit.broadcast(manager.prefix().append(Component.text("🎲 관리자가 전체 플레이어를 " + created.size() + "개 팀으로 랜덤 배정했습니다!", NamedTextColor.GOLD)));
            }

            case "resetall", "전체초기화", "팀초기화" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                dialogUI.openOpResetAllTeamsConfirmDialog(player);
            }

            case "tcsend", "chatto", "팀채팅전송", "채팅전송", "팀채팅보내기" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length < 2) {
                    dialogUI.openOpTeamChatMenuDialog(player);
                    return true;
                }
                TeamData target = manager.getTeamByName(args[1]);
                if (target == null) {
                    player.sendMessage(manager.prefix().append(Component.text("'" + args[1] + "' 팀을 찾을 수 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length < 3) {
                    dialogUI.openOpSendTeamChatDialog(player, target.getId());
                    return true;
                }
                StringBuilder sb = new StringBuilder();
                for (int i = 2; i < args.length; i++) {
                    if (i > 2) sb.append(" ");
                    sb.append(args[i]);
                }
                manager.sendTeamChatToTeam(player, target, sb.toString());
            }

            case "tcset", "chattarget", "채팅대상", "채팅고정" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length < 2) {
                    dialogUI.openOpTeamChatMenuDialog(player);
                    return true;
                }
                String targetName = args[1];
                if (targetName.equalsIgnoreCase("off") || targetName.equalsIgnoreCase("none")
                        || targetName.equalsIgnoreCase("해제") || targetName.equalsIgnoreCase("끄기")) {
                    manager.setOpChatTargetTeam(player, null);
                    player.sendMessage(manager.prefix().append(Component.text("[OP] 원격 팀 채팅 대상 고정이 해제되었습니다.", NamedTextColor.YELLOW)));
                    return true;
                }
                TeamData target = manager.getTeamByName(targetName);
                if (target == null) {
                    player.sendMessage(manager.prefix().append(Component.text("'" + targetName + "' 팀을 찾을 수 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                manager.setOpChatTargetTeam(player, target);
                player.sendMessage(manager.prefix()
                        .append(Component.text("[OP] 이제 /tc 또는 !메시지 입력 시 ", NamedTextColor.GOLD))
                        .append(Component.text("[" + target.getName() + "]", target.getColor().getColor()))
                        .append(Component.text(" 팀 채팅으로 전송됩니다! (해제: /team tcset off)", NamedTextColor.GOLD)));
            }

            case "antixray", "xray", "안티엑스레이", "엑스레이" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                AntiXrayManager axm = plugin.getAntiXrayManager();
                if (args.length < 2) {
                    dialogUI.openOpAntiXrayPanel(player);
                    return true;
                }
                String opt = args[1].toLowerCase();
                if (opt.equals("toggle") || opt.equals("on") || opt.equals("off") || opt.equals("토글")) {
                    boolean nowEnabled;
                    if (opt.equals("on")) {
                        nowEnabled = axm.isBypassEnabled(player) ? true : axm.toggleBypass(player);
                    } else if (opt.equals("off")) {
                        nowEnabled = axm.isBypassEnabled(player) ? axm.toggleBypass(player) : false;
                    } else {
                        nowEnabled = axm.toggleBypass(player);
                    }
                    axm.sendStatusFeedback(player, nowEnabled);
                } else if (opt.equals("fullsetup") || opt.equals("full") || opt.equals("전체설정")) {
                    if (axm.applyFullAntiXrayPresetInConfig()) {
                        player.sendMessage(manager.prefix().append(Component.text(
                                "✔ Paper Anti-Xray 설정(enabled:true, mode:2, max-block-height:320, use-permission:true)을 자동 적용했습니다! 서버를 1회 재시작하면 전 높이에서 적용됩니다.",
                                NamedTextColor.GREEN)));
                    } else {
                        player.sendMessage(manager.prefix().append(Component.text(
                                "config/paper-world-defaults.yml 자동 수정에 실패했습니다.", NamedTextColor.RED)));
                    }
                } else if (opt.equals("setup") || opt.equals("config") || opt.equals("설정")) {
                    if (axm.enablePaperUsePermissionInConfig()) {
                        player.sendMessage(manager.prefix().append(Component.text(
                                "✔ config/paper-world-defaults.yml 의 anti-xray use-permission 을 true 로 설정했습니다! 서버를 1회 재시작하면 전체 시야에서 완벽히 적용됩니다.",
                                NamedTextColor.GREEN)));
                    } else {
                        player.sendMessage(manager.prefix().append(Component.text(
                                "config/paper-world-defaults.yml 자동 수정에 실패했습니다.", NamedTextColor.RED)));
                    }
                } else if (opt.equals("refresh") || opt.equals("새로고침")) {
                    axm.syncPlayerPermission(player);
                    axm.refreshViewForOp(player);
                    player.sendMessage(manager.prefix().append(Component.text("🔄 주변 청크의 Anti-Xray 상태를 새로고침했습니다.", NamedTextColor.GREEN)));
                } else {
                    dialogUI.openOpAntiXrayPanel(player);
                }
            }

            case "create", "생성" -> {
                if (manager.isBlockedByServerLock(player)) {
                    player.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 팀을 생성할 수 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length < 2) {
                    dialogUI.openCreateDialog(player);
                    return true;
                }
                TeamColor color = (args.length >= 3) ? TeamColor.parse(args[2]) : TeamColor.AQUA;
                if (color == null) {
                    player.sendMessage(manager.prefix().append(Component.text("올바르지 않은 색상입니다. (/team color 로 확인)", NamedTextColor.RED)));
                    return true;
                }
                if (!color.canUse(player)) {
                    player.sendMessage(manager.prefix().append(Component.text("'" + color.getKoreanName() + "' 팀 색상은 서버 OP만 적용할 수 있습니다.", NamedTextColor.RED)));
                    return true;
                }
                int maxMembers = TeamData.DEFAULT_MAX_MEMBERS;
                if (args.length >= 4) {
                    try {
                        maxMembers = Integer.parseInt(args[3]);
                    } catch (NumberFormatException ex) {
                        player.sendMessage(manager.prefix().append(Component.text("정원은 숫자로 입력해주세요. (예: /team create 레드 빨강 5)", NamedTextColor.RED)));
                        return true;
                    }
                    if (maxMembers < TeamData.MIN_MAX_MEMBERS || maxMembers > TeamData.MAX_ALLOWED_MEMBERS) {
                        player.sendMessage(manager.prefix().append(Component.text("팀 정원은 " + TeamData.MIN_MAX_MEMBERS + "~" + TeamData.MAX_ALLOWED_MEMBERS + "명 사이로 입력해주세요.", NamedTextColor.RED)));
                        return true;
                    }
                }
                TeamData created = manager.createTeam(args[1], color, true, true, maxMembers, player);
                if (created != null) {
                    player.sendMessage(manager.prefix()
                            .append(Component.text("[" + created.getName() + "]", created.getColor().getColor()))
                            .append(Component.text(" 팀을 생성했습니다! (정원 " + created.getMaxMembers() + "명)", NamedTextColor.GREEN)));
                } else {
                    player.sendMessage(manager.prefix().append(Component.text("팀 생성 실패! 이미 팀이 있거나 중복된 이름입니다.", NamedTextColor.RED)));
                }
            }

            case "max", "limit", "capacity", "정원", "팀정원" -> {
                TeamData team = manager.getPlayerTeam(player.getUniqueId());
                if (team == null) {
                    player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length < 2) {
                    dialogUI.openMaxMembersDialog(player);
                    return true;
                }
                if (!team.getLeader().equals(player.getUniqueId()) && !player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("팀장만 팀 정원을 변경할 수 있습니다.", NamedTextColor.RED)));
                    return true;
                }
                int newMax;
                try {
                    newMax = Integer.parseInt(args[1]);
                } catch (NumberFormatException ex) {
                    player.sendMessage(manager.prefix().append(Component.text("사용법: /team max <인원수>", NamedTextColor.RED)));
                    return true;
                }
                if (newMax < TeamData.MIN_MAX_MEMBERS || newMax > TeamData.MAX_ALLOWED_MEMBERS) {
                    player.sendMessage(manager.prefix().append(Component.text("팀 정원은 " + TeamData.MIN_MAX_MEMBERS + "~" + TeamData.MAX_ALLOWED_MEMBERS + "명 사이여야 합니다.", NamedTextColor.RED)));
                    return true;
                }
                if (newMax < team.getMembers().size()) {
                    player.sendMessage(manager.prefix().append(Component.text("현재 팀원 수(" + team.getMembers().size() + "명)보다 적게 정원을 설정할 수 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                if (manager.setTeamMaxMembers(team, newMax)) {
                    manager.notifyTeam(team, Component.text("팀 정원이 ", NamedTextColor.WHITE)
                            .append(Component.text(newMax + "명", NamedTextColor.AQUA))
                            .append(Component.text("(으)로 변경되었습니다! (현재 " + team.getMembers().size() + "/" + newMax + "명)", NamedTextColor.WHITE)));
                }
            }

            case "invite", "초대" -> {
                if (args.length < 2) {
                    dialogUI.openInviteDialog(player);
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    player.sendMessage(manager.prefix().append(Component.text("해당 플레이어가 온라인이 아닙니다.", NamedTextColor.RED)));
                    return true;
                }
                if (target.getUniqueId().equals(player.getUniqueId())) {
                    player.sendMessage(manager.prefix().append(Component.text("자기 자신은 초대할 수 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                dialogUI.sendInvite(player, target);
            }

            case "accept", "수락" -> dialogUI.acceptInviteAction(player);

            case "deny", "거절" -> {
                if (manager.getPendingInvite(player.getUniqueId()) == null) {
                    player.sendMessage(manager.prefix().append(Component.text("받은 팀 초대가 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                manager.clearInvite(player.getUniqueId());
                player.sendMessage(manager.prefix().append(Component.text("팀 초대를 거절했습니다.", NamedTextColor.YELLOW)));
            }

            case "request", "req", "join", "move", "요청", "입장요청", "가입요청", "옮기기", "이동" -> {
                if (args.length < 2) {
                    dialogUI.openSendJoinRequestDialog(player);
                    return true;
                }
                TeamData target = manager.getTeamByName(args[1]);
                if (target == null) {
                    player.sendMessage(manager.prefix().append(Component.text("'" + args[1] + "' 팀을 찾을 수 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                dialogUI.sendJoinRequest(player, target);
            }

            case "requests", "reqlist", "요청목록", "입장요청목록" -> dialogUI.openManageJoinRequestsDialog(player);

            case "reqaccept", "요청수락", "승인" -> {
                TeamData team = manager.getPlayerTeam(player.getUniqueId());
                if (team == null) {
                    player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length < 2) {
                    List<UUID> reqs = manager.getJoinRequests(team);
                    if (reqs.size() == 1) {
                        UUID onlyId = reqs.getFirst();
                        OfflinePlayer op = Bukkit.getOfflinePlayer(onlyId);
                        dialogUI.acceptJoinRequestAction(player, onlyId, op.getName() != null ? op.getName() : "알수없음");
                    } else {
                        dialogUI.openManageJoinRequestsDialog(player);
                    }
                    return true;
                }
                UUID matchedId = findRequesterUuid(team, args[1]);
                if (matchedId == null) {
                    player.sendMessage(manager.prefix().append(Component.text("'" + args[1] + "'님의 입장 요청을 찾을 수 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                OfflinePlayer op = Bukkit.getOfflinePlayer(matchedId);
                dialogUI.acceptJoinRequestAction(player, matchedId, op.getName() != null ? op.getName() : args[1]);
            }

            case "reqdeny", "요청거절", "거부" -> {
                TeamData team = manager.getPlayerTeam(player.getUniqueId());
                if (team == null) {
                    player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length < 2) {
                    dialogUI.openManageJoinRequestsDialog(player);
                    return true;
                }
                UUID matchedId = findRequesterUuid(team, args[1]);
                if (matchedId == null) {
                    player.sendMessage(manager.prefix().append(Component.text("'" + args[1] + "'님의 입장 요청을 찾을 수 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                OfflinePlayer op = Bukkit.getOfflinePlayer(matchedId);
                dialogUI.denyJoinRequestAction(player, matchedId, op.getName() != null ? op.getName() : args[1]);
            }

            case "rename", "이름변경" -> {
                if (args.length < 2) {
                    dialogUI.openRenameDialog(player);
                    return true;
                }
                TeamData team = manager.getPlayerTeam(player.getUniqueId());
                if (team == null) {
                    player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                if (manager.renameTeam(team, args[1])) {
                    manager.notifyTeam(team, Component.text("팀 이름이 ", NamedTextColor.WHITE)
                            .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                            .append(Component.text("(으)로 변경되었습니다!", NamedTextColor.WHITE)));
                } else {
                    player.sendMessage(manager.prefix().append(Component.text("이미 존재하는 이름이거나 16자를 초과했습니다.", NamedTextColor.RED)));
                }
            }

            case "color", "색깔", "색상" -> {
                if (args.length < 2) {
                    dialogUI.openColorDialog(player);
                    return true;
                }
                TeamData team = manager.getPlayerTeam(player.getUniqueId());
                if (team == null) {
                    player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                TeamColor tc = TeamColor.parse(args[1]);
                if (tc == null) {
                    player.sendMessage(manager.prefix().append(Component.text("지원하지 않는 색상입니다. /team color 로 선택하세요.", NamedTextColor.RED)));
                    return true;
                }
                if (!tc.canUse(player)) {
                    player.sendMessage(manager.prefix().append(Component.text("'" + tc.getKoreanName() + "' 팀 색상은 서버 OP만 적용할 수 있습니다.", NamedTextColor.RED)));
                    return true;
                }
                manager.setTeamColor(team, tc);
                manager.notifyTeam(team, Component.text("팀 색깔(아군 전용 ESP)이 ", NamedTextColor.WHITE)
                        .append(Component.text(tc.getKoreanName(), tc.getColor()))
                        .append(Component.text("(으)로 변경되었습니다!", NamedTextColor.WHITE)));
            }

            case "lock", "비공개", "잠금" -> handlePrivacyChange(player, false);
            case "unlock", "open", "공개" -> handlePrivacyChange(player, true);

            case "ff", "friendlyfire", "아군보호" -> {
                TeamData team = manager.getPlayerTeam(player.getUniqueId());
                if (team == null) {
                    player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                if (!team.getLeader().equals(player.getUniqueId()) && !player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("팀장만 아군 공격 방지 설정을 변경할 수 있습니다.", NamedTextColor.RED)));
                    return true;
                }
                boolean next = manager.toggleFriendlyFireProtected(team);
                manager.notifyTeam(team, Component.text("아군 공격 방지: " + (next ? "ON (팀원 보호)" : "OFF (팀원 공격 가능)"),
                        next ? NamedTextColor.GREEN : NamedTextColor.RED));
            }

            case "kick", "강퇴" -> {
                if (manager.isBlockedByServerLock(player)) {
                    player.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 팀원을 강퇴할 수 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length < 2) {
                    dialogUI.openKickDialog(player);
                    return true;
                }
                TeamData team = manager.getPlayerTeam(player.getUniqueId());
                if (team == null || (!team.getLeader().equals(player.getUniqueId()) && !player.isOp())) {
                    player.sendMessage(manager.prefix().append(Component.text("팀장만 강퇴할 수 있습니다.", NamedTextColor.RED)));
                    return true;
                }
                UUID targetId = findMemberUuid(team, args[1]);
                if (targetId == null || targetId.equals(player.getUniqueId())) {
                    player.sendMessage(manager.prefix().append(Component.text("강퇴할 수 있는 팀원이 아닙니다.", NamedTextColor.RED)));
                    return true;
                }
                OfflinePlayer target = Bukkit.getOfflinePlayer(targetId);
                String targetName = target.getName() != null ? target.getName() : args[1];
                manager.removePlayerFromCurrentTeam(targetId, true, true);
                manager.notifyTeam(team, Component.text(targetName + "님이 팀에서 강퇴되었습니다.", NamedTextColor.YELLOW));
                if (target.isOnline() && target.getPlayer() != null) {
                    target.getPlayer().sendMessage(manager.prefix().append(Component.text("[" + team.getName() + "] 팀에서 강퇴되었습니다.", NamedTextColor.RED)));
                }
            }

            case "transfer", "위임", "팀장위임" -> {
                if (args.length < 2) {
                    dialogUI.openTransferLeaderDialog(player);
                    return true;
                }
                TeamData team = manager.getPlayerTeam(player.getUniqueId());
                if (team == null || (!team.getLeader().equals(player.getUniqueId()) && !player.isOp())) {
                    player.sendMessage(manager.prefix().append(Component.text("팀장만 팀장을 위임할 수 있습니다.", NamedTextColor.RED)));
                    return true;
                }
                UUID targetId = findMemberUuid(team, args[1]);
                if (targetId != null && manager.transferLeader(team, targetId)) {
                    OfflinePlayer target = Bukkit.getOfflinePlayer(targetId);
                    String targetName = target.getName() != null ? target.getName() : args[1];
                    manager.notifyTeam(team, Component.text("새 팀장이 " + targetName + "님으로 변경되었습니다!", NamedTextColor.GOLD));
                } else {
                    player.sendMessage(manager.prefix().append(Component.text("해당 플레이어는 팀원이 아니거나 이미 팀장입니다.", NamedTextColor.RED)));
                }
            }

            case "list", "목록" -> dialogUI.openTeamListDialog(player);

            case "compass", "나침반" -> plugin.getCompassManager().summonCompass(player);

            case "ping", "sos", "핑" -> plugin.getCompassManager().triggerSosPing(player);

            case "chat", "채팅" -> handleTeamChatCommand(player, args, 1);

            case "esp" -> {
                if (!manager.hasTeam(player.getUniqueId())) {
                    player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                if (!plugin.getEspManager().isActive()) {
                    player.sendMessage(manager.prefix().append(Component.text("아군 전용 ESP를 쓰려면 서버 plugins 폴더에 PacketEvents 플러그인을 설치해주세요.", NamedTextColor.RED)));
                    return true;
                }
                boolean enabled = manager.toggleEsp(player.getUniqueId());
                player.sendMessage(manager.prefix().append(Component.text("팀원 전용 ESP 표시: " + (enabled ? "ON" : "OFF"), enabled ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
            }

            case "op", "spec", "관전" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                boolean enabled = manager.toggleOpSpectator(player);
                player.sendMessage(manager.prefix().append(Component.text(
                        enabled ? "[OP] 모든 팀 관전 모드(전체 팀 ESP + 전체 나침반 + 팀 채팅 관전): ON"
                                : "[OP] 모든 팀 관전 모드: OFF",
                        enabled ? NamedTextColor.GOLD : NamedTextColor.YELLOW)));
            }

            case "headdrop", "머리드롭" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                HeadManager hm = plugin.getHeadManager();
                if (args.length >= 2) {
                    String opt = args[1].toLowerCase();
                    if (opt.equals("cooldown") || opt.equals("쿨타임") || opt.equals("시간")) {
                        if (args.length < 3) {
                            player.sendMessage(manager.prefix().append(Component.text(
                                    "현재 머리 드롭 보호 쿨타임: " + hm.getHeadDropCooldownSeconds()
                                            + "초 (변경: /team headdrop cooldown <초>, 0=끄기)", NamedTextColor.AQUA)));
                            return true;
                        }
                        int sec;
                        try {
                            sec = Integer.parseInt(args[2]);
                        } catch (NumberFormatException ex) {
                            player.sendMessage(manager.prefix().append(Component.text("초 단위의 정수(0~3600)로 입력해주세요. (기본 120 = 2분)", NamedTextColor.RED)));
                            return true;
                        }
                        if (sec < 0 || sec > 3600) {
                            player.sendMessage(manager.prefix().append(Component.text("쿨타임은 0 ~ 3600초 사이로 입력해주세요.", NamedTextColor.RED)));
                            return true;
                        }
                        hm.setHeadDropCooldownSeconds(sec);
                        Bukkit.broadcast(manager.prefix().append(Component.text(
                                sec == 0
                                        ? "⏳ 머리 드롭 보호 쿨타임이 해제(0초)되었습니다."
                                        : "⏳ 머리 사용·드롭 후 머리 미드롭 보호 시간이 " + sec + "초로 설정되었습니다.",
                                NamedTextColor.YELLOW)));
                        return true;
                    }
                    if (opt.equals("clear") || opt.equals("reset") || opt.equals("초기화")) {
                        if (args.length < 3 || args[2].equalsIgnoreCase("all") || args[2].equals("전체")) {
                            hm.clearAllHeadDropCooldowns();
                            player.sendMessage(manager.prefix().append(Component.text("모든 플레이어의 머리 드롭 쿨타임을 초기화했습니다.", NamedTextColor.GREEN)));
                        } else {
                            Player target = Bukkit.getPlayerExact(args[2]);
                            if (target == null) {
                                player.sendMessage(manager.prefix().append(Component.text("온라인 플레이어 '" + args[2] + "'님을 찾을 수 없습니다.", NamedTextColor.RED)));
                                return true;
                            }
                            hm.clearHeadDropCooldown(target.getUniqueId());
                            player.sendMessage(manager.prefix().append(Component.text(target.getName() + "님의 머리 드롭 쿨타임을 초기화했습니다.", NamedTextColor.GREEN)));
                        }
                        return true;
                    }
                }
                boolean next = manager.toggleEnemyHeadDrop();
                Bukkit.broadcast(manager.prefix().append(Component.text(
                        "적 플레이어 처치 시 머리 드롭: " + (next ? "ON" : "OFF")
                                + " (머리 보호 쿨타임: " + hm.getHeadDropCooldownSeconds() + "초)",
                        next ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
            }

            case "serverlock", "팀고정" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                boolean next = manager.toggleServerTeamLocked();
                Bukkit.broadcast(manager.prefix().append(Component.text(
                        next ? "관리자가 서버 팀 변경(생성·초대·요청·탈퇴·해체)을 고정(잠금)했습니다."
                                : "관리자가 서버 팀 변경 고정을 해제했습니다.",
                        next ? NamedTextColor.RED : NamedTextColor.GREEN)));
            }

            case "leave", "탈퇴" -> {
                if (manager.isBlockedByServerLock(player)) {
                    player.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 탈퇴할 수 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                TeamData team = manager.getPlayerTeam(player.getUniqueId());
                if (team == null) {
                    player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                String name = team.getName();
                manager.removePlayerFromCurrentTeam(player.getUniqueId(), true, true);
                player.sendMessage(manager.prefix().append(Component.text("'" + name + "' 팀에서 탈퇴했습니다.", NamedTextColor.YELLOW)));
            }

            case "disband", "해체" -> dialogUI.openDisbandConfirmDialog(player);

            case "combatlog", "pvp", "전투이탈", "퇴장방지" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                CombatManager cbm = plugin.getCombatManager();
                if (args.length >= 2) {
                    String opt = args[1].toLowerCase();
                    if (opt.equals("clear") || opt.equals("해제")) {
                        if (args.length < 3) {
                            player.sendMessage(manager.prefix().append(Component.text("사용법: /team combatlog clear <닉네임>", NamedTextColor.RED)));
                            return true;
                        }
                        Player online = Bukkit.getPlayerExact(args[2]);
                        if (online != null) {
                            cbm.clearCombat(online, true);
                            cbm.clearPendingPenalty(online.getUniqueId());
                            player.sendMessage(manager.prefix().append(Component.text(online.getName() + "님의 PvP 전투 상태 및 대기 패널티를 해제했습니다.", NamedTextColor.GREEN)));
                        } else {
                            player.sendMessage(manager.prefix().append(Component.text("온라인 플레이어 '" + args[2] + "'님을 찾을 수 없습니다.", NamedTextColor.RED)));
                        }
                        return true;
                    }
                    if (opt.equals("on")) {
                        if (!cbm.isEnabled()) cbm.toggleEnabled();
                    } else if (opt.equals("off")) {
                        if (cbm.isEnabled()) cbm.toggleEnabled();
                    } else {
                        cbm.toggleEnabled();
                    }
                } else {
                    cbm.toggleEnabled();
                }
                boolean now = cbm.isEnabled();
                Bukkit.broadcast(manager.prefix().append(Component.text(
                        now ? "⚔ PvP 퇴장 방지(30초 전투 태그 + 이탈 시 구속·실명·위치 공개)가 활성화(ON)되었습니다!"
                                : "⚔ PvP 퇴장 방지가 비활성화(OFF)되었습니다.",
                        now ? NamedTextColor.RED : NamedTextColor.YELLOW)));
            }

            case "givehead", "머리", "머리지급" -> {
                if (!player.isOp()) {
                    player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length < 2) {
                    dialogUI.openOpGiveHeadDialog(player);
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    player.sendMessage(manager.prefix().append(Component.text("온라인 플레이어 '" + args[1] + "'님을 찾을 수 없습니다.", NamedTextColor.RED)));
                    return true;
                }
                TeamData targetTeam = manager.getPlayerTeam(target.getUniqueId());
                ItemStack head = plugin.getHeadManager().createAdminTestHead(target, targetTeam, player);
                var leftover = player.getInventory().addItem(head);
                if (!leftover.isEmpty()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), head);
                }
                player.sendMessage(manager.prefix().append(Component.text(
                        "💀 " + target.getName() + "님의 적 머리를 지급했습니다!", NamedTextColor.GREEN)));
            }

            case "status", "version", "상태", "버전" -> dialogUI.openStatusDialog(player);

            case "help", "도움말", "?" -> sendHelp(player);

            default -> dialogUI.openTeamPanel(player);
        }

        return true;
    }

    private UUID findRequesterUuid(TeamData team, String inputName) {
        for (UUID reqId : manager.getJoinRequests(team)) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(reqId);
            if (op.getName() != null && op.getName().equalsIgnoreCase(inputName)) {
                return reqId;
            }
        }
        return null;
    }

    private UUID findMemberUuid(TeamData team, String inputName) {
        for (UUID memberId : team.getMembers()) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(memberId);
            if (op.getName() != null && op.getName().equalsIgnoreCase(inputName)) {
                return memberId;
            }
        }
        return null;
    }

    private void sendHelp(Player player) {
        player.sendMessage(Component.text("========== [TeamPlugin 명령어 안내] ==========", NamedTextColor.AQUA));
        player.sendMessage(Component.text("/team (또는 /팀, /t)", NamedTextColor.YELLOW)
                .append(Component.text(" - 통합 팀 패널(Dialog UI) 열기", NamedTextColor.WHITE)));
        player.sendMessage(Component.text("/team settings", NamedTextColor.YELLOW)
                .append(Component.text(" - 팀 설정 패널 (이름/색상/정원/가입방식/아군보호/강퇴/위임/해체)", NamedTextColor.WHITE)));
        player.sendMessage(Component.text("/team create [이름] [색상] [정원]", NamedTextColor.YELLOW)
                .append(Component.text(" - 팀 생성", NamedTextColor.WHITE)));
        player.sendMessage(Component.text("/team max [인원]", NamedTextColor.YELLOW)
                .append(Component.text(" - 팀 정원 변경 (팀장)", NamedTextColor.WHITE)));
        player.sendMessage(Component.text("/team invite [닉네임] / accept / deny", NamedTextColor.YELLOW)
                .append(Component.text(" - 팀 초대 발송 및 수락·거절", NamedTextColor.WHITE)));
        player.sendMessage(Component.text("/team request [팀이름]", NamedTextColor.YELLOW)
                .append(Component.text(" - 팀 입장 요청 보내기", NamedTextColor.WHITE)));
        player.sendMessage(Component.text("/team requests / reqaccept [닉] / reqdeny [닉]", NamedTextColor.YELLOW)
                .append(Component.text(" - 입장 요청 관리·수락·거절 (팀장)", NamedTextColor.WHITE)));
        player.sendMessage(Component.text("/team rename [이름] / color [색상] / list", NamedTextColor.YELLOW)
                .append(Component.text(" - 이름·색깔(ESP) 변경 및 전체 팀 목록", NamedTextColor.WHITE)));
        player.sendMessage(Component.text("/team lock / unlock / ff", NamedTextColor.YELLOW)
                .append(Component.text(" - 초대 전용 / 요청 허용 전환, 아군 공격 방지 ON/OFF", NamedTextColor.WHITE)));
        player.sendMessage(Component.text("/team compass / ping / esp", NamedTextColor.YELLOW)
                .append(Component.text(" - 팀 나침반 소환, SOS 위치 핑, 아군 ESP ON/OFF", NamedTextColor.WHITE)));
        player.sendMessage(Component.text("/tc [메시지] (또는 !메시지)", NamedTextColor.YELLOW)
                .append(Component.text(" - 팀 전용 채팅 모드 전환 또는 한 줄 전송", NamedTextColor.WHITE)));
        player.sendMessage(Component.text("/team kick [닉] / transfer [닉] / leave / disband", NamedTextColor.YELLOW)
                .append(Component.text(" - 강퇴, 팀장 위임, 팀 탈퇴, 팀 해체", NamedTextColor.WHITE)));
        if (player.isOp()) {
            player.sendMessage(Component.text("[OP] /team admin / op / headdrop / serverlock", NamedTextColor.GOLD)
                    .append(Component.text(" - 관리자 패널, 전체관전(ESP·나침반·채팅), 적 머리드롭, 팀 고정", NamedTextColor.WHITE)));
            player.sendMessage(Component.text("[OP] /team world / border [크기] [초] / spawn [반경] [최소거리] / spread", NamedTextColor.GOLD)
                    .append(Component.text(" - 월드보더(기본 10000x10000), 스폰 분포도 설정 및 전체 원거리 분산", NamedTextColor.WHITE)));
            player.sendMessage(Component.text("[OP] /team forcedelete [팀] / forcemove [닉] [팀|none] / random [팀수] / resetall", NamedTextColor.GOLD)
                    .append(Component.text(" - 타 팀 강제 삭제, 플레이어 팀 강제 변경, 랜덤 팀 배정, 전체 초기화", NamedTextColor.WHITE)));
            player.sendMessage(Component.text("[OP] /tc @팀이름 <메시지> / /team tcsend / tcset [팀|off] / !@팀이름 메시지", NamedTextColor.GOLD)
                    .append(Component.text(" - 다른 팀 채팅에 원격 전송 및 채팅 대상 고정", NamedTextColor.WHITE)));
            player.sendMessage(Component.text("[OP] /team antixray [toggle|setup|fullsetup|refresh] / combatlog [on|off|clear 닉] / givehead [닉]", NamedTextColor.GOLD)
                    .append(Component.text(" - OP 전용 Anti-Xray 해제(일반 유저 유지) 및 Paper 권한 우회 자동 설정", NamedTextColor.WHITE)));
        }
    }

    private void handlePrivacyChange(Player player, boolean open) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (!team.getLeader().equals(player.getUniqueId()) && !player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("팀장만 팀 가입 방식을 변경할 수 있습니다.", NamedTextColor.RED)));
            return;
        }
        manager.setTeamOpen(team, open);
        manager.notifyTeam(team, Component.text("팀 가입 방식이 ", NamedTextColor.WHITE)
                .append(Component.text(open ? "🔓 입장 요청 허용 (팀장 수락 필요)" : "🔒 초대 전용 (초대 수락만 가능)",
                        open ? NamedTextColor.GREEN : NamedTextColor.RED))
                .append(Component.text("(으)로 변경되었습니다.", NamedTextColor.WHITE)));
    }

    private void handleTeamChatCommand(Player player, String[] args, int startIdx) {
        // OP 전용: /tc @팀이름 <메시지> (또는 /team chat @팀이름 <메시지>)
        if (player.isOp() && args.length > startIdx && args[startIdx].startsWith("@") && args[startIdx].length() > 1) {
            String targetTeamName = args[startIdx].substring(1);
            TeamData targetTeam = manager.getTeamByName(targetTeamName);
            if (targetTeam == null) {
                player.sendMessage(manager.prefix().append(Component.text("'" + targetTeamName + "' 팀을 찾을 수 없습니다.", NamedTextColor.RED)));
                return;
            }
            if (args.length <= startIdx + 1) {
                dialogUI.openOpSendTeamChatDialog(player, targetTeam.getId());
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (int i = startIdx + 1; i < args.length; i++) {
                if (i > startIdx + 1) sb.append(" ");
                sb.append(args[i]);
            }
            manager.sendTeamChatToTeam(player, targetTeam, sb.toString());
            return;
        }

        TeamData opTarget = manager.getOpChatTargetTeam(player);
        if (!manager.hasTeam(player.getUniqueId()) && opTarget == null) {
            if (player.isOp()) {
                player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다. 다른 팀에 보내려면 /tc @팀이름 <메시지> 또는 /team tcsend 를 사용하세요.", NamedTextColor.YELLOW)));
            } else {
                player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            }
            return;
        }
        if (args.length <= startIdx) {
            boolean enabled = manager.toggleTeamChat(player.getUniqueId());
            String destLabel = opTarget != null ? "[" + opTarget.getName() + "] 팀(OP 고정)" : "소속 팀";
            player.sendMessage(manager.prefix().append(Component.text(
                    enabled ? "팀 전용 채팅 모드: ON (일반 채팅이 " + destLabel + "에게만 전송됩니다)"
                            : "팀 전용 채팅 모드: OFF",
                    enabled ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
        } else {
            StringBuilder sb = new StringBuilder();
            for (int i = startIdx; i < args.length; i++) {
                if (i > startIdx) sb.append(" ");
                sb.append(args[i]);
            }
            manager.sendTeamChatMessage(player, sb.toString());
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (command.getName().equalsIgnoreCase("tc")) {
            if (sender.isOp() && args.length == 1) {
                List<String> list = new ArrayList<>();
                for (TeamData td : manager.getAllTeams()) {
                    list.add("@" + td.getName());
                }
                return list;
            }
            return List.of();
        }
        if (args.length == 1) {
            List<String> subs = new ArrayList<>(Arrays.asList(
                    "panel", "settings", "create", "max", "invite", "accept", "deny",
                    "request", "requests", "reqaccept", "reqdeny",
                    "rename", "color", "lock", "unlock", "ff", "kick", "transfer",
                    "list", "compass", "ping", "chat", "esp", "leave", "disband", "status", "version", "help"
            ));
            if (sender.isOp()) {
                subs.addAll(Arrays.asList("admin", "world", "border", "spawn", "spread", "forcedelete", "forcemove", "random", "resetall", "tcsend", "tcset", "antixray", "combatlog", "givehead", "op", "headdrop", "serverlock"));
            }
            return subs;
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase();
            if (sub.equals("color") || sub.equals("색깔") || sub.equals("색상")) {
                List<String> colors = new ArrayList<>();
                for (TeamColor tc : TeamColor.getAvailableColors(sender)) {
                    colors.add(tc.getKoreanName());
                }
                return colors;
            }
            if (sub.equals("request") || sub.equals("req") || sub.equals("join") || sub.equals("move")
                    || sub.equals("요청") || sub.equals("입장요청") || sub.equals("가입요청") || sub.equals("옮기기")) {
                List<String> names = new ArrayList<>();
                for (TeamData td : manager.getAllTeams()) {
                    names.add(td.getName());
                }
                return names;
            }
            if (sub.equals("reqaccept") || sub.equals("요청수락") || sub.equals("승인")
                    || sub.equals("reqdeny") || sub.equals("요청거절") || sub.equals("거부")) {
                if (sender instanceof Player p) {
                    TeamData myTeam = manager.getPlayerTeam(p.getUniqueId());
                    if (myTeam != null) {
                        List<String> reqNames = new ArrayList<>();
                        for (UUID rId : manager.getJoinRequests(myTeam)) {
                            OfflinePlayer op = Bukkit.getOfflinePlayer(rId);
                            if (op.getName() != null) reqNames.add(op.getName());
                        }
                        return reqNames;
                    }
                }
                return List.of();
            }
            if (sender.isOp()) {
                if (sub.equals("tcsend") || sub.equals("chatto") || sub.equals("팀채팅전송") || sub.equals("채팅전송") || sub.equals("팀채팅보내기")) {
                    List<String> names = new ArrayList<>();
                    for (TeamData td : manager.getAllTeams()) {
                        names.add(td.getName());
                    }
                    return names;
                }
                if (sub.equals("tcset") || sub.equals("chattarget") || sub.equals("채팅대상") || sub.equals("채팅고정")) {
                    List<String> names = new ArrayList<>();
                    names.add("off");
                    for (TeamData td : manager.getAllTeams()) {
                        names.add(td.getName());
                    }
                    return names;
                }
                if (sub.equals("headdrop") || sub.equals("머리드롭")) {
                    return Arrays.asList("toggle", "cooldown", "clear");
                }
                if (sub.equals("combatlog") || sub.equals("pvp") || sub.equals("전투이탈") || sub.equals("퇴장방지")) {
                    return Arrays.asList("on", "off", "clear");
                }
                if (sub.equals("antixray") || sub.equals("xray") || sub.equals("안티엑스레이") || sub.equals("엑스레이")) {
                    return Arrays.asList("toggle", "on", "off", "setup", "fullsetup", "refresh");
                }
                if (sub.equals("forcedelete") || sub.equals("강제삭제") || sub.equals("팀삭제")) {
                    List<String> names = new ArrayList<>();
                    for (TeamData td : manager.getAllTeams()) {
                        names.add(td.getName());
                    }
                    return names;
                }
                if (sub.equals("forcemove") || sub.equals("강제이동") || sub.equals("강제변경") || sub.equals("givehead") || sub.equals("머리지급")) {
                    List<String> players = new ArrayList<>();
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        players.add(p.getName());
                    }
                    return players;
                }
                if (sub.equals("random") || sub.equals("랜덤배정") || sub.equals("랜덤팀")) {
                    return Arrays.asList("2", "3", "4", "6", "8");
                }
                if (sub.equals("border") || sub.equals("worldborder") || sub.equals("월드보더") || sub.equals("보더")) {
                    return Arrays.asList("10000", "5000", "3000", "1000", "center", "netherscale", "reset");
                }
                if (sub.equals("spawn") || sub.equals("스폰") || sub.equals("스폰범위") || sub.equals("분포도")) {
                    return Arrays.asList("4500", "3000", "2000", "1000", "toggle");
                }
            }
            if (sub.equals("max") || sub.equals("limit") || sub.equals("정원") || sub.equals("팀정원")) {
                return Arrays.asList("2", "3", "4", "5", "6", "8", "10");
            }
            if (sub.equals("invite") || sub.equals("초대") || sub.equals("kick") || sub.equals("강퇴")
                    || sub.equals("transfer") || sub.equals("위임") || sub.equals("팀장위임")) {
                List<String> players = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    players.add(p.getName());
                }
                return players;
            }
        }
        if (args.length == 3) {
            String sub = args[0].toLowerCase();
            if (sub.equals("create") || sub.equals("생성")) {
                List<String> colors = new ArrayList<>();
                for (TeamColor tc : TeamColor.getAvailableColors(sender)) {
                    colors.add(tc.getKoreanName());
                }
                return colors;
            }
            if (sender.isOp() && (sub.equals("headdrop") || sub.equals("머리드롭"))) {
                if (args[1].equalsIgnoreCase("cooldown") || args[1].equals("쿨타임")) {
                    return Arrays.asList("120", "180", "300", "60", "0");
                }
                if (args[1].equalsIgnoreCase("clear") || args[1].equals("초기화")) {
                    List<String> opts = new ArrayList<>();
                    opts.add("all");
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        opts.add(p.getName());
                    }
                    return opts;
                }
            }
            if (sender.isOp() && (sub.equals("combatlog") || sub.equals("pvp") || sub.equals("전투이탈") || sub.equals("퇴장방지"))) {
                List<String> players = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    players.add(p.getName());
                }
                return players;
            }
            if (sender.isOp() && (sub.equals("forcemove") || sub.equals("강제이동") || sub.equals("강제변경"))) {
                List<String> opts = new ArrayList<>();
                opts.add("none");
                for (TeamData td : manager.getAllTeams()) {
                    opts.add(td.getName());
                }
                return opts;
            }
        }
        return List.of();
    }
}
