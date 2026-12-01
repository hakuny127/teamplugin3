package com.kaiser.teamplugin;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@SuppressWarnings("UnstableApiUsage")
public class TeamDialogUI {
    private final TeamPlugin plugin;
    private final TeamManager manager;

    public TeamDialogUI(TeamPlugin plugin, TeamManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    private ClickCallback.Options oneUse() {
        return ClickCallback.Options.builder().uses(1).build();
    }

    private void runNextTick(Runnable task) {
        Bukkit.getScheduler().runTask(plugin, task);
    }

    private Component onOffTag(boolean enabled) {
        return Component.text(enabled ? "[ON]" : "[OFF]", enabled ? NamedTextColor.GREEN : NamedTextColor.RED);
    }

    /**
     * 통합 팀 패널 (/team 또는 /team panel)
     */
    public void openTeamPanel(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        TeamData pendingInvite = manager.getPendingInvite(player.getUniqueId());
        boolean opSpec = manager.isOpSpectator(player);

        List<DialogBody> bodies = new ArrayList<>();
        List<ActionButton> actions = new ArrayList<>();

        if (team == null) {
            bodies.add(DialogBody.plainMessage(Component.text("현재 소속된 팀이 없습니다. 팀을 생성하거나, 초대 수락 / 입장 요청으로 합류하세요.", NamedTextColor.GRAY)));
            bodies.add(DialogBody.plainMessage(
                    Component.text("적 머리 드롭: ", NamedTextColor.GRAY)
                            .append(onOffTag(manager.isEnemyHeadDropEnabled()))
                            .append(Component.text("  |  서버 팀 고정: ", NamedTextColor.GRAY))
                            .append(onOffTag(manager.isServerTeamLocked()))
            ));

            if (player.isOp()) {
                bodies.add(DialogBody.plainMessage(
                        Component.text("[OP] 전체 팀 관전 모드: ", NamedTextColor.GOLD)
                                .append(onOffTag(opSpec))
                ));
            }

            if (pendingInvite != null) {
                bodies.add(DialogBody.plainMessage(
                        Component.text("✉ 받은 팀 초대: ", NamedTextColor.YELLOW)
                                .append(Component.text("[" + pendingInvite.getName() + "] ", pendingInvite.getColor().getColor()))
                                .append(Component.text("(" + pendingInvite.getMembers().size() + "/" + pendingInvite.getMaxMembers() + "명)", NamedTextColor.GRAY))
                ));
                actions.add(ActionButton.builder(Component.text("✔ 초대 수락하기", NamedTextColor.GREEN))
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> acceptInviteAction(p));
                            }
                        }, oneUse()))
                        .build());
            }

            actions.add(ActionButton.builder(Component.text("➕ 새 팀 생성", NamedTextColor.AQUA))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openCreateDialog(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("📨 팀 입장 요청 보내기", NamedTextColor.YELLOW))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openSendJoinRequestDialog(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("📋 전체 팀 목록", NamedTextColor.WHITE))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openTeamListDialog(p));
                        }
                    }, oneUse()))
                    .build());

            if (player.isOp() && opSpec) {
                actions.add(ActionButton.builder(Component.text("🧭 [OP] 관전 나침반 소환", NamedTextColor.GOLD))
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> plugin.getCompassManager().summonCompass(p));
                            }
                        }, oneUse()))
                        .build());
                actions.add(ActionButton.builder(Component.text("🎯 [OP] 타겟 빠른 선택", NamedTextColor.YELLOW))
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> openCompassTargetDialog(p));
                            }
                        }, oneUse()))
                        .build());
            }
        } else {
            boolean espActive = plugin.getEspManager().isActive();
            boolean espOn = manager.isEspEnabled(player.getUniqueId());
            boolean chatOn = manager.isTeamChatEnabled(player.getUniqueId());
            boolean isOpen = team.isOpen();
            boolean ffProtected = team.isFriendlyFireProtected();
            boolean isLeaderOrOp = team.getLeader().equals(player.getUniqueId()) || player.isOp();
            List<UUID> joinRequests = manager.getJoinRequests(team);

            bodies.add(DialogBody.plainMessage(
                    Component.text("팀: ", NamedTextColor.GRAY)
                            .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                            .append(Component.text(" (" + team.getMembers().size() + "/" + team.getMaxMembers() + "명"
                                    + (team.getLeader().equals(player.getUniqueId()) ? " · 팀장" : "") + ")  |  ", NamedTextColor.WHITE))
                            .append(Component.text(isOpen ? "🔓 요청허용" : "🔒 초대전용", isOpen ? NamedTextColor.GREEN : NamedTextColor.RED))
            ));
            bodies.add(DialogBody.plainMessage(
                    Component.text("아군보호: ", NamedTextColor.GRAY).append(onOffTag(ffProtected))
                            .append(Component.text("  |  아군 ESP: ", NamedTextColor.GRAY))
                            .append(!espActive ? Component.text("[PE필요]", NamedTextColor.RED) : onOffTag(espOn))
                            .append(Component.text("  |  팀채팅: ", NamedTextColor.GRAY)).append(onOffTag(chatOn))
            ));

            if (isLeaderOrOp && !joinRequests.isEmpty()) {
                bodies.add(DialogBody.plainMessage(
                        Component.text("📩 대기 중인 팀 입장 요청: ", NamedTextColor.YELLOW)
                                .append(Component.text(joinRequests.size() + "건", NamedTextColor.GREEN))
                ));
            }

            if (pendingInvite != null) {
                bodies.add(DialogBody.plainMessage(
                        Component.text("✉ 받은 팀 초대: ", NamedTextColor.YELLOW)
                                .append(Component.text("[" + pendingInvite.getName() + "]", pendingInvite.getColor().getColor()))
                ));
                actions.add(ActionButton.builder(Component.text("✔ 받은 초대 수락", NamedTextColor.GREEN))
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> acceptInviteAction(p));
                            }
                        }, oneUse()))
                        .build());
            }

            if (isLeaderOrOp) {
                Component reqLabel = joinRequests.isEmpty()
                        ? Component.text("📩 입장 요청 관리 (0)", NamedTextColor.GRAY)
                        : Component.text("📩 입장 요청 관리 (" + joinRequests.size() + ")", NamedTextColor.GREEN);
                actions.add(ActionButton.builder(reqLabel)
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> openManageJoinRequestsDialog(p));
                            }
                        }, oneUse()))
                        .build());
            }

            // --- 핵심 유틸리티 ---
            actions.add(ActionButton.builder(Component.text("🧭 팀 나침반 소환", NamedTextColor.AQUA))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> plugin.getCompassManager().summonCompass(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("🎯 타겟 빠른 선택", NamedTextColor.YELLOW))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openCompassTargetDialog(p));
                        }
                    }, oneUse()))
                    .build());

            long sosCooldown = plugin.getCompassManager().getSosCooldownRemainingSeconds(player.getUniqueId());
            if (sosCooldown > 0L) {
                actions.add(ActionButton.builder(Component.text("⏳ SOS 쿨타임 (" + sosCooldown + "초)", NamedTextColor.GRAY))
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> {
                                    if (plugin.getCompassManager().isSosOnCooldown(p.getUniqueId())) {
                                        plugin.getCompassManager().notifySosCooldown(p);
                                        openTeamPanel(p);
                                    } else {
                                        plugin.getCompassManager().triggerSosPing(p);
                                    }
                                });
                            }
                        }, oneUse()))
                        .build());
            } else {
                actions.add(ActionButton.builder(Component.text("⚠ SOS 위치 핑 보내기", NamedTextColor.GOLD))
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> plugin.getCompassManager().triggerSosPing(p));
                            }
                        }, oneUse()))
                        .build());
            }

            actions.add(ActionButton.builder(Component.text("✉ 팀원 초대", NamedTextColor.GREEN))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openInviteDialog(p));
                        }
                    }, oneUse()))
                    .build());

            // --- 개인 ON/OFF 스위치 ---
            actions.add(ActionButton.builder(
                    Component.text("👁 아군 ESP: ", NamedTextColor.WHITE).append(onOffTag(espOn)))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                if (!plugin.getEspManager().isActive()) {
                                    p.sendMessage(manager.prefix().append(Component.text("아군 전용 ESP를 쓰려면 서버 plugins 폴더에 PacketEvents를 설치해주세요.", NamedTextColor.RED)));
                                    return;
                                }
                                boolean enabled = manager.toggleEsp(p.getUniqueId());
                                p.sendMessage(manager.prefix().append(Component.text("아군 전용 ESP: " + (enabled ? "ON" : "OFF"), enabled ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
                                openTeamPanel(p);
                            });
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(
                    Component.text("💬 팀 채팅: ", NamedTextColor.WHITE).append(onOffTag(chatOn)))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                boolean enabled = manager.toggleTeamChat(p.getUniqueId());
                                p.sendMessage(manager.prefix().append(Component.text(
                                        enabled ? "팀 전용 채팅: ON (일반 채팅이 팀원에게만 전송됩니다)"
                                                : "팀 전용 채팅: OFF (!메시지로 한 줄 전송 가능)",
                                        enabled ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
                                openTeamPanel(p);
                            });
                        }
                    }, oneUse()))
                    .build());

            // --- 설정 / 목록 / 다른 팀 입장 요청 / 탈퇴 ---
            actions.add(ActionButton.builder(Component.text("⚙ 팀 설정 패널", NamedTextColor.AQUA))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openTeamSettingsPanel(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("📋 전체 팀 목록", NamedTextColor.WHITE))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openTeamListDialog(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("📨 다른 팀 입장 요청", NamedTextColor.YELLOW))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openSendJoinRequestDialog(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("🚪 팀 탈퇴", NamedTextColor.RED))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                if (manager.isBlockedByServerLock(p)) {
                                    p.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 탈퇴할 수 없습니다.", NamedTextColor.RED)));
                                    return;
                                }
                                TeamData current = manager.getPlayerTeam(p.getUniqueId());
                                if (current != null) {
                                    String name = current.getName();
                                    manager.removePlayerFromCurrentTeam(p.getUniqueId(), true, true);
                                    p.sendMessage(manager.prefix().append(Component.text("'" + name + "' 팀에서 탈퇴했습니다.", NamedTextColor.YELLOW)));
                                }
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        // OP 전용 관리자 패널 진입 버튼
        if (player.isOp()) {
            actions.add(ActionButton.builder(Component.text("👑 OP 관리자 패널", NamedTextColor.GOLD))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openOpAdminPanel(p));
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton closeBtn = ActionButton.builder(Component.text("닫기", NamedTextColor.GRAY)).width(120).build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("★ 통합 팀 패널 ★", NamedTextColor.AQUA))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(actions).columns(2).exitAction(closeBtn).build())
        );

        player.showDialog(dialog);
    }

    /**
     * ⚙ 팀 설정 패널 (이름, 색깔, 정원 변경, 입장 요청 허용/초대 전용, 아군 보호, 강퇴, 팀장 위임, 해체)
     */
    public void openTeamSettingsPanel(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }

        boolean isLeaderOrOp = team.getLeader().equals(player.getUniqueId()) || player.isOp();
        boolean isOpen = team.isOpen();
        boolean ffProtected = team.isFriendlyFireProtected();

        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(
                        Component.text("팀: ", NamedTextColor.GRAY)
                                .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                                .append(Component.text("  |  정원: ", NamedTextColor.GRAY))
                                .append(Component.text(team.getMembers().size() + "/" + team.getMaxMembers() + "명", NamedTextColor.WHITE))
                                .append(Component.text("  |  색상: ", NamedTextColor.GRAY))
                                .append(Component.text(team.getColor().getKoreanName(), team.getColor().getColor()))
                ),
                DialogBody.plainMessage(
                        Component.text("가입 방식: ", NamedTextColor.GRAY)
                                .append(Component.text(isOpen ? "🔓 입장 요청 허용 (수락 필요)" : "🔒 초대 전용 (초대 수락만)",
                                        isOpen ? NamedTextColor.GREEN : NamedTextColor.RED))
                                .append(Component.text("  |  아군보호: ", NamedTextColor.GRAY))
                                .append(onOffTag(ffProtected))
                )
        );

        List<ActionButton> actions = new ArrayList<>();

        actions.add(ActionButton.builder(Component.text("✏ 팀 이름 변경", NamedTextColor.YELLOW))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openRenameDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🎨 팀 색깔 변경 (ESP)", team.getColor().getColor()))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openColorDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text("👥 팀 정원 변경 (" + team.getMembers().size() + "/" + team.getMaxMembers() + ")", NamedTextColor.AQUA))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openMaxMembersDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text(isOpen ? "🔓 가입방식: " : "🔒 가입방식: ", NamedTextColor.WHITE)
                        .append(Component.text(isOpen ? "[요청허용]" : "[초대전용]", isOpen ? NamedTextColor.GREEN : NamedTextColor.RED)))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            TeamData current = manager.getPlayerTeam(p.getUniqueId());
                            if (current == null) return;
                            if (!current.getLeader().equals(p.getUniqueId()) && !p.isOp()) {
                                p.sendMessage(manager.prefix().append(Component.text("팀장만 가입 방식을 변경할 수 있습니다.", NamedTextColor.RED)));
                                return;
                            }
                            boolean nextOpen = !current.isOpen();
                            manager.setTeamOpen(current, nextOpen);
                            manager.notifyTeam(current, Component.text("팀 가입 방식이 ", NamedTextColor.WHITE)
                                    .append(Component.text(nextOpen ? "🔓 입장 요청 허용 (팀장 수락 필요)" : "🔒 초대 전용 (초대 수락만 가능)",
                                            nextOpen ? NamedTextColor.GREEN : NamedTextColor.RED))
                                    .append(Component.text("(으)로 변경되었습니다.", NamedTextColor.WHITE)));
                            openTeamSettingsPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text("🛡 아군 공격 방지: ", NamedTextColor.WHITE).append(onOffTag(ffProtected)))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            TeamData current = manager.getPlayerTeam(p.getUniqueId());
                            if (current == null) return;
                            if (!current.getLeader().equals(p.getUniqueId()) && !p.isOp()) {
                                p.sendMessage(manager.prefix().append(Component.text("팀장만 아군 공격 방지 설정을 변경할 수 있습니다.", NamedTextColor.RED)));
                                return;
                            }
                            boolean next = manager.toggleFriendlyFireProtected(current);
                            manager.notifyTeam(current, Component.text("아군 공격 방지(Friendly Fire 보호)가 ", NamedTextColor.WHITE)
                                    .append(Component.text(next ? "ON (팀원 보호)" : "OFF (팀원 공격 가능)",
                                            next ? NamedTextColor.GREEN : NamedTextColor.RED))
                                    .append(Component.text("(으)로 변경되었습니다.", NamedTextColor.WHITE)));
                            openTeamSettingsPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        if (isLeaderOrOp) {
            actions.add(ActionButton.builder(Component.text("🚫 팀원 강퇴", NamedTextColor.RED))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openKickDialog(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("👑 팀장 위임", NamedTextColor.GOLD))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openTransferLeaderDialog(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("💥 팀 해체", NamedTextColor.DARK_RED))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openDisbandConfirmDialog(p));
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 팀 패널로 돌아가기", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("⚙ 팀 설정 패널", NamedTextColor.AQUA))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(actions).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    /**
     * 👥 팀 정원 바꾸기 Dialog
     */
    public void openMaxMembersDialog(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (!team.getLeader().equals(player.getUniqueId()) && !player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("팀장만 팀 정원을 변경할 수 있습니다.", NamedTextColor.RED)));
            return;
        }

        ActionButton confirmBtn = ActionButton.builder(Component.text("정원 변경", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        String raw = view.getText("max_members");
                        runNextTick(() -> {
                            TeamData current = manager.getPlayerTeam(p.getUniqueId());
                            if (current == null) return;
                            if (!current.getLeader().equals(p.getUniqueId()) && !p.isOp()) {
                                p.sendMessage(manager.prefix().append(Component.text("팀장만 팀 정원을 변경할 수 있습니다.", NamedTextColor.RED)));
                                return;
                            }
                            int parsed;
                            try {
                                parsed = Integer.parseInt(raw != null ? raw.trim() : "");
                            } catch (NumberFormatException ex) {
                                p.sendMessage(manager.prefix().append(Component.text("숫자(" + TeamData.MIN_MAX_MEMBERS + "~" + TeamData.MAX_ALLOWED_MEMBERS + ")를 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            if (parsed < TeamData.MIN_MAX_MEMBERS || parsed > TeamData.MAX_ALLOWED_MEMBERS) {
                                p.sendMessage(manager.prefix().append(Component.text("팀 정원은 " + TeamData.MIN_MAX_MEMBERS + "명 ~ " + TeamData.MAX_ALLOWED_MEMBERS + "명 사이로 설정해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            if (parsed < current.getMembers().size()) {
                                p.sendMessage(manager.prefix().append(Component.text("현재 팀원 수(" + current.getMembers().size() + "명)보다 적게 정원을 설정할 수 없습니다.", NamedTextColor.RED)));
                                return;
                            }
                            if (manager.setTeamMaxMembers(current, parsed)) {
                                manager.notifyTeam(current, Component.text("팀 정원이 ", NamedTextColor.WHITE)
                                        .append(Component.text(parsed + "명", NamedTextColor.AQUA))
                                        .append(Component.text("(으)로 변경되었습니다! (현재 " + current.getMembers().size() + "/" + parsed + "명)", NamedTextColor.WHITE)));
                                openTeamSettingsPanel(p);
                            }
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton backBtn = ActionButton.builder(Component.text("뒤로가기", NamedTextColor.GRAY))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamSettingsPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("👥 팀 정원 바꾸기", NamedTextColor.AQUA))
                        .body(List.of(
                                DialogBody.plainMessage(
                                        Component.text("현재 인원 / 정원: ", NamedTextColor.GRAY)
                                                .append(Component.text(team.getMembers().size() + " / " + team.getMaxMembers() + "명", NamedTextColor.WHITE))
                                ),
                                DialogBody.plainMessage(Component.text("새 팀 정원을 입력하세요 (" + team.getMembers().size() + " ~ " + TeamData.MAX_ALLOWED_MEMBERS + "명)", NamedTextColor.GRAY))
                        ))
                        .inputs(List.of(
                                DialogInput.text("max_members", Component.text("새 팀 정원 (숫자 입력)"))
                                        .initial(String.valueOf(team.getMaxMembers()))
                                        .maxLength(3)
                                        .width(200)
                                        .build()
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(confirmBtn, backBtn))
        );

        player.showDialog(dialog);
    }

    /**
     * 📨 팀 입장 요청 보내기 Dialog (무단 입장 절대 불가, 요청 후 팀장 수락 필요)
     */
    public void openSendJoinRequestDialog(Player player) {
        if (manager.isBlockedByServerLock(player)) {
            player.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 입장 요청을 보낼 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        TeamData current = manager.getPlayerTeam(player.getUniqueId());
        List<ActionButton> teamButtons = new ArrayList<>();

        for (TeamData team : manager.getAllTeams()) {
            if (current != null && current.getId().equals(team.getId())) continue;

            String targetTeamId = team.getId();
            boolean locked = !team.isOpen();
            boolean full = team.isFull();
            boolean alreadyReq = manager.hasJoinRequest(team, player.getUniqueId());

            Component badge = locked
                    ? Component.text("🔒 ", NamedTextColor.RED)
                    : (full ? Component.text("[만원] ", NamedTextColor.RED) : Component.text("🔓 ", NamedTextColor.GREEN));

            Component suffix = alreadyReq
                    ? Component.text(" [요청됨]", NamedTextColor.YELLOW)
                    : Component.text(" (" + team.getMembers().size() + "/" + team.getMaxMembers() + ")", NamedTextColor.GRAY);

            Component label = badge
                    .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                    .append(suffix);

            teamButtons.add(ActionButton.builder(label)
                    .width(165)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                TeamData target = manager.getTeamById(targetTeamId);
                                if (target == null) {
                                    p.sendMessage(manager.prefix().append(Component.text("해당 팀이 존재하지 않습니다.", NamedTextColor.RED)));
                                    return;
                                }
                                sendJoinRequest(p, target);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 팀 패널로 돌아가기", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamPanel(p));
                    }
                }, oneUse()))
                .build();

        if (teamButtons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("📨 팀 입장 요청 보내기", NamedTextColor.YELLOW))
                            .body(List.of(DialogBody.plainMessage(Component.text("입장 요청을 보낼 수 있는 다른 팀이 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            player.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("📨 팀 입장 요청 보내기", NamedTextColor.YELLOW))
                        .body(List.of(DialogBody.plainMessage(Component.text("입장 요청을 보낼 팀을 선택하세요. 해당 팀장이 수락해야 합류됩니다. (🔒는 초대 전용)", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(teamButtons).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    /**
     * 팀 입장 요청 발송 처리 + 대상 팀장에게 수락/거절 Dialog 팝업
     */
    public void sendJoinRequest(Player requester, TeamData targetTeam) {
        if (manager.isBlockedByServerLock(requester)) {
            requester.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 입장 요청을 보낼 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (targetTeam == null) {
            requester.sendMessage(manager.prefix().append(Component.text("해당 팀을 찾을 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (targetTeam.isMember(requester.getUniqueId())) {
            requester.sendMessage(manager.prefix().append(Component.text("이미 해당 팀에 소속되어 있습니다.", NamedTextColor.RED)));
            return;
        }
        if (!targetTeam.isOpen()) {
            requester.sendMessage(manager.prefix().append(Component.text("🔒 '" + targetTeam.getName() + "' 팀은 초대 전용 상태입니다. 팀 초대를 받아 수락해야 입장할 수 있습니다.", NamedTextColor.RED)));
            return;
        }
        if (targetTeam.isFull()) {
            requester.sendMessage(manager.prefix().append(Component.text("'" + targetTeam.getName() + "' 팀의 정원이 가득 찼습니다! (" + targetTeam.getMembers().size() + "/" + targetTeam.getMaxMembers() + "명)", NamedTextColor.RED)));
            return;
        }
        if (!manager.addJoinRequest(targetTeam, requester.getUniqueId())) {
            requester.sendMessage(manager.prefix().append(Component.text("이미 '" + targetTeam.getName() + "' 팀에 입장 요청을 보냈습니다. 팀장의 수락을 기다려주세요.", NamedTextColor.YELLOW)));
            return;
        }

        requester.sendMessage(manager.prefix()
                .append(Component.text("[" + targetTeam.getName() + "]", targetTeam.getColor().getColor()))
                .append(Component.text(" 팀에 입장 요청을 보냈습니다! 팀장이 수락하면 합류됩니다.", NamedTextColor.GREEN)));

        Component teamAlert = Component.text("📩 ", NamedTextColor.YELLOW)
                .append(Component.text(requester.getName(), NamedTextColor.WHITE))
                .append(Component.text("님이 팀 입장 요청을 보냈습니다! ", NamedTextColor.YELLOW))
                .append(Component.text("(/team reqaccept " + requester.getName() + " 또는 패널에서 수락)", NamedTextColor.AQUA));
        manager.notifyTeam(targetTeam, teamAlert);

        Player leader = Bukkit.getPlayer(targetTeam.getLeader());
        if (leader != null && leader.isOnline()) {
            leader.playSound(leader.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.3f);
            openJoinRequestConfirmDialog(leader, targetTeam, requester.getUniqueId(), requester.getName());
        }
    }

    /**
     * 팀장에게 뜨는 입장 요청 수락/거절 팝업 Dialog
     */
    public void openJoinRequestConfirmDialog(Player leader, TeamData team, UUID requesterId, String requesterName) {
        ActionButton acceptBtn = ActionButton.builder(Component.text("✔ 요청 수락", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> acceptJoinRequestAction(p, requesterId, requesterName));
                    }
                }, oneUse()))
                .build();

        ActionButton denyBtn = ActionButton.builder(Component.text("✖ 요청 거절", NamedTextColor.RED))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> denyJoinRequestAction(p, requesterId, requesterName));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("📩 팀 입장 요청 도착!", NamedTextColor.YELLOW))
                        .body(List.of(
                                DialogBody.plainMessage(
                                        Component.text(requesterName, NamedTextColor.WHITE)
                                                .append(Component.text("님이 ", NamedTextColor.GRAY))
                                                .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                                                .append(Component.text(" 팀에 입장 요청을 보냈습니다.", NamedTextColor.GRAY))
                                ),
                                DialogBody.plainMessage(
                                        Component.text("현재 팀 정원: " + team.getMembers().size() + " / " + team.getMaxMembers() + "명", NamedTextColor.AQUA)
                                )
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(acceptBtn, denyBtn))
        );

        leader.showDialog(dialog);
    }

    /**
     * 📩 팀장용 대기 중인 입장 요청 관리 목록 Dialog
     */
    public void openManageJoinRequestsDialog(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (!team.getLeader().equals(player.getUniqueId()) && !player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("팀장만 입장 요청을 수락/거절할 수 있습니다.", NamedTextColor.RED)));
            return;
        }

        List<UUID> requests = manager.getJoinRequests(team);
        List<ActionButton> buttons = new ArrayList<>();

        for (UUID reqId : requests) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(reqId);
            String reqName = op.getName() != null ? op.getName() : "알수없음";
            boolean online = op.isOnline();

            buttons.add(ActionButton.builder(
                    Component.text("✔ 수락: " + reqName, online ? NamedTextColor.GREEN : NamedTextColor.YELLOW))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                acceptJoinRequestAction(p, reqId, reqName);
                                openManageJoinRequestsDialog(p);
                            });
                        }
                    }, oneUse()))
                    .build());

            buttons.add(ActionButton.builder(
                    Component.text("✖ 거절: " + reqName, NamedTextColor.RED))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                denyJoinRequestAction(p, reqId, reqName);
                                openManageJoinRequestsDialog(p);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 팀 패널로 돌아가기", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamPanel(p));
                    }
                }, oneUse()))
                .build();

        if (buttons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("📩 받은 입장 요청 관리", NamedTextColor.YELLOW))
                            .body(List.of(DialogBody.plainMessage(Component.text("현재 대기 중인 팀 입장 요청이 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            player.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("📩 받은 입장 요청 관리 (" + requests.size() + "건)", NamedTextColor.YELLOW))
                        .body(List.of(
                                DialogBody.plainMessage(Component.text("현재 팀 정원: " + team.getMembers().size() + " / " + team.getMaxMembers() + "명", NamedTextColor.AQUA)),
                                DialogBody.plainMessage(Component.text("수락할 플레이어 또는 거절할 플레이어를 선택하세요.", NamedTextColor.GRAY))
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    public void acceptJoinRequestAction(Player approver, UUID requesterId, String requesterName) {
        if (manager.isBlockedByServerLock(approver)) {
            approver.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 요청을 수락할 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        TeamData team = manager.getPlayerTeam(approver.getUniqueId());
        if (team == null) {
            approver.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (!team.getLeader().equals(approver.getUniqueId()) && !approver.isOp()) {
            approver.sendMessage(manager.prefix().append(Component.text("팀장만 입장 요청을 수락할 수 있습니다.", NamedTextColor.RED)));
            return;
        }
        if (!manager.hasJoinRequest(team, requesterId)) {
            approver.sendMessage(manager.prefix().append(Component.text("해당 플레이어의 입장 요청이 존재하지 않습니다.", NamedTextColor.RED)));
            return;
        }

        TeamManager.JoinResult result = manager.approveJoinOrMove(requesterId, team);
        switch (result) {
            case SUCCESS -> {
                manager.notifyTeam(team, Component.text(requesterName + "님의 입장 요청이 수락되어 팀에 합류했습니다! ", NamedTextColor.GREEN)
                        .append(Component.text("(" + team.getMembers().size() + "/" + team.getMaxMembers() + "명)", NamedTextColor.GRAY)));
            }
            case TEAM_FULL -> {
                approver.sendMessage(manager.prefix().append(Component.text("팀 정원이 가득 차서 수락할 수 없습니다! (" + team.getMembers().size() + "/" + team.getMaxMembers() + "명) 팀 정원을 먼저 늘려주세요.", NamedTextColor.RED)));
            }
            case ALREADY_IN_TEAM -> {
                manager.removeJoinRequest(team, requesterId);
                approver.sendMessage(manager.prefix().append(Component.text("이미 같은 팀에 소속된 플레이어입니다.", NamedTextColor.YELLOW)));
            }
            default -> approver.sendMessage(manager.prefix().append(Component.text("입장 요청을 처리할 수 없습니다.", NamedTextColor.RED)));
        }
    }

    public void denyJoinRequestAction(Player approver, UUID requesterId, String requesterName) {
        TeamData team = manager.getPlayerTeam(approver.getUniqueId());
        if (team == null) {
            approver.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (!team.getLeader().equals(approver.getUniqueId()) && !approver.isOp()) {
            approver.sendMessage(manager.prefix().append(Component.text("팀장만 입장 요청을 거절할 수 있습니다.", NamedTextColor.RED)));
            return;
        }
        if (manager.removeJoinRequest(team, requesterId)) {
            approver.sendMessage(manager.prefix().append(Component.text(requesterName + "님의 팀 입장 요청을 거절했습니다.", NamedTextColor.YELLOW)));
            Player onlineReq = Bukkit.getPlayer(requesterId);
            if (onlineReq != null && onlineReq.isOnline()) {
                onlineReq.sendMessage(manager.prefix()
                        .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                        .append(Component.text(" 팀에서 입장 요청을 거절했습니다.", NamedTextColor.RED)));
            }
        } else {
            approver.sendMessage(manager.prefix().append(Component.text("해당 플레이어의 입장 요청이 존재하지 않습니다.", NamedTextColor.RED)));
        }
    }

    /**
     * 👑 OP 관리자 패널
     */
    public void openOpAdminPanel(Player player) {
        if (!player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }

        boolean opSpec = manager.isOpSpectator(player);
        boolean headDrop = manager.isEnemyHeadDropEnabled();
        boolean serverLocked = manager.isServerTeamLocked();
        boolean combatLogOn = plugin.getCombatManager().isEnabled();
        boolean antiXrayBypass = plugin.getAntiXrayManager().isBypassEnabled(player);
        TeamData opChatTarget = manager.getOpChatTargetTeam(player);

        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(
                        Component.text("OP 전체관전: ", NamedTextColor.GRAY).append(onOffTag(opSpec))
                                .append(Component.text("  |  Anti-Xray 해제: ", NamedTextColor.GRAY)).append(onOffTag(antiXrayBypass))
                                .append(Component.text("  |  적 머리 드롭: ", NamedTextColor.GRAY)).append(onOffTag(headDrop))
                ),
                DialogBody.plainMessage(
                        Component.text("서버 팀 고정: ", NamedTextColor.GRAY).append(onOffTag(serverLocked))
                                .append(Component.text("  |  PvP 퇴장 방지: ", NamedTextColor.GRAY)).append(onOffTag(combatLogOn))
                                .append(Component.text("  |  원격 채팅 고정: ", NamedTextColor.GRAY))
                                .append(opChatTarget != null
                                        ? Component.text("[" + opChatTarget.getName() + "]", opChatTarget.getColor().getColor())
                                        : Component.text("없음", NamedTextColor.DARK_GRAY))
                )
        );

        List<ActionButton> actions = new ArrayList<>();

        actions.add(ActionButton.builder(
                Component.text("👁 OP 전체관전: ", NamedTextColor.GOLD).append(onOffTag(opSpec)))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            boolean enabled = manager.toggleOpSpectator(p);
                            p.sendMessage(manager.prefix().append(Component.text(
                                    enabled ? "[OP] 모든 팀 관전 모드(전체 ESP + 나침반 + 팀 채팅 관전): ON"
                                            : "[OP] 모든 팀 관전 모드: OFF",
                                    enabled ? NamedTextColor.GOLD : NamedTextColor.YELLOW)));
                            openOpAdminPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🧭 관전 나침반 소환", NamedTextColor.AQUA))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            if (!manager.isOpSpectator(p) && !manager.hasTeam(p.getUniqueId())) {
                                manager.toggleOpSpectator(p);
                            }
                            plugin.getCompassManager().summonCompass(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text("⛏ OP Anti-Xray 해제: ", NamedTextColor.AQUA).append(onOffTag(antiXrayBypass)))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpAntiXrayPanel(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("💬 다른 팀에 팀채팅 보내기", NamedTextColor.AQUA))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpTeamChatMenuDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text("💀 적 머리 드롭: ", NamedTextColor.WHITE).append(onOffTag(headDrop)))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            boolean next = manager.toggleEnemyHeadDrop();
                            Bukkit.broadcast(manager.prefix().append(Component.text(
                                    "적 팀원 처치 시 머리 드롭이 " + (next ? "활성화(ON)" : "비활성화(OFF)") + "되었습니다.",
                                    next ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
                            openOpAdminPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text("🔐 서버 팀 고정: ", NamedTextColor.WHITE).append(onOffTag(serverLocked)))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            boolean next = manager.toggleServerTeamLocked();
                            Bukkit.broadcast(manager.prefix().append(Component.text(
                                    next ? "관리자가 팀 변경(생성·초대·요청·탈퇴·해체)을 잠갔습니다!"
                                            : "관리자가 팀 변경 잠금을 해제했습니다.",
                                    next ? NamedTextColor.RED : NamedTextColor.GREEN)));
                            openOpAdminPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text("⚔ PvP 퇴장방지(30초): ", NamedTextColor.RED).append(onOffTag(combatLogOn)))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            boolean next = plugin.getCombatManager().toggleEnabled();
                            Bukkit.broadcast(manager.prefix().append(Component.text(
                                    next ? "⚔ PvP 퇴장 방지(30초 전투 태그 + 이탈 시 구속·실명·위치 공개)가 활성화(ON)되었습니다!"
                                            : "⚔ PvP 퇴장 방지가 비활성화(OFF)되었습니다.",
                                    next ? NamedTextColor.RED : NamedTextColor.YELLOW)));
                            openOpAdminPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🎯 전체 타겟 선택", NamedTextColor.YELLOW))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openCompassTargetDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🛠 팀 개별 관리 / 강제 삭제", NamedTextColor.RED))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpManageTeamsDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🔀 플레이어 팀 강제 변경", NamedTextColor.YELLOW))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpForceMovePlayerDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🎲 랜덤 팀 자동 배정", NamedTextColor.GREEN))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpRandomAssignDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("💣 전체 팀 일괄 초기화", NamedTextColor.DARK_RED))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpResetAllTeamsConfirmDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🌐 월드보더 & 스폰 분포", NamedTextColor.AQUA))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openWorldControlPanel(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🌍 전체 플레이어 원거리 분산", NamedTextColor.GREEN))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openSpreadConfirmDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("💀 플레이어 머리 지급(테스트)", NamedTextColor.GOLD))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpGiveHeadDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("📊 플러그인 상태 진단", NamedTextColor.AQUA))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openStatusDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("📋 전체 팀 목록", NamedTextColor.WHITE))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamListDialog(p));
                    }
                }, oneUse()))
                .build());

        ActionButton backBtn = ActionButton.builder(Component.text("← 팀 패널로 돌아가기", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("👑 OP 관리자 패널", NamedTextColor.GOLD))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(actions).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }


    /**
     * 🌐 OP 전용: 월드보더(기본 10000x10000) & 스폰 분포도 설정 패널
     */

    // =========================================================================
    // 👑 OP 딥 팀 관리 Dialog 모음 (타 팀 강제 삭제/수정/강제 편입/강제 이동/랜덤 배정/초기화)
    // =========================================================================


    /**
     * ⛏ OP 전용: Anti-Xray OP만 해제 제어 패널
     */

    /**
     * 💀 OP 전용: 온라인 플레이어 적 머리 지급 (테스트 및 이벤트용)
     */
    public void openOpGiveHeadDialog(Player op) {
        if (!op.isOp()) {
            op.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }

        List<ActionButton> buttons = new ArrayList<>();
        for (Player online : Bukkit.getOnlinePlayers()) {
            UUID targetId = online.getUniqueId();
            TeamData t = manager.getPlayerTeam(targetId);
            Component label = Component.text("💀 " + online.getName(), NamedTextColor.WHITE)
                    .append(t != null
                            ? Component.text(" [" + t.getName() + "]", t.getColor().getColor())
                            : Component.text(" [무소속]", NamedTextColor.GRAY));

            buttons.add(ActionButton.builder(label)
                    .width(160)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                Player target = Bukkit.getPlayer(targetId);
                                if (target == null || !target.isOnline()) {
                                    p.sendMessage(manager.prefix().append(Component.text("해당 플레이어가 오프라인입니다.", NamedTextColor.RED)));
                                    return;
                                }
                                TeamData targetTeam = manager.getPlayerTeam(target.getUniqueId());
                                ItemStack head = plugin.getHeadManager().createAdminTestHead(target, targetTeam, p);
                                var leftover = p.getInventory().addItem(head);
                                if (!leftover.isEmpty()) {
                                    p.getWorld().dropItemNaturally(p.getLocation(), head);
                                }
                                p.sendMessage(manager.prefix().append(Component.text(
                                        "💀 " + target.getName() + "님의 적 머리를 지급했습니다! (설치·파괴 보존 및 허공 Shift+우클릭 만회 나침반 지원)",
                                        NamedTextColor.GREEN)));
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← OP 관리자 패널로", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpAdminPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("💀 [OP] 플레이어 머리 지급 (테스트)", NamedTextColor.GOLD))
                        .body(List.of(DialogBody.plainMessage(Component.text(
                                "머리를 지급받을 대상을 선택하세요. (본인 머리도 설치/파괴 테스트 가능, 만회 나침반은 다른 사람 머리로 발동)", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(backBtn).build())
        );

        op.showDialog(dialog);
    }

    /**
     * 📊 플러그인 버전 & 전체 모듈 활성화 상태 진단 Dialog
     */
    public void openStatusDialog(Player player) {
        boolean espActive = plugin.getEspManager() != null && plugin.getEspManager().isActive();
        boolean headDropOn = manager.isEnemyHeadDropEnabled();
        boolean serverLockOn = manager.isServerTeamLocked();
        WorldControlManager wcm = plugin.getWorldControlManager();
        AntiXrayManager axm = plugin.getAntiXrayManager();
        AntiXrayManager.PaperAntiXrayStatus axStatus = axm.readPaperConfigStatus();

        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(
                        Component.text("버전: ", NamedTextColor.GRAY)
                                .append(Component.text("TeamPlugin v" + plugin.getPluginMeta().getVersion(), NamedTextColor.AQUA))
                                .append(Component.text("  |  팀 수: ", NamedTextColor.GRAY))
                                .append(Component.text(manager.getAllTeams().size() + "개", NamedTextColor.WHITE))
                ),
                DialogBody.plainMessage(
                        Component.text("PacketEvents ESP: ", NamedTextColor.GRAY).append(onOffTag(espActive))
                                .append(Component.text("  |  적 머리 드롭: ", NamedTextColor.GRAY)).append(onOffTag(headDropOn))
                                .append(Component.text(" (" + plugin.getHeadManager().getHeadDropCooldownSeconds() + "초 제한)", NamedTextColor.WHITE))
                                .append(Component.text("  |  팀 고정: ", NamedTextColor.GRAY)).append(onOffTag(serverLockOn))
                ),
                DialogBody.plainMessage(
                        Component.text("월드보더: ", NamedTextColor.GRAY)
                                .append(Component.text("오버월드/엔드 " + Math.round(wcm.getBorderSize())
                                        + " / 네더 " + Math.round(wcm.getNetherBorderSize())
                                        + (wcm.isNetherScale8() ? " (1:8)" : " (1:1)"), NamedTextColor.WHITE))
                ),
                DialogBody.plainMessage(
                        Component.text("스폰 분포: ", NamedTextColor.GRAY).append(onOffTag(wcm.isAutoSpreadEnabled()))
                                .append(Component.text(" (±" + wcm.getEffectiveSpreadRadius() + "m, 최소 " + wcm.getMinPlayerDistance() + "m)", NamedTextColor.WHITE))
                ),
                DialogBody.plainMessage(
                        Component.text("Anti-Xray: ", NamedTextColor.GRAY)
                                .append(Component.text(axStatus.enabled()
                                        ? "모드" + axStatus.engineMode() + " Y<=" + axStatus.maxBlockHeight()
                                        : "OFF", axStatus.enabled() ? NamedTextColor.GREEN : NamedTextColor.GRAY))
                                .append(Component.text("  |  OP 우회 활성: ", NamedTextColor.GRAY))
                                .append(onOffTag(axm.isUsePermissionActiveAtBoot()))
                ),
                DialogBody.plainMessage(
                        Component.text("PvP 퇴장 방지: ", NamedTextColor.GRAY)
                                .append(onOffTag(plugin.getCombatManager().isEnabled()))
                                .append(Component.text(" (" + plugin.getCombatManager().getCombatSeconds()
                                        + "초 전투 / 이탈 시 구속·실명 " + plugin.getCombatManager().getPenaltySeconds()
                                        + "초 + 좌표 공개)", NamedTextColor.WHITE))
                )
        );

        ActionButton backBtn = ActionButton.builder(Component.text(player.isOp() ? "← OP 관리자 패널로" : "닫기", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p && p.isOp()) {
                        runNextTick(() -> openOpAdminPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("📊 TeamPlugin 상태 진단", NamedTextColor.AQUA))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.notice(backBtn))
        );

        player.showDialog(dialog);
    }

    public void openOpAntiXrayPanel(Player op) {
        if (!op.isOp()) {
            op.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }

        AntiXrayManager axm = plugin.getAntiXrayManager();
        boolean bypassOn = axm.isBypassEnabled(op);
        AntiXrayManager.PaperAntiXrayStatus status = axm.readPaperConfigStatus();

        Component paperState = !status.configExists()
                ? Component.text("paper-world-defaults.yml 없음", NamedTextColor.GRAY)
                : Component.text(status.enabled()
                        ? "ON (모드 " + status.engineMode() + ", Y<=" + status.maxBlockHeight() + ")"
                        : "OFF",
                status.enabled() ? NamedTextColor.GREEN : NamedTextColor.GRAY);

        Component permState;
        if (!status.configExists()) {
            permState = Component.text("확인 불가", NamedTextColor.GRAY);
        } else if (axm.isUsePermissionActiveAtBoot()) {
            permState = Component.text("완전 활성화됨 (전 높이 적용)", NamedTextColor.GREEN);
        } else if (status.usePermission()) {
            permState = Component.text("파일 설정됨 (서버 1회 재시작 필요!)", NamedTextColor.RED);
        } else {
            permState = Component.text("미활성화 (자동 설정 필요)", NamedTextColor.YELLOW);
        }

        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(
                        Component.text("OP 본인 Anti-Xray 해제: ", NamedTextColor.WHITE).append(onOffTag(bypassOn))
                ),
                DialogBody.plainMessage(
                        Component.text("Paper Anti-Xray: ", NamedTextColor.GRAY).append(paperState)
                                .append(Component.text("  |  권한 우회: ", NamedTextColor.GRAY)).append(permState)
                ),
                DialogBody.plainMessage(
                        Component.text("일반 유저(비 OP)는 무조건 Anti-Xray 우회 불가(false 강제)로 잠기며, 켠 OP 본인 화면에서만 전 높이 해제됩니다.", NamedTextColor.GRAY)
                )
        );

        List<ActionButton> actions = new ArrayList<>();

        actions.add(ActionButton.builder(
                Component.text("⛏ Anti-Xray 해제(OP만): ", NamedTextColor.AQUA).append(onOffTag(bypassOn)))
                .width(170)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            boolean nowEnabled = axm.toggleBypass(p);
                            axm.sendStatusFeedback(p, nowEnabled);
                            openOpAntiXrayPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🔄 주변 청크 즉시 새로고침", NamedTextColor.YELLOW))
                .width(170)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            axm.syncPlayerPermission(p);
                            axm.refreshViewForOp(p);
                            p.sendMessage(manager.prefix().append(Component.text("🔄 주변 청크의 Anti-Xray 상태를 즉시 새로고침했습니다.", NamedTextColor.GREEN)));
                            openOpAntiXrayPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        if (status.configExists()) {
            Component cfgLabel = status.usePermission()
                    ? Component.text("✔ Paper 권한 우회 설정됨", NamedTextColor.GREEN)
                    : Component.text("⚙ Paper 권한 우회 자동 설정", NamedTextColor.GOLD);

            actions.add(ActionButton.builder(cfgLabel)
                    .width(170)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                if (axm.readPaperConfigStatus().usePermission()) {
                                    p.sendMessage(manager.prefix().append(Component.text("이미 config/paper-world-defaults.yml 에 use-permission: true 가 설정되어 있습니다.", NamedTextColor.GREEN)));
                                } else if (axm.enablePaperUsePermissionInConfig()) {
                                    p.sendMessage(manager.prefix().append(Component.text(
                                            "✔ config/paper-world-defaults.yml 의 anti-xray use-permission 을 true 로 자동 설정했습니다! 서버를 1회 재시작하면 전체 시야에서 완벽히 적용됩니다.",
                                            NamedTextColor.GREEN)));
                                } else {
                                    p.sendMessage(manager.prefix().append(Component.text(
                                            "자동 설정에 실패했습니다. config/paper-world-defaults.yml 에서 anti-xray -> use-permission: true 로 직접 수정해주세요.",
                                            NamedTextColor.RED)));
                                }
                                openOpAntiXrayPanel(p);
                            });
                        }
                    }, oneUse()))
                    .build());

            Component fullLabel = (status.enabled() && status.usePermission() && status.maxBlockHeight() >= 320)
                    ? Component.text("✔ 전 높이(Y=320) 모드2 설정됨", NamedTextColor.GREEN)
                    : Component.text("🛡 전 높이(Y=320) 모드2 자동 설정", NamedTextColor.AQUA);

            actions.add(ActionButton.builder(fullLabel)
                    .width(170)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                if (axm.applyFullAntiXrayPresetInConfig()) {
                                    p.sendMessage(manager.prefix().append(Component.text(
                                            "✔ Paper Anti-Xray 설정(enabled:true, mode:2, max-block-height:320, use-permission:true)을 자동 적용했습니다! 서버를 1회 재시작하면 전 높이에서 적용됩니다.",
                                            NamedTextColor.GREEN)));
                                } else {
                                    p.sendMessage(manager.prefix().append(Component.text(
                                            "paper-world-defaults.yml 자동 설정에 실패했습니다.", NamedTextColor.RED)));
                                }
                                openOpAntiXrayPanel(p);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← OP 관리자 패널로", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpAdminPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("⛏ [OP] Anti-Xray OP 전용 해제", NamedTextColor.AQUA))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(actions).columns(2).exitAction(backBtn).build())
        );

        op.showDialog(dialog);
    }

    /**
     * 💬 OP 전용: 다른 팀에 팀 채팅 보내기 / 채널 고정 대상 팀 선택 Dialog
     */
    public void openOpTeamChatMenuDialog(Player op) {
        if (!op.isOp()) {
            op.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }

        TeamData currentTarget = manager.getOpChatTargetTeam(op);
        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(
                        Component.text("현재 고정된 원격 채팅 대상: ", NamedTextColor.GRAY)
                                .append(currentTarget != null
                                        ? Component.text("[" + currentTarget.getName() + "]", currentTarget.getColor().getColor())
                                        : Component.text("없음 (본인 팀 기본)", NamedTextColor.WHITE))
                ),
                DialogBody.plainMessage(
                        Component.text("팀을 선택하면 메시지를 바로 보내거나, /tc · !메시지 대상 팀으로 고정할 수 있습니다. (단축: /tc @팀이름 메시지 또는 !@팀이름 메시지)", NamedTextColor.GRAY)
                )
        );

        List<ActionButton> buttons = new ArrayList<>();

        if (currentTarget != null) {
            buttons.add(ActionButton.builder(Component.text("🔓 원격 채팅 대상 고정 해제", NamedTextColor.RED))
                    .width(165)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                manager.setOpChatTargetTeam(p, null);
                                p.sendMessage(manager.prefix().append(Component.text("[OP] 원격 팀 채팅 대상 고정이 해제되었습니다.", NamedTextColor.YELLOW)));
                                openOpTeamChatMenuDialog(p);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        for (TeamData team : manager.getAllTeams()) {
            String teamId = team.getId();
            boolean isLockedTarget = currentTarget != null && currentTarget.getId().equals(teamId);
            Component label = Component.text((isLockedTarget ? "📌 " : "💬 ") + "[" + team.getName() + "] ", team.getColor().getColor())
                    .append(Component.text("(" + team.getMembers().size() + "명)", NamedTextColor.GRAY));

            buttons.add(ActionButton.builder(label)
                    .width(165)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openOpSendTeamChatDialog(p, teamId));
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← OP 관리자 패널로", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpAdminPanel(p));
                    }
                }, oneUse()))
                .build();

        if (buttons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("💬 [OP] 다른 팀에 팀채팅 보내기", NamedTextColor.AQUA))
                            .body(List.of(DialogBody.plainMessage(Component.text("현재 생성된 팀이 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            op.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("💬 [OP] 다른 팀에 팀채팅 보내기", NamedTextColor.AQUA))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(backBtn).build())
        );

        op.showDialog(dialog);
    }

    /**
     * 💬 OP 전용: 선택한 팀으로 메시지 바로 보내기 OR 채팅 대상 고정 Dialog
     */
    public void openOpSendTeamChatDialog(Player op, String teamId) {
        if (!op.isOp()) return;
        TeamData team = manager.getTeamById(teamId);
        if (team == null) {
            op.sendMessage(manager.prefix().append(Component.text("해당 팀이 존재하지 않습니다.", NamedTextColor.RED)));
            openOpTeamChatMenuDialog(op);
            return;
        }

        ActionButton sendBtn = ActionButton.builder(Component.text("📨 이 팀에 메시지 보내기", NamedTextColor.GREEN))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        String msg = view.getText("op_team_chat_msg");
                        runNextTick(() -> {
                            TeamData t = manager.getTeamById(teamId);
                            if (t == null) {
                                p.sendMessage(manager.prefix().append(Component.text("해당 팀이 이미 해체되었습니다.", NamedTextColor.RED)));
                                return;
                            }
                            if (msg == null || msg.trim().isEmpty()) {
                                p.sendMessage(manager.prefix().append(Component.text("보낼 메시지를 입력해주세요.", NamedTextColor.RED)));
                                openOpSendTeamChatDialog(p, teamId);
                                return;
                            }
                            manager.sendTeamChatToTeam(p, t, msg.trim());
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton lockBtn = ActionButton.builder(Component.text("📌 이 팀으로 /tc·! 고정", NamedTextColor.GOLD))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            TeamData t = manager.getTeamById(teamId);
                            if (t == null) {
                                p.sendMessage(manager.prefix().append(Component.text("해당 팀이 이미 해체되었습니다.", NamedTextColor.RED)));
                                return;
                            }
                            manager.setOpChatTargetTeam(p, t);
                            p.sendMessage(manager.prefix()
                                    .append(Component.text("[OP] 이제 /tc 또는 !메시지 입력 시 ", NamedTextColor.GOLD))
                                    .append(Component.text("[" + t.getName() + "]", t.getColor().getColor()))
                                    .append(Component.text(" 팀 채팅으로 전송됩니다! (해제: /team tcset off)", NamedTextColor.GOLD)));
                            openOpTeamChatMenuDialog(p);
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton backBtn = ActionButton.builder(Component.text("← 팀 목록으로", NamedTextColor.GRAY))
                .width(140)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpTeamChatMenuDialog(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("💬 [OP] 팀채팅 전송: [" + team.getName() + "]", team.getColor().getColor()))
                        .body(List.of(
                                DialogBody.plainMessage(Component.text("[" + team.getName() + "] 팀원들에게 보낼 팀 채팅 메시지를 입력하세요.", NamedTextColor.GRAY)),
                                DialogBody.plainMessage(Component.text("또는 아래 [📌 고정]을 누르면 /tc 나 !메시지가 이 팀으로 바로 전송됩니다.", NamedTextColor.DARK_GRAY))
                        ))
                        .inputs(List.of(
                                DialogInput.text("op_team_chat_msg", Component.text("보낼 팀 채팅 메시지"))
                                        .maxLength(200)
                                        .width(240)
                                        .build()
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(List.of(sendBtn, lockBtn)).columns(2).exitAction(backBtn).build())
        );

        op.showDialog(dialog);
    }

    public void openOpManageTeamsDialog(Player op) {
        if (!op.isOp()) {
            op.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }

        List<ActionButton> teamButtons = new ArrayList<>();
        for (TeamData team : manager.getAllTeams()) {
            String teamId = team.getId();
            Component label = Component.text(team.isOpen() ? "🔓 " : "🔒 ", team.isOpen() ? NamedTextColor.GREEN : NamedTextColor.RED)
                    .append(Component.text("[" + team.getName() + "] ", team.getColor().getColor()))
                    .append(Component.text("(" + team.getMembers().size() + "/" + team.getMaxMembers() + ")", NamedTextColor.GRAY));

            teamButtons.add(ActionButton.builder(label)
                    .width(165)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openOpTeamDetailDialog(p, teamId));
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← OP 관리자 패널로", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpAdminPanel(p));
                    }
                }, oneUse()))
                .build();

        if (teamButtons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("🛠 OP 팀 개별 관리", NamedTextColor.RED))
                            .body(List.of(DialogBody.plainMessage(Component.text("현재 서버에 생성된 팀이 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            op.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🛠 OP 팀 개별 관리 / 강제 삭제", NamedTextColor.RED))
                        .body(List.of(DialogBody.plainMessage(Component.text("관리하거나 강제 삭제할 팀을 선택하세요.", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(teamButtons).columns(2).exitAction(backBtn).build())
        );

        op.showDialog(dialog);
    }

    public void openOpTeamDetailDialog(Player op, String teamId) {
        if (!op.isOp()) return;
        TeamData team = manager.getTeamById(teamId);
        if (team == null) {
            op.sendMessage(manager.prefix().append(Component.text("해당 팀이 이미 존재하지 않습니다.", NamedTextColor.RED)));
            openOpManageTeamsDialog(op);
            return;
        }

        OfflinePlayer leaderOp = Bukkit.getOfflinePlayer(team.getLeader());
        String leaderName = leaderOp.getName() != null ? leaderOp.getName() : "알수없음";

        List<String> memberNames = new ArrayList<>();
        for (UUID mId : team.getMembers()) {
            OfflinePlayer mp = Bukkit.getOfflinePlayer(mId);
            String mn = mp.getName() != null ? mp.getName() : "알수없음";
            memberNames.add((mId.equals(team.getLeader()) ? "★" : "") + mn);
        }

        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(
                        Component.text("대상 팀: ", NamedTextColor.GRAY)
                                .append(Component.text("[" + team.getName() + "] ", team.getColor().getColor()))
                                .append(Component.text("(" + team.getMembers().size() + "/" + team.getMaxMembers() + "명)", NamedTextColor.WHITE))
                                .append(Component.text("  |  팀장: " + leaderName, NamedTextColor.GOLD))
                ),
                DialogBody.plainMessage(
                        Component.text("가입방식: ", NamedTextColor.GRAY)
                                .append(Component.text(team.isOpen() ? "🔓 요청허용" : "🔒 초대전용", team.isOpen() ? NamedTextColor.GREEN : NamedTextColor.RED))
                                .append(Component.text("  |  아군보호: ", NamedTextColor.GRAY))
                                .append(onOffTag(team.isFriendlyFireProtected()))
                ),
                DialogBody.plainMessage(
                        Component.text("팀원: " + String.join(", ", memberNames), NamedTextColor.WHITE), 340
                )
        );

        List<ActionButton> actions = new ArrayList<>();

        actions.add(ActionButton.builder(Component.text("✏ 이름 강제 변경", NamedTextColor.YELLOW))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpRenameTeamDialog(p, teamId));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🎨 색깔 강제 변경", team.getColor().getColor()))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpColorTeamDialog(p, teamId));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("👥 정원 강제 변경 (" + team.getMaxMembers() + ")", NamedTextColor.AQUA))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpMaxMembersTeamDialog(p, teamId));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text(team.isOpen() ? "🔓 가입: [요청허용]" : "🔒 가입: [초대전용]", team.isOpen() ? NamedTextColor.GREEN : NamedTextColor.RED))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            TeamData t = manager.getTeamById(teamId);
                            if (t == null) { openOpManageTeamsDialog(p); return; }
                            boolean nextOpen = !t.isOpen();
                            manager.setTeamOpen(t, nextOpen);
                            manager.notifyTeam(t, Component.text("[OP] 관리자가 가입 방식을 " + (nextOpen ? "🔓 요청허용" : "🔒 초대전용") + "(으)로 변경했습니다.", NamedTextColor.GOLD));
                            openOpTeamDetailDialog(p, teamId);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text("🛡 아군보호: ", NamedTextColor.WHITE).append(onOffTag(team.isFriendlyFireProtected())))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            TeamData t = manager.getTeamById(teamId);
                            if (t == null) { openOpManageTeamsDialog(p); return; }
                            boolean next = manager.toggleFriendlyFireProtected(t);
                            manager.notifyTeam(t, Component.text("[OP] 관리자가 아군 공격 방지를 " + (next ? "ON" : "OFF") + "(으)로 변경했습니다.", NamedTextColor.GOLD));
                            openOpTeamDetailDialog(p, teamId);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("➕ 플레이어 강제 투입", NamedTextColor.GREEN))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpAddMemberToTeamDialog(p, teamId));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🚫 팀원 강제 추방", NamedTextColor.RED))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpKickFromTeamDialog(p, teamId));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("👑 팀장 강제 변경", NamedTextColor.GOLD))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpSetLeaderDialog(p, teamId));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("💬 이 팀에 팀채팅 보내기", NamedTextColor.AQUA))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpSendTeamChatDialog(p, teamId));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("💥 이 팀 강제 삭제", NamedTextColor.DARK_RED))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpForceDeleteTeamConfirmDialog(p, teamId));
                    }
                }, oneUse()))
                .build());

        ActionButton backBtn = ActionButton.builder(Component.text("← 팀 목록으로", NamedTextColor.GRAY))
                .width(140)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpManageTeamsDialog(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🛠 OP 팀 상세 관리: [" + team.getName() + "]", team.getColor().getColor()))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(actions).columns(2).exitAction(backBtn).build())
        );

        op.showDialog(dialog);
    }

    public void openOpRenameTeamDialog(Player op, String teamId) {
        if (!op.isOp()) return;
        TeamData team = manager.getTeamById(teamId);
        if (team == null) { openOpManageTeamsDialog(op); return; }

        ActionButton confirmBtn = ActionButton.builder(Component.text("강제 변경", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        String newName = view.getText("op_new_name");
                        runNextTick(() -> {
                            TeamData t = manager.getTeamById(teamId);
                            if (t == null) { openOpManageTeamsDialog(p); return; }
                            if (newName == null || newName.trim().isEmpty()) {
                                p.sendMessage(manager.prefix().append(Component.text("새 팀 이름을 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            if (manager.renameTeam(t, newName.trim())) {
                                manager.notifyTeam(t, Component.text("[OP] 관리자가 팀 이름을 [" + t.getName() + "](으)로 변경했습니다.", NamedTextColor.GOLD));
                                p.sendMessage(manager.prefix().append(Component.text("[OP] 팀 이름을 [" + t.getName() + "](으)로 변경했습니다.", NamedTextColor.GREEN)));
                                openOpTeamDetailDialog(p, teamId);
                            } else {
                                p.sendMessage(manager.prefix().append(Component.text("이미 존재하는 이름이거나 16자를 초과했습니다.", NamedTextColor.RED)));
                            }
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton backBtn = ActionButton.builder(Component.text("뒤로가기", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpTeamDetailDialog(p, teamId));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("✏ [OP] 팀 이름 강제 변경", NamedTextColor.YELLOW))
                        .body(List.of(DialogBody.plainMessage(Component.text("현재 이름: [" + team.getName() + "]", team.getColor().getColor()))))
                        .inputs(List.of(
                                DialogInput.text("op_new_name", Component.text("새 팀 이름 (최대 16자)"))
                                        .initial(team.getName()).maxLength(16).width(220).build()
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(confirmBtn, backBtn))
        );

        op.showDialog(dialog);
    }

    public void openOpColorTeamDialog(Player op, String teamId) {
        if (!op.isOp()) return;
        TeamData team = manager.getTeamById(teamId);
        if (team == null) { openOpManageTeamsDialog(op); return; }

        List<ActionButton> colorButtons = new ArrayList<>();
        for (TeamColor tc : TeamColor.values()) {
            Component label = Component.text((tc == team.getColor() ? "✔ " : "■ ") + tc.getDisplayLabel(), tc.getColor());
            colorButtons.add(ActionButton.builder(label)
                    .width(115)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                TeamData t = manager.getTeamById(teamId);
                                if (t == null) { openOpManageTeamsDialog(p); return; }
                                manager.setTeamColor(t, tc);
                                manager.notifyTeam(t, Component.text("[OP] 관리자가 팀 색깔(ESP)을 " + tc.getKoreanName() + "(으)로 변경했습니다.", tc.getColor()));
                                openOpTeamDetailDialog(p, teamId);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 뒤로가기", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpTeamDetailDialog(p, teamId));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🎨 [OP] 팀 색깔 강제 변경: [" + team.getName() + "]", NamedTextColor.AQUA))
                        .body(List.of(DialogBody.plainMessage(Component.text("변경할 색상을 선택하세요.", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(colorButtons).columns(3).exitAction(backBtn).build())
        );

        op.showDialog(dialog);
    }

    public void openOpMaxMembersTeamDialog(Player op, String teamId) {
        if (!op.isOp()) return;
        TeamData team = manager.getTeamById(teamId);
        if (team == null) { openOpManageTeamsDialog(op); return; }

        ActionButton confirmBtn = ActionButton.builder(Component.text("강제 변경", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        String raw = view.getText("op_max_members");
                        runNextTick(() -> {
                            TeamData t = manager.getTeamById(teamId);
                            if (t == null) { openOpManageTeamsDialog(p); return; }
                            int parsed;
                            try {
                                parsed = Integer.parseInt(raw != null ? raw.trim() : "");
                            } catch (NumberFormatException ex) {
                                p.sendMessage(manager.prefix().append(Component.text("숫자를 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            if (manager.setTeamMaxMembers(t, parsed)) {
                                manager.notifyTeam(t, Component.text("[OP] 관리자가 팀 정원을 " + parsed + "명으로 변경했습니다.", NamedTextColor.GOLD));
                                openOpTeamDetailDialog(p, teamId);
                            } else {
                                p.sendMessage(manager.prefix().append(Component.text("정원은 현재 인원(" + t.getMembers().size() + "명) 이상 100명 이하로 입력하세요.", NamedTextColor.RED)));
                            }
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton backBtn = ActionButton.builder(Component.text("뒤로가기", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpTeamDetailDialog(p, teamId));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("👥 [OP] 팀 정원 강제 변경", NamedTextColor.AQUA))
                        .body(List.of(DialogBody.plainMessage(Component.text("[" + team.getName() + "] 현재 " + team.getMembers().size() + "/" + team.getMaxMembers() + "명", NamedTextColor.GRAY))))
                        .inputs(List.of(
                                DialogInput.text("op_max_members", Component.text("새 정원 (" + team.getMembers().size() + "~100명)"))
                                        .initial(String.valueOf(team.getMaxMembers())).maxLength(3).width(200).build()
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(confirmBtn, backBtn))
        );

        op.showDialog(dialog);
    }

    public void openOpAddMemberToTeamDialog(Player op, String teamId) {
        if (!op.isOp()) return;
        TeamData team = manager.getTeamById(teamId);
        if (team == null) { openOpManageTeamsDialog(op); return; }

        List<ActionButton> buttons = new ArrayList<>();
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (team.isMember(online.getUniqueId())) continue;
            UUID targetId = online.getUniqueId();
            TeamData cur = manager.getPlayerTeam(targetId);
            String curTag = cur != null ? " [" + cur.getName() + "]" : " [무소속]";

            buttons.add(ActionButton.builder(
                    Component.text(online.getName(), NamedTextColor.WHITE)
                            .append(Component.text(curTag, cur != null ? cur.getColor().getColor() : NamedTextColor.GRAY)))
                    .width(160)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                TeamData t = manager.getTeamById(teamId);
                                if (t == null) { openOpManageTeamsDialog(p); return; }
                                if (manager.forceJoinOrMoveTeam(targetId, t)) {
                                    Player moved = Bukkit.getPlayer(targetId);
                                    String mName = moved != null ? moved.getName() : "플레이어";
                                    manager.notifyTeam(t, Component.text("[OP] 관리자가 " + mName + "님을 팀에 강제 배정했습니다.", NamedTextColor.GOLD));
                                    if (moved != null && moved.isOnline()) {
                                        moved.sendMessage(manager.prefix().append(Component.text("[OP] 관리자에 의해 [" + t.getName() + "] 팀으로 강제 이동되었습니다.", NamedTextColor.GOLD)));
                                    }
                                }
                                openOpTeamDetailDialog(p, teamId);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 뒤로가기", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpTeamDetailDialog(p, teamId));
                    }
                }, oneUse()))
                .build();

        if (buttons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("➕ [OP] 플레이어 강제 투입", NamedTextColor.GREEN))
                            .body(List.of(DialogBody.plainMessage(Component.text("투입할 수 있는 다른 온라인 플레이어가 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            op.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("➕ [OP] [" + team.getName() + "] 강제 투입", NamedTextColor.GREEN))
                        .body(List.of(DialogBody.plainMessage(Component.text("이 팀으로 강제 편입시킬 플레이어를 선택하세요. (정원 초과 시 자동 +1 확장)", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(backBtn).build())
        );

        op.showDialog(dialog);
    }

    public void openOpKickFromTeamDialog(Player op, String teamId) {
        if (!op.isOp()) return;
        TeamData team = manager.getTeamById(teamId);
        if (team == null) { openOpManageTeamsDialog(op); return; }

        List<ActionButton> buttons = new ArrayList<>();
        for (UUID mId : team.getMembers()) {
            OfflinePlayer mp = Bukkit.getOfflinePlayer(mId);
            String mName = mp.getName() != null ? mp.getName() : "알수없음";
            buttons.add(ActionButton.builder(Component.text("🚫 " + mName, NamedTextColor.RED))
                    .width(145)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                TeamData t = manager.getTeamById(teamId);
                                if (t == null) { openOpManageTeamsDialog(p); return; }
                                String tName = t.getName();
                                manager.removePlayerFromCurrentTeam(mId, true, true);
                                p.sendMessage(manager.prefix().append(Component.text("[OP] " + mName + "님을 [" + tName + "] 팀에서 강제 추방했습니다.", NamedTextColor.YELLOW)));
                                Player online = Bukkit.getPlayer(mId);
                                if (online != null && online.isOnline()) {
                                    online.sendMessage(manager.prefix().append(Component.text("[OP] 관리자에 의해 [" + tName + "] 팀에서 제외되었습니다.", NamedTextColor.RED)));
                                }
                                if (manager.getTeamById(teamId) != null) {
                                    openOpTeamDetailDialog(p, teamId);
                                } else {
                                    openOpManageTeamsDialog(p);
                                }
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 뒤로가기", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpTeamDetailDialog(p, teamId));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🚫 [OP] 팀원 강제 추방: [" + team.getName() + "]", NamedTextColor.RED))
                        .body(List.of(DialogBody.plainMessage(Component.text("강제 추방할 팀원을 선택하세요. (마지막 인원 추방 시 팀 자동 삭제)", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(backBtn).build())
        );

        op.showDialog(dialog);
    }

    public void openOpSetLeaderDialog(Player op, String teamId) {
        if (!op.isOp()) return;
        TeamData team = manager.getTeamById(teamId);
        if (team == null) { openOpManageTeamsDialog(op); return; }

        List<ActionButton> buttons = new ArrayList<>();
        for (UUID mId : team.getMembers()) {
            if (mId.equals(team.getLeader())) continue;
            OfflinePlayer mp = Bukkit.getOfflinePlayer(mId);
            String mName = mp.getName() != null ? mp.getName() : "알수없음";
            buttons.add(ActionButton.builder(Component.text("👑 " + mName, NamedTextColor.GOLD))
                    .width(145)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                TeamData t = manager.getTeamById(teamId);
                                if (t == null) { openOpManageTeamsDialog(p); return; }
                                if (manager.transferLeader(t, mId)) {
                                    manager.notifyTeam(t, Component.text("[OP] 관리자가 새 팀장을 " + mName + "님으로 변경했습니다.", NamedTextColor.GOLD));
                                }
                                openOpTeamDetailDialog(p, teamId);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 뒤로가기", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpTeamDetailDialog(p, teamId));
                    }
                }, oneUse()))
                .build();

        if (buttons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("👑 [OP] 팀장 강제 변경", NamedTextColor.GOLD))
                            .body(List.of(DialogBody.plainMessage(Component.text("변경할 다른 팀원이 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            op.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("👑 [OP] 팀장 강제 변경: [" + team.getName() + "]", NamedTextColor.GOLD))
                        .body(List.of(DialogBody.plainMessage(Component.text("새 팀장으로 임명할 팀원을 선택하세요.", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(backBtn).build())
        );

        op.showDialog(dialog);
    }

    public void openOpForceDeleteTeamConfirmDialog(Player op, String teamId) {
        if (!op.isOp()) return;
        TeamData team = manager.getTeamById(teamId);
        if (team == null) { openOpManageTeamsDialog(op); return; }

        ActionButton confirmBtn = ActionButton.builder(Component.text("💥 강제 삭제 실행", NamedTextColor.DARK_RED))
                .width(145)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            TeamData t = manager.getTeamById(teamId);
                            if (t != null) {
                                String tName = t.getName();
                                manager.disbandTeam(t);
                                p.sendMessage(manager.prefix().append(Component.text("[OP] [" + tName + "] 팀을 강제 삭제했습니다.", NamedTextColor.YELLOW)));
                            }
                            openOpManageTeamsDialog(p);
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton cancelBtn = ActionButton.builder(Component.text("취소", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpTeamDetailDialog(p, teamId));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("💥 [OP] 팀 강제 삭제 확인", NamedTextColor.RED))
                        .body(List.of(
                                DialogBody.plainMessage(Component.text("[" + team.getName() + "] 팀(" + team.getMembers().size() + "명)을 강제 삭제하시겠습니까?", team.getColor().getColor())),
                                DialogBody.plainMessage(Component.text("모든 팀원이 무소속이 되고 팀 나침반이 즉시 회수됩니다.", NamedTextColor.GRAY))
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(confirmBtn, cancelBtn))
        );

        op.showDialog(dialog);
    }

    public void openOpForceMovePlayerDialog(Player op) {
        if (!op.isOp()) {
            op.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }

        List<ActionButton> playerButtons = new ArrayList<>();
        for (Player online : Bukkit.getOnlinePlayers()) {
            UUID targetId = online.getUniqueId();
            TeamData cur = manager.getPlayerTeam(targetId);
            Component label = Component.text(online.getName(), NamedTextColor.WHITE)
                    .append(cur != null
                            ? Component.text(" [" + cur.getName() + "]", cur.getColor().getColor())
                            : Component.text(" [무소속]", NamedTextColor.GRAY));

            playerButtons.add(ActionButton.builder(label)
                    .width(160)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openOpForceMoveTargetTeamDialog(p, targetId));
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← OP 관리자 패널로", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpAdminPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🔀 [OP] 플레이어 팀 강제 변경", NamedTextColor.YELLOW))
                        .body(List.of(DialogBody.plainMessage(Component.text("팀을 강제로 바꿀 플레이어를 선택하세요.", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(playerButtons).columns(2).exitAction(backBtn).build())
        );

        op.showDialog(dialog);
    }

    public void openOpForceMoveTargetTeamDialog(Player op, UUID targetPlayerId) {
        if (!op.isOp()) return;
        OfflinePlayer targetOp = Bukkit.getOfflinePlayer(targetPlayerId);
        String targetName = targetOp.getName() != null ? targetOp.getName() : "알수없음";
        TeamData current = manager.getPlayerTeam(targetPlayerId);

        List<ActionButton> buttons = new ArrayList<>();
        if (current != null) {
            buttons.add(ActionButton.builder(Component.text("🚫 무소속으로 빼기 (팀 제거)", NamedTextColor.RED))
                    .width(165)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                manager.removePlayerFromCurrentTeam(targetPlayerId, true, true);
                                p.sendMessage(manager.prefix().append(Component.text("[OP] " + targetName + "님을 무소속으로 변경했습니다.", NamedTextColor.YELLOW)));
                                Player online = Bukkit.getPlayer(targetPlayerId);
                                if (online != null && online.isOnline()) {
                                    online.sendMessage(manager.prefix().append(Component.text("[OP] 관리자에 의해 팀에서 제외되었습니다.", NamedTextColor.RED)));
                                }
                                openOpForceMovePlayerDialog(p);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        for (TeamData team : manager.getAllTeams()) {
            if (current != null && current.getId().equals(team.getId())) continue;
            String destId = team.getId();
            Component label = Component.text("[" + team.getName() + "] ", team.getColor().getColor())
                    .append(Component.text("(" + team.getMembers().size() + "/" + team.getMaxMembers() + ")", NamedTextColor.GRAY));

            buttons.add(ActionButton.builder(label)
                    .width(165)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                TeamData dest = manager.getTeamById(destId);
                                if (dest != null && manager.forceJoinOrMoveTeam(targetPlayerId, dest)) {
                                    p.sendMessage(manager.prefix().append(Component.text("[OP] " + targetName + "님을 [" + dest.getName() + "] 팀으로 강제 이동시켰습니다.", NamedTextColor.GREEN)));
                                    manager.notifyTeam(dest, Component.text("[OP] 관리자가 " + targetName + "님을 팀으로 강제 배정했습니다.", NamedTextColor.GOLD));
                                    Player online = Bukkit.getPlayer(targetPlayerId);
                                    if (online != null && online.isOnline()) {
                                        online.sendMessage(manager.prefix().append(Component.text("[OP] 관리자에 의해 [" + dest.getName() + "] 팀으로 강제 변경되었습니다.", NamedTextColor.GOLD)));
                                    }
                                }
                                openOpForceMovePlayerDialog(p);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 플레이어 선택으로", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpForceMovePlayerDialog(p));
                    }
                }, oneUse()))
                .build();

        if (buttons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("🔀 [OP] 강제 이동: " + targetName, NamedTextColor.YELLOW))
                            .body(List.of(DialogBody.plainMessage(Component.text("이동시킬 수 있는 다른 팀이 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            op.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🔀 [OP] 강제 이동: " + targetName, NamedTextColor.YELLOW))
                        .body(List.of(DialogBody.plainMessage(Component.text(
                                "현재 팀: " + (current != null ? "[" + current.getName() + "]" : "무소속") + " — 이동할 팀을 선택하세요.", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(backBtn).build())
        );

        op.showDialog(dialog);
    }

    public void openOpRandomAssignDialog(Player op) {
        if (!op.isOp()) return;

        ActionButton runBtn = ActionButton.builder(Component.text("🎲 랜덤 배정 실행", NamedTextColor.GREEN))
                .width(145)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        String raw = view.getText("random_team_count");
                        runNextTick(() -> {
                            int count;
                            try {
                                count = Integer.parseInt(raw != null ? raw.trim() : "2");
                            } catch (NumberFormatException ex) {
                                p.sendMessage(manager.prefix().append(Component.text("팀 개수는 숫자(2~12)로 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            int maxRandomTeams = TeamColor.getPublicColors().size();
                            if (count < 2 || count > maxRandomTeams) {
                                p.sendMessage(manager.prefix().append(Component.text("팀 개수는 2 ~ " + maxRandomTeams + " 사이로 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            List<TeamData> created = manager.randomAssignTeams(count);
                            if (created.isEmpty()) {
                                p.sendMessage(manager.prefix().append(Component.text("랜덤 배정하려면 OP 관전자를 제외하고 최소 2명 이상 접속해 있어야 합니다.", NamedTextColor.RED)));
                                return;
                            }
                            Bukkit.broadcast(manager.prefix().append(Component.text("🎲 관리자가 전체 플레이어를 " + created.size() + "개 팀으로 랜덤 배정했습니다!", NamedTextColor.GOLD)));
                            for (TeamData td : created) {
                                Bukkit.broadcast(Component.text("  ■ [" + td.getName() + "] ", td.getColor().getColor())
                                        .append(Component.text("(" + td.getMembers().size() + "명)", NamedTextColor.GRAY)));
                            }
                            openTeamListDialog(p);
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton backBtn = ActionButton.builder(Component.text("취소", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpAdminPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🎲 [OP] 랜덤 팀 자동 배정", NamedTextColor.GREEN))
                        .body(List.of(
                                DialogBody.plainMessage(Component.text("기존 팀을 모두 초기화하고 접속 중인 플레이어(OP 관전자 제외)를 균등하게 랜덤 배정합니다.", NamedTextColor.GRAY))
                        ))
                        .inputs(List.of(
                                DialogInput.text("random_team_count", Component.text("생성할 팀 개수 (2~12팀)"))
                                        .initial("2").maxLength(2).width(200).build()
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(runBtn, backBtn))
        );

        op.showDialog(dialog);
    }

    public void openOpResetAllTeamsConfirmDialog(Player op) {
        if (!op.isOp()) return;

        ActionButton confirmBtn = ActionButton.builder(Component.text("💣 전체 팀 초기화 실행", NamedTextColor.DARK_RED))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            int removed = manager.resetAllTeams();
                            Bukkit.broadcast(manager.prefix().append(Component.text("💣 관리자가 서버의 모든 팀(" + removed + "개)을 초기화했습니다!", NamedTextColor.RED)));
                            openOpAdminPanel(p);
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton cancelBtn = ActionButton.builder(Component.text("취소", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpAdminPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("💣 [OP] 전체 팀 일괄 초기화", NamedTextColor.DARK_RED))
                        .body(List.of(
                                DialogBody.plainMessage(Component.text("서버의 모든 팀(" + manager.getAllTeams().size() + "개)을 한 번에 삭제하시겠습니까?", NamedTextColor.RED)),
                                DialogBody.plainMessage(Component.text("모든 플레이어가 무소속이 되며 팀 나침반이 회수됩니다.", NamedTextColor.GRAY))
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(confirmBtn, cancelBtn))
        );

        op.showDialog(dialog);
    }

    public void openWorldControlPanel(Player player) {
        if (!player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }

        WorldControlManager wcm = plugin.getWorldControlManager();
        long size = Math.round(wcm.getBorderSize());
        long netherSize = Math.round(wcm.getNetherBorderSize());
        long liveSize = Math.round(wcm.getLiveBorderSize());
        long cx = Math.round(wcm.getBorderCenterX());
        long cz = Math.round(wcm.getBorderCenterZ());
        boolean netherScale8 = wcm.isNetherScale8();
        boolean autoSpread = wcm.isAutoSpreadEnabled();
        int effRadius = wcm.getEffectiveSpreadRadius();
        int minDist = wcm.getMinPlayerDistance();

        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(
                        Component.text("🌐 오버월드/엔드 보더: ", NamedTextColor.AQUA)
                                .append(Component.text(size + " x " + size, NamedTextColor.WHITE))
                                .append(liveSize != size
                                        ? Component.text(" (이동 중: " + liveSize + ")", NamedTextColor.YELLOW)
                                        : Component.empty())
                                .append(Component.text("  |  중심: X " + cx + ", Z " + cz + " (엔드 0,0)", NamedTextColor.GRAY))
                ),
                DialogBody.plainMessage(
                        Component.text("🔥 네더 보더: ", NamedTextColor.RED)
                                .append(Component.text(netherSize + " x " + netherSize, NamedTextColor.WHITE))
                                .append(Component.text(netherScale8 ? " (1:8 축척 ON)" : " (1:1 동일 크기)", NamedTextColor.GRAY))
                ),
                DialogBody.plainMessage(
                        Component.text("📍 자동 원거리 스폰: ", NamedTextColor.GREEN).append(onOffTag(autoSpread))
                                .append(Component.text("  |  분포 반경: ±" + effRadius + "m  |  최소 거리: " + minDist + "m", NamedTextColor.GRAY))
                )
        );

        List<ActionButton> actions = new ArrayList<>();

        actions.add(ActionButton.builder(Component.text("🌐 월드보더 크기 변경", NamedTextColor.AQUA))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openWorldBorderSizeDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text("🔥 네더 1:8 축척: ", NamedTextColor.RED).append(onOffTag(netherScale8)))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            boolean next = wcm.toggleNetherScale8();
                            long nSize = Math.round(wcm.getNetherBorderSize());
                            Bukkit.broadcast(manager.prefix().append(Component.text(
                                    "🔥 네더 월드보더 1:8 축척: " + (next ? "ON" : "OFF")
                                            + " (현재 네더 보더: " + nSize + " x " + nSize + ")",
                                    next ? NamedTextColor.GOLD : NamedTextColor.YELLOW)));
                            openWorldControlPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("📏 스폰 분포 범위 설정", NamedTextColor.GREEN))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openSpawnSpreadDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text("📍 자동 원거리 스폰: ", NamedTextColor.WHITE).append(onOffTag(autoSpread)))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            boolean next = wcm.toggleAutoSpread();
                            p.sendMessage(manager.prefix().append(Component.text(
                                    "자동 원거리 스폰이 " + (next ? "ON (신규 접속·침대 없는 리스폰 시 멀리 분산)" : "OFF") + "로 설정되었습니다.",
                                    next ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
                            openWorldControlPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🌍 전체 플레이어 원거리 분산", NamedTextColor.GOLD))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openSpreadConfirmDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🧭 보더 중심 → 내 위치", NamedTextColor.YELLOW))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            if (!wcm.setWorldBorderCenterFromPlayer(p)) {
                                p.sendMessage(manager.prefix().append(Component.text(
                                        "엔드 차원은 드래곤 섬 보호를 위해 항상 중심 (0, 0)으로 고정됩니다. 오버월드 또는 네더에서 실행해주세요.",
                                        NamedTextColor.RED)));
                            } else {
                                p.sendMessage(manager.prefix().append(Component.text(
                                        "월드보더 중심이 변경되었습니다! (오버월드 기준 X:" + Math.round(wcm.getBorderCenterX())
                                                + ", Z:" + Math.round(wcm.getBorderCenterZ()) + ")",
                                        NamedTextColor.GREEN)));
                            }
                            openWorldControlPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🎯 보더 중심 → (0, 0)", NamedTextColor.WHITE))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            wcm.setWorldBorderCenter(0.0, 0.0);
                            p.sendMessage(manager.prefix().append(Component.text("월드보더 중심이 (0, 0)으로 초기화되었습니다.", NamedTextColor.GREEN)));
                            openWorldControlPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🔄 기본값 복원 (10000x10000)", NamedTextColor.RED))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            wcm.resetWorldBorderDefault();
                            Bukkit.broadcast(manager.prefix().append(Component.text(
                                    "월드보더(10000x10000, 중심 0,0) 및 스폰 분포도(±4500m, 최소거리 1500m)가 기본값으로 복원되었습니다.",
                                    NamedTextColor.YELLOW)));
                            openWorldControlPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        ActionButton backBtn = ActionButton.builder(Component.text("← OP 관리자 패널로", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpAdminPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🌐 월드보더 & 스폰 분포 설정", NamedTextColor.AQUA))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(actions).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    /**
     * 🌐 OP 전용: 월드보더 크기 & 축소 시간 설정 Dialog
     */
    public void openWorldBorderSizeDialog(Player player) {
        if (!player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }
        WorldControlManager wcm = plugin.getWorldControlManager();

        ActionButton applyBtn = ActionButton.builder(Component.text("적용하기", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        String rawSize = view.getText("border_size");
                        String rawSec = view.getText("border_time");
                        runNextTick(() -> {
                            double size;
                            long seconds = 0L;
                            try {
                                size = Double.parseDouble(rawSize != null ? rawSize.trim() : "");
                            } catch (NumberFormatException ex) {
                                p.sendMessage(manager.prefix().append(Component.text("월드보더 크기는 숫자(100 이상, 기본 10000)로 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            if (size < WorldControlManager.MIN_BORDER_SIZE || size > WorldControlManager.MAX_BORDER_SIZE) {
                                p.sendMessage(manager.prefix().append(Component.text("월드보더 크기는 100 이상으로 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            if (rawSec != null && !rawSec.trim().isEmpty()) {
                                try {
                                    seconds = Math.max(0L, Long.parseLong(rawSec.trim()));
                                } catch (NumberFormatException ex) {
                                    p.sendMessage(manager.prefix().append(Component.text("축소/확장 시간은 0 이상의 정수(초)로 입력해주세요.", NamedTextColor.RED)));
                                    return;
                                }
                            }
                            wcm.setWorldBorderSize(size, seconds);
                            long rounded = Math.round(size);
                            String timeMsg = seconds > 0 ? " (" + seconds + "초 동안 서서히 변경)" : " (즉시 적용)";
                            long netherRounded = Math.round(wcm.getNetherBorderSize());
                            Bukkit.broadcast(manager.prefix().append(Component.text(
                                    "🌐 전 차원 월드보더가 설정되었습니다! (오버월드/엔드: " + rounded + "x" + rounded
                                            + " | 네더: " + netherRounded + "x" + netherRounded + ")" + timeMsg,
                                    NamedTextColor.AQUA)));
                            openWorldControlPanel(p);
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton backBtn = ActionButton.builder(Component.text("뒤로가기", NamedTextColor.GRAY))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openWorldControlPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🌐 월드보더 크기 설정", NamedTextColor.AQUA))
                        .body(List.of(
                                DialogBody.plainMessage(Component.text(
                                        "현재 월드보더: " + Math.round(wcm.getBorderSize()) + " x " + Math.round(wcm.getBorderSize()) + " (기본값: 10000)",
                                        NamedTextColor.GRAY))
                        ))
                        .inputs(List.of(
                                DialogInput.text("border_size", Component.text("월드보더 크기 (예: 10000 = 10000x10000)"))
                                        .initial(String.valueOf(Math.round(wcm.getBorderSize())))
                                        .maxLength(10)
                                        .width(220)
                                        .build(),
                                DialogInput.text("border_time", Component.text("변경 시간(초, 0 입력 시 즉시 적용)"))
                                        .initial("0")
                                        .maxLength(6)
                                        .width(220)
                                        .build()
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(applyBtn, backBtn))
        );

        player.showDialog(dialog);
    }

    /**
     * 📏 OP 전용: 스폰 분포도 범위(반경) & 플레이어 간 최소 이격 거리 설정 Dialog
     */
    public void openSpawnSpreadDialog(Player player) {
        if (!player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }
        WorldControlManager wcm = plugin.getWorldControlManager();
        int maxPossibleRadius = wcm.getMaxSafeSpreadRadius(wcm.getBorderSize());

        ActionButton saveBtn = ActionButton.builder(Component.text("저장하기", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        String rawRadius = view.getText("spread_radius");
                        String rawMinDist = view.getText("spread_min_dist");
                        runNextTick(() -> {
                            int radius;
                            int minDist;
                            try {
                                radius = Integer.parseInt(rawRadius != null ? rawRadius.trim() : "");
                                minDist = Integer.parseInt(rawMinDist != null ? rawMinDist.trim() : "");
                            } catch (NumberFormatException ex) {
                                p.sendMessage(manager.prefix().append(Component.text("분포 반경과 최소 거리는 숫자로 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            if (radius < WorldControlManager.MIN_SPREAD_RADIUS) {
                                p.sendMessage(manager.prefix().append(Component.text("스폰 분포 반경은 최소 " + WorldControlManager.MIN_SPREAD_RADIUS + " 블록 이상이어야 합니다.", NamedTextColor.RED)));
                                return;
                            }
                            if (minDist < 50) {
                                p.sendMessage(manager.prefix().append(Component.text("플레이어 간 최소 거리는 50 블록 이상이어야 합니다.", NamedTextColor.RED)));
                                return;
                            }
                            wcm.setSpreadSettings(radius, minDist);
                            p.sendMessage(manager.prefix().append(Component.text(
                                    "📏 스폰 분포도가 저장되었습니다! (분포 반경: ±" + wcm.getEffectiveSpreadRadius()
                                            + "m / 플레이어 간 최소 거리: " + wcm.getMinPlayerDistance() + "m)",
                                    NamedTextColor.GREEN)));
                            openWorldControlPanel(p);
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton backBtn = ActionButton.builder(Component.text("뒤로가기", NamedTextColor.GRAY))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openWorldControlPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("📏 스폰 분포도 범위 설정 (OP)", NamedTextColor.GREEN))
                        .body(List.of(
                                DialogBody.plainMessage(Component.text(
                                        "현재 월드보더 기준 최대 분포 반경: ±" + maxPossibleRadius + "m", NamedTextColor.GRAY)),
                                DialogBody.plainMessage(Component.text(
                                        "분포 반경과 최소 거리를 크게 설정할수록 각 플레이어가 서로 엄청 멀리 떨어져 스폰됩니다.", NamedTextColor.GRAY))
                        ))
                        .inputs(List.of(
                                DialogInput.text("spread_radius", Component.text("스폰 분포 반경 (중심에서 ±블록, 기본 4500)"))
                                        .initial(String.valueOf(wcm.getEffectiveSpreadRadius()))
                                        .maxLength(8)
                                        .width(220)
                                        .build(),
                                DialogInput.text("spread_min_dist", Component.text("플레이어 간 최소 이격 거리 (블록, 기본 1500)"))
                                        .initial(String.valueOf(wcm.getMinPlayerDistance()))
                                        .maxLength(8)
                                        .width(220)
                                        .build()
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(saveBtn, backBtn))
        );

        player.showDialog(dialog);
    }

    /**
     * 🌍 OP 전용: 전체 플레이어 원거리 랜덤 분산 실행 확인 Dialog
     */
    public void openSpreadConfirmDialog(Player player) {
        if (!player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }
        WorldControlManager wcm = plugin.getWorldControlManager();

        ActionButton confirmBtn = ActionButton.builder(Component.text("🌍 지금 원거리 분산 실행", NamedTextColor.GREEN))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            int count = wcm.spreadAllOnlinePlayers(p);
                            if (count == -1) {
                                p.sendMessage(manager.prefix().append(Component.text("이미 전체 플레이어 분산이 진행 중입니다. 잠시만 기다려주세요.", NamedTextColor.YELLOW)));
                            } else if (count == 0) {
                                p.sendMessage(manager.prefix().append(Component.text("분산할 온라인 플레이어가 없습니다. (OP 관전 모드 플레이어는 제외)", NamedTextColor.YELLOW)));
                            }
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton cancelBtn = ActionButton.builder(Component.text("취소", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openWorldControlPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🌍 전체 플레이어 원거리 분산 확인", NamedTextColor.GOLD))
                        .body(List.of(
                                DialogBody.plainMessage(Component.text(
                                        "접속 중인 모든 플레이어를 서로 멀리 떨어진 안전한 지상 좌표로 분산 텔레포트합니다.", NamedTextColor.WHITE)),
                                DialogBody.plainMessage(Component.text(
                                        "현재 설정: 반경 ±" + wcm.getEffectiveSpreadRadius() + "m / 플레이어 간 최소 거리 " + wcm.getMinPlayerDistance() + "m (OP 관전자는 제외)",
                                        NamedTextColor.GRAY))
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(confirmBtn, cancelBtn))
        );

        player.showDialog(dialog);
    }

    public void openKickDialog(Player player) {
        if (manager.isBlockedByServerLock(player)) {
            player.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 팀원을 강퇴할 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) return;
        if (!team.getLeader().equals(player.getUniqueId()) && !player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("팀장만 팀원을 강퇴할 수 있습니다.", NamedTextColor.RED)));
            return;
        }

        List<ActionButton> buttons = new ArrayList<>();
        for (UUID mId : team.getMembers()) {
            if (mId.equals(player.getUniqueId())) continue;
            OfflinePlayer op = Bukkit.getOfflinePlayer(mId);
            String mName = op.getName() != null ? op.getName() : "알수없음";
            buttons.add(ActionButton.builder(Component.text("🚫 " + mName, NamedTextColor.RED))
                    .width(140)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                TeamData current = manager.getPlayerTeam(p.getUniqueId());
                                if (current == null || !current.isMember(mId)) return;
                                manager.removePlayerFromCurrentTeam(mId, true, true);
                                manager.notifyTeam(current, Component.text(mName + "님이 팀에서 강퇴되었습니다.", NamedTextColor.YELLOW));
                                Player kicked = Bukkit.getPlayer(mId);
                                if (kicked != null && kicked.isOnline()) {
                                    kicked.sendMessage(manager.prefix().append(Component.text("[" + current.getName() + "] 팀에서 강퇴되었습니다.", NamedTextColor.RED)));
                                }
                                openTeamSettingsPanel(p);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 뒤로가기", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamSettingsPanel(p));
                    }
                }, oneUse()))
                .build();

        if (buttons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("🚫 팀원 강퇴", NamedTextColor.RED))
                            .body(List.of(DialogBody.plainMessage(Component.text("강퇴할 다른 팀원이 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            player.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🚫 팀원 강퇴", NamedTextColor.RED))
                        .body(List.of(DialogBody.plainMessage(Component.text("팀에서 추방할 팀원을 선택하세요.", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    public void openTransferLeaderDialog(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) return;
        if (!team.getLeader().equals(player.getUniqueId()) && !player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("팀장만 팀장을 위임할 수 있습니다.", NamedTextColor.RED)));
            return;
        }

        List<ActionButton> buttons = new ArrayList<>();
        for (UUID mId : team.getMembers()) {
            if (mId.equals(team.getLeader())) continue;
            OfflinePlayer op = Bukkit.getOfflinePlayer(mId);
            String mName = op.getName() != null ? op.getName() : "알수없음";
            buttons.add(ActionButton.builder(Component.text("👑 " + mName, NamedTextColor.GOLD))
                    .width(140)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                TeamData current = manager.getPlayerTeam(p.getUniqueId());
                                if (current == null) return;
                                if (manager.transferLeader(current, mId)) {
                                    manager.notifyTeam(current, Component.text("새 팀장이 ", NamedTextColor.WHITE)
                                            .append(Component.text(mName, NamedTextColor.GOLD))
                                            .append(Component.text("님으로 변경되었습니다!", NamedTextColor.WHITE)));
                                }
                                openTeamPanel(p);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 뒤로가기", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamSettingsPanel(p));
                    }
                }, oneUse()))
                .build();

        if (buttons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("👑 팀장 위임", NamedTextColor.GOLD))
                            .body(List.of(DialogBody.plainMessage(Component.text("팀장을 넘겨줄 다른 팀원이 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            player.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("👑 팀장 위임", NamedTextColor.GOLD))
                        .body(List.of(DialogBody.plainMessage(Component.text("새 팀장으로 임명할 팀원을 선택하세요.", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    public void openDisbandConfirmDialog(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) return;
        if (manager.isBlockedByServerLock(player)) {
            player.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 해체할 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (!team.getLeader().equals(player.getUniqueId()) && !player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("팀장만 팀을 해체할 수 있습니다.", NamedTextColor.RED)));
            return;
        }

        ActionButton confirmBtn = ActionButton.builder(Component.text("💥 정말 해체하기", NamedTextColor.RED))
                .width(140)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            TeamData current = manager.getPlayerTeam(p.getUniqueId());
                            if (current != null && (current.getLeader().equals(p.getUniqueId()) || p.isOp())) {
                                manager.disbandTeam(current);
                            }
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton cancelBtn = ActionButton.builder(Component.text("취소", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamSettingsPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("💥 팀 해체 확인", NamedTextColor.RED))
                        .body(List.of(
                                DialogBody.plainMessage(
                                        Component.text("[" + team.getName() + "]", team.getColor().getColor())
                                                .append(Component.text(" 팀을 정말 해체하시겠습니까?", NamedTextColor.WHITE))
                                ),
                                DialogBody.plainMessage(Component.text("모든 팀원이 팀에서 해제되고 팀 나침반이 회수됩니다.", NamedTextColor.GRAY))
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(confirmBtn, cancelBtn))
        );

        player.showDialog(dialog);
    }

    public void openCompassTargetDialog(Player player) {
        CompassManager cm = plugin.getCompassManager();
        boolean opSpec = manager.isOpSpectator(player);
        TeamData myTeam = manager.getPlayerTeam(player.getUniqueId());

        if (myTeam == null && !opSpec) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }

        CompassManager.TrackingTarget active = cm.getActiveTarget(player.getUniqueId());
        List<DialogBody> bodies = new ArrayList<>();
        List<ActionButton> buttons = new ArrayList<>();

        bodies.add(DialogBody.plainMessage(Component.text(
                opSpec ? "[OP 관전] 추적할 플레이어, 사망 위치 또는 SOS 핑을 선택하세요."
                        : "추적할 팀원, 사망 위치 또는 SOS 핑을 선택하세요.",
                NamedTextColor.GRAY)));

        List<UUID> trackables = cm.getTrackablePlayers(player);
        for (UUID targetId : trackables) {
            Player online = Bukkit.getPlayer(targetId);
            OfflinePlayer op = Bukkit.getOfflinePlayer(targetId);
            String name = online != null ? online.getName() : (op.getName() != null ? op.getName() : "알수없음");
            TeamData targetTeam = manager.getPlayerTeam(targetId);
            NamedTextColor color = targetTeam != null ? targetTeam.getColor().getColor() : NamedTextColor.WHITE;

            boolean isSelected = active != null
                    && active.type == CompassManager.TargetType.PLAYER
                    && targetId.equals(active.targetPlayerId);

            String distText;
            if (online == null || !online.isOnline()) {
                distText = "오프라인";
            } else if (!player.getWorld().equals(online.getWorld())) {
                distText = CompassManager.formatWorldName(online.getWorld());
            } else {
                distText = Math.round(player.getLocation().distance(online.getLocation())) + "m";
            }

            String prefix = (isSelected ? "✔ " : "")
                    + (opSpec && targetTeam != null ? "[" + targetTeam.getName() + "] " : "");

            Component label = Component.text(prefix + name, online != null ? color : NamedTextColor.DARK_GRAY)
                    .append(Component.text(" (" + distText + ")", NamedTextColor.GRAY));

            buttons.add(ActionButton.builder(label)
                    .width(160)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> cm.selectPlayerTarget(p, targetId));
                        }
                    }, oneUse()))
                    .build());
        }

        List<CompassManager.DeathRecord> deaths = cm.getVisibleDeathRecords(player);
        for (CompassManager.DeathRecord rec : deaths) {
            boolean isSelected = active != null
                    && active.type == CompassManager.TargetType.DEATH_LOCATION
                    && rec.playerId.equals(active.targetPlayerId);

            UUID deadId = rec.playerId;
            Component label = Component.text((isSelected ? "✔ " : "") + "☠ 사망: " + rec.playerName, NamedTextColor.RED)
                    .append(Component.text(" (" + rec.getRemainingSeconds() + "초)", NamedTextColor.GRAY));

            buttons.add(ActionButton.builder(label)
                    .width(160)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> cm.selectDeathTarget(p, deadId));
                        }
                    }, oneUse()))
                    .build());
        }

        List<CompassManager.SosPingRecord> pings = cm.getVisibleSosPings(player);
        for (CompassManager.SosPingRecord rec : pings) {
            boolean isSelected = active != null
                    && active.type == CompassManager.TargetType.SOS_PING
                    && rec.teamId.equals(active.teamId);

            String pingTeamId = rec.teamId;
            Component label = Component.text((isSelected ? "✔ " : "") + "⚠ SOS: " + rec.senderName, NamedTextColor.GOLD)
                    .append(Component.text(" (" + rec.getRemainingSeconds() + "초)", NamedTextColor.GRAY));

            buttons.add(ActionButton.builder(label)
                    .width(160)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> cm.selectSosTarget(p, pingTeamId));
                        }
                    }, oneUse()))
                    .build());
        }

        if (myTeam != null) {
            long sosCooldown = cm.getSosCooldownRemainingSeconds(player.getUniqueId());
            if (sosCooldown > 0L) {
                buttons.add(ActionButton.builder(Component.text("⏳ SOS 쿨타임 (" + sosCooldown + "초 남음)", NamedTextColor.GRAY))
                        .width(160)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> {
                                    if (cm.isSosOnCooldown(p.getUniqueId())) {
                                        cm.notifySosCooldown(p);
                                    } else {
                                        cm.triggerSosPing(p);
                                    }
                                });
                            }
                        }, oneUse()))
                        .build());
            } else {
                buttons.add(ActionButton.builder(Component.text("⚠ 내 위치 SOS 핑 보내기", NamedTextColor.YELLOW))
                        .width(160)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> cm.triggerSosPing(p));
                            }
                        }, oneUse()))
                        .build());
            }
        }

        ActionButton closeBtn = ActionButton.builder(Component.text("닫기", NamedTextColor.GRAY)).width(120).build();

        if (buttons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("🎯 나침반 타겟 선택", NamedTextColor.AQUA))
                            .body(List.of(DialogBody.plainMessage(Component.text("현재 추적 가능한 대상이 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(closeBtn))
            );
            player.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text(opSpec ? "🎯 [OP] 전체 타겟 선택" : "🎯 팀 나침반 타겟 선택",
                                opSpec ? NamedTextColor.GOLD : NamedTextColor.AQUA))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(closeBtn).build())
        );

        player.showDialog(dialog);
    }

    /**
     * 팀 생성 다이얼로그 (이름 + 정원 + 색깔 + 가입 방식 + 아군 공격 방지)
     */
    public void openCreateDialog(Player player) {
        if (manager.isBlockedByServerLock(player)) {
            player.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 팀을 생성할 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (manager.hasTeam(player.getUniqueId())) {
            player.sendMessage(manager.prefix().append(Component.text("이미 팀에 소속되어 있습니다.", NamedTextColor.RED)));
            return;
        }

        List<SingleOptionDialogInput.OptionEntry> colorOptions = new ArrayList<>();
        for (TeamColor tc : TeamColor.getAvailableColors(player)) {
            colorOptions.add(SingleOptionDialogInput.OptionEntry.create(
                    tc.name(),
                    Component.text("■ " + tc.getDisplayLabel(), tc.getColor()),
                    tc == TeamColor.AQUA
            ));
        }

        List<SingleOptionDialogInput.OptionEntry> privacyOptions = List.of(
                SingleOptionDialogInput.OptionEntry.create("OPEN", Component.text("🔓 입장 요청 허용 (팀장 수락 필요)", NamedTextColor.GREEN), true),
                SingleOptionDialogInput.OptionEntry.create("LOCKED", Component.text("🔒 초대 전용 (초대 수락으로만 입장)", NamedTextColor.RED), false)
        );

        List<SingleOptionDialogInput.OptionEntry> ffOptions = List.of(
                SingleOptionDialogInput.OptionEntry.create("PROTECTED", Component.text("🛡 아군 공격 방지 ON (팀원 보호)", NamedTextColor.GREEN), true),
                SingleOptionDialogInput.OptionEntry.create("ALLOW", Component.text("⚔ 아군 공격 방지 OFF (팀원 공격 가능)", NamedTextColor.RED), false)
        );

        ActionButton createBtn = ActionButton.builder(Component.text("팀 생성", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        String rawName = view.getText("team_name");
                        String rawMax = view.getText("team_max");
                        String colorKey = view.getText("team_color");
                        String privacyKey = view.getText("team_privacy");
                        String ffKey = view.getText("team_ff");
                        runNextTick(() -> {
                            if (manager.isBlockedByServerLock(p)) {
                                p.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태입니다.", NamedTextColor.RED)));
                                return;
                            }
                            if (rawName == null || rawName.trim().isEmpty()) {
                                p.sendMessage(manager.prefix().append(Component.text("팀 이름을 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            int maxMembers = TeamData.DEFAULT_MAX_MEMBERS;
                            if (rawMax != null && !rawMax.trim().isEmpty()) {
                                try {
                                    maxMembers = Integer.parseInt(rawMax.trim());
                                } catch (NumberFormatException ex) {
                                    p.sendMessage(manager.prefix().append(Component.text("팀 정원은 숫자(" + TeamData.MIN_MAX_MEMBERS + "~" + TeamData.MAX_ALLOWED_MEMBERS + ")로 입력해주세요.", NamedTextColor.RED)));
                                    return;
                                }
                                if (maxMembers < TeamData.MIN_MAX_MEMBERS || maxMembers > TeamData.MAX_ALLOWED_MEMBERS) {
                                    p.sendMessage(manager.prefix().append(Component.text("팀 정원은 " + TeamData.MIN_MAX_MEMBERS + "~" + TeamData.MAX_ALLOWED_MEMBERS + "명 사이여야 합니다.", NamedTextColor.RED)));
                                    return;
                                }
                            }
                            TeamColor selectedColor = TeamColor.parse(colorKey);
                            if (selectedColor == null) selectedColor = TeamColor.AQUA;
                            if (!selectedColor.canUse(p)) {
                                p.sendMessage(manager.prefix().append(Component.text("'" + selectedColor.getKoreanName() + "' 팀 색상은 서버 OP만 적용할 수 있습니다.", NamedTextColor.RED)));
                                return;
                            }
                            boolean open = !"LOCKED".equalsIgnoreCase(privacyKey);
                            boolean ffProtected = !"ALLOW".equalsIgnoreCase(ffKey);

                            TeamData created = manager.createTeam(rawName.trim(), selectedColor, open, ffProtected, maxMembers, p);
                            if (created != null) {
                                p.sendMessage(manager.prefix()
                                        .append(Component.text("[" + created.getName() + "]", created.getColor().getColor()))
                                        .append(Component.text(" 팀을 생성했습니다! (정원 " + created.getMaxMembers() + "명)", NamedTextColor.GREEN)));
                                openTeamPanel(p);
                            } else {
                                p.sendMessage(manager.prefix().append(Component.text("팀 생성 실패! 이미 존재하는 이름이거나 16자를 초과했습니다.", NamedTextColor.RED)));
                            }
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton backBtn = ActionButton.builder(Component.text("뒤로가기", NamedTextColor.GRAY))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("➕ 새 팀 생성", NamedTextColor.AQUA))
                        .body(List.of(DialogBody.plainMessage(Component.text("팀 이름, 팀 정원, 색깔(아군 전용 ESP), 가입 방식을 설정하세요.", NamedTextColor.GRAY))))
                        .inputs(List.of(
                                DialogInput.text("team_name", Component.text("팀 이름 (최대 16자)")).maxLength(16).width(220).build(),
                                DialogInput.text("team_max", Component.text("팀 정원 (1~100명)")).initial(String.valueOf(TeamData.DEFAULT_MAX_MEMBERS)).maxLength(3).width(220).build(),
                                DialogInput.singleOption("team_color", Component.text("팀 색깔"), colorOptions).width(220).build(),
                                DialogInput.singleOption("team_privacy", Component.text("가입 방식"), privacyOptions).width(220).build(),
                                DialogInput.singleOption("team_ff", Component.text("아군 공격 방지"), ffOptions).width(220).build()
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(createBtn, backBtn))
        );

        player.showDialog(dialog);
    }

    public void openRenameDialog(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }

        ActionButton confirmBtn = ActionButton.builder(Component.text("변경하기", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        String newName = view.getText("new_name");
                        runNextTick(() -> {
                            TeamData current = manager.getPlayerTeam(p.getUniqueId());
                            if (current == null) return;
                            if (newName == null || newName.trim().isEmpty()) {
                                p.sendMessage(manager.prefix().append(Component.text("새 팀 이름을 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            if (manager.renameTeam(current, newName.trim())) {
                                manager.notifyTeam(current, Component.text("팀 이름이 ", NamedTextColor.WHITE)
                                        .append(Component.text("[" + current.getName() + "]", current.getColor().getColor()))
                                        .append(Component.text("(으)로 변경되었습니다!", NamedTextColor.WHITE)));
                                openTeamSettingsPanel(p);
                            } else {
                                p.sendMessage(manager.prefix().append(Component.text("이미 존재하는 이름이거나 16자를 초과했습니다.", NamedTextColor.RED)));
                            }
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton backBtn = ActionButton.builder(Component.text("뒤로가기", NamedTextColor.GRAY))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamSettingsPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("✏ 팀 이름 변경", NamedTextColor.YELLOW))
                        .body(List.of(DialogBody.plainMessage(
                                Component.text("현재 팀 이름: ", NamedTextColor.GRAY)
                                        .append(Component.text(team.getName(), team.getColor().getColor()))
                        )))
                        .inputs(List.of(
                                DialogInput.text("new_name", Component.text("새 팀 이름 (최대 16자)"))
                                        .initial(team.getName())
                                        .maxLength(16)
                                        .width(220)
                                        .build()
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(confirmBtn, backBtn))
        );

        player.showDialog(dialog);
    }

    public void openColorDialog(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }

        List<ActionButton> colorButtons = new ArrayList<>();
        for (TeamColor tc : TeamColor.getAvailableColors(player)) {
            boolean isCurrent = (tc == team.getColor());
            Component label = Component.text((isCurrent ? "✔ " : "■ ") + tc.getDisplayLabel(), tc.getColor());
            colorButtons.add(ActionButton.builder(label)
                    .width(115)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                if (!tc.canUse(p)) {
                                    p.sendMessage(manager.prefix().append(Component.text("'" + tc.getKoreanName() + "' 팀 색상은 서버 OP만 적용할 수 있습니다.", NamedTextColor.RED)));
                                    return;
                                }
                                TeamData current = manager.getPlayerTeam(p.getUniqueId());
                                if (current == null) return;
                                manager.setTeamColor(current, tc);
                                manager.notifyTeam(current, Component.text("팀 색깔(아군 전용 ESP)이 ", NamedTextColor.WHITE)
                                        .append(Component.text(tc.getKoreanName(), tc.getColor()))
                                        .append(Component.text("(으)로 변경되었습니다!", NamedTextColor.WHITE)));
                                openTeamSettingsPanel(p);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 뒤로가기", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamSettingsPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🎨 팀 색깔 지정 (아군 전용 ESP)", NamedTextColor.AQUA))
                        .body(List.of(DialogBody.plainMessage(Component.text("선택한 색깔로 우리 팀원에게만 보이는 ESP와 이름표 색이 변경됩니다.", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(colorButtons).columns(3).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    public void openInviteDialog(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (team.isFull()) {
            player.sendMessage(manager.prefix().append(Component.text("팀 정원이 가득 차서 초대할 수 없습니다! (" + team.getMembers().size() + "/" + team.getMaxMembers() + "명)", NamedTextColor.RED)));
            return;
        }

        List<ActionButton> playerButtons = new ArrayList<>();
        for (Player target : Bukkit.getOnlinePlayers()) {
            if (target.getUniqueId().equals(player.getUniqueId())) continue;
            if (team.isMember(target.getUniqueId())) continue;

            UUID targetId = target.getUniqueId();
            playerButtons.add(ActionButton.builder(Component.text(target.getName(), NamedTextColor.WHITE))
                    .width(130)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                Player onlineTarget = Bukkit.getPlayer(targetId);
                                if (onlineTarget == null) {
                                    p.sendMessage(manager.prefix().append(Component.text("플레이어가 오프라인입니다.", NamedTextColor.RED)));
                                    return;
                                }
                                sendInvite(p, onlineTarget);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 뒤로가기", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamPanel(p));
                    }
                }, oneUse()))
                .build();

        if (playerButtons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("✉ 팀원 초대", NamedTextColor.GREEN))
                            .body(List.of(DialogBody.plainMessage(Component.text("초대할 수 있는 온라인 플레이어가 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            player.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("✉ 팀원 초대 (" + team.getMembers().size() + "/" + team.getMaxMembers() + "명)", NamedTextColor.GREEN))
                        .body(List.of(DialogBody.plainMessage(Component.text("초대할 플레이어를 선택하세요. 상대가 수락해야 합류됩니다.", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(playerButtons).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    public void sendInvite(Player inviter, Player target) {
        if (manager.isBlockedByServerLock(inviter)) {
            inviter.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 초대할 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        TeamData team = manager.getPlayerTeam(inviter.getUniqueId());
        if (team == null) {
            inviter.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (team.isMember(target.getUniqueId())) {
            inviter.sendMessage(manager.prefix().append(Component.text("이미 같은 팀원입니다.", NamedTextColor.RED)));
            return;
        }
        if (team.isFull()) {
            inviter.sendMessage(manager.prefix().append(Component.text("팀 정원이 가득 차서 초대할 수 없습니다! (" + team.getMembers().size() + "/" + team.getMaxMembers() + "명)", NamedTextColor.RED)));
            return;
        }

        manager.invitePlayer(target.getUniqueId(), team);
        inviter.sendMessage(manager.prefix()
                .append(Component.text(target.getName() + "님에게 팀 초대를 보냈습니다.", NamedTextColor.GREEN)));

        target.sendMessage(manager.prefix()
                .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                .append(Component.text(" 팀에서 초대가 왔습니다! ", NamedTextColor.WHITE))
                .append(Component.text("/team accept", NamedTextColor.YELLOW))
                .append(Component.text(" 로 수락할 수 있습니다.", NamedTextColor.WHITE)));

        target.playSound(target.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.3f);
        openInviteConfirmDialog(target, team, inviter.getName());
    }

    public void openInviteConfirmDialog(Player target, TeamData team, String inviterName) {
        ActionButton acceptBtn = ActionButton.builder(Component.text("✔ 수락하기", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> acceptInviteAction(p));
                    }
                }, oneUse()))
                .build();

        ActionButton denyBtn = ActionButton.builder(Component.text("✖ 거절하기", NamedTextColor.RED))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            manager.clearInvite(p.getUniqueId());
                            p.sendMessage(manager.prefix().append(Component.text("팀 초대를 거절했습니다.", NamedTextColor.YELLOW)));
                        });
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("✉ 팀 초대 도착!", NamedTextColor.AQUA))
                        .body(List.of(
                                DialogBody.plainMessage(
                                        Component.text(inviterName + "님이 ", NamedTextColor.WHITE)
                                                .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                                                .append(Component.text(" 팀으로 초대했습니다.", NamedTextColor.WHITE))
                                ),
                                DialogBody.plainMessage(Component.text("현재 정원: " + team.getMembers().size() + "/" + team.getMaxMembers() + "명 (수락 시 합류)", NamedTextColor.GRAY))
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(acceptBtn, denyBtn))
        );

        target.showDialog(dialog);
    }

    public void acceptInviteAction(Player player) {
        if (manager.isBlockedByServerLock(player)) {
            player.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 합류할 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        TeamData invitedTeam = manager.getPendingInvite(player.getUniqueId());
        if (invitedTeam == null) {
            player.sendMessage(manager.prefix().append(Component.text("받은 팀 초대가 없습니다.", NamedTextColor.RED)));
            return;
        }

        TeamManager.JoinResult result = manager.approveJoinOrMove(player.getUniqueId(), invitedTeam);
        switch (result) {
            case SUCCESS -> manager.notifyTeam(invitedTeam, Component.text(player.getName() + "님이 팀 초대를 수락해 합류했습니다! ", NamedTextColor.GREEN)
                    .append(Component.text("(" + invitedTeam.getMembers().size() + "/" + invitedTeam.getMaxMembers() + "명)", NamedTextColor.GRAY)));
            case TEAM_FULL -> {
                manager.clearInvite(player.getUniqueId());
                player.sendMessage(manager.prefix().append(Component.text("해당 팀의 정원이 가득 차서 합류할 수 없습니다! (" + invitedTeam.getMembers().size() + "/" + invitedTeam.getMaxMembers() + "명)", NamedTextColor.RED)));
            }
            case ALREADY_IN_TEAM -> {
                manager.clearInvite(player.getUniqueId());
                player.sendMessage(manager.prefix().append(Component.text("이미 해당 팀에 소속되어 있습니다.", NamedTextColor.YELLOW)));
            }
            default -> {
                manager.clearInvite(player.getUniqueId());
                player.sendMessage(manager.prefix().append(Component.text("팀에 합류할 수 없습니다.", NamedTextColor.RED)));
            }
        }
    }

    public void openTeamListDialog(Player player) {
        List<DialogBody> bodies = new ArrayList<>();

        if (manager.getAllTeams().isEmpty()) {
            bodies.add(DialogBody.plainMessage(Component.text("현재 생성된 팀이 없습니다.", NamedTextColor.GRAY)));
        } else {
            for (TeamData team : manager.getAllTeams()) {
                Component lockBadge = team.isOpen()
                        ? Component.text("🔓 ", NamedTextColor.GREEN)
                        : Component.text("🔒 ", NamedTextColor.RED);

                Component line = lockBadge
                        .append(Component.text("[" + team.getName() + "] ", team.getColor().getColor()))
                        .append(Component.text("(" + team.getMembers().size() + "/" + team.getMaxMembers() + "명): ",
                                team.isFull() ? NamedTextColor.RED : NamedTextColor.GRAY));

                List<UUID> members = team.getMembers();
                for (int i = 0; i < members.size(); i++) {
                    UUID mId = members.get(i);
                    OfflinePlayer op = Bukkit.getOfflinePlayer(mId);
                    String mName = op.getName() != null ? op.getName() : "알수없음";
                    boolean online = op.isOnline();
                    boolean isLeader = mId.equals(team.getLeader());

                    Component memberComp = Component.text((isLeader ? "★" : "") + mName, online ? NamedTextColor.WHITE : NamedTextColor.DARK_GRAY);
                    line = line.append(memberComp);
                    if (i < members.size() - 1) {
                        line = line.append(Component.text(", ", NamedTextColor.GRAY));
                    }
                }
                bodies.add(DialogBody.plainMessage(line, 340));
            }
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 팀 패널로 돌아가기", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("📋 전체 팀 목록 (🔓요청허용 / 🔒초대전용)", NamedTextColor.AQUA))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.notice(backBtn))
        );

        player.showDialog(dialog);
    }
}
