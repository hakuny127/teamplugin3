package com.kaiser.teamplugin;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.block.BlockBreakBlockEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class TeamListener implements Listener {
    private static final Set<PotionEffectType> HARMFUL_POTION_EFFECTS = Set.of(
            PotionEffectType.POISON,
            PotionEffectType.WITHER,
            PotionEffectType.INSTANT_DAMAGE,
            PotionEffectType.SLOWNESS,
            PotionEffectType.WEAKNESS,
            PotionEffectType.BLINDNESS,
            PotionEffectType.HUNGER,
            PotionEffectType.NAUSEA,
            PotionEffectType.MINING_FATIGUE
    );

    private final TeamPlugin plugin;
    private final TeamManager manager;
    private final CompassManager compassManager;
    private static final long LAST_ATTACKER_WINDOW_MS = 15_000L;

    private record LastAttacker(UUID attackerId, long timestamp) {}

    private final Map<UUID, Long> rightClickCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, LastAttacker> lastPvpAttackers = new ConcurrentHashMap<>();
    private final Map<UUID, LastAttacker> crystalAttackers = new ConcurrentHashMap<>();

    public TeamListener(TeamPlugin plugin, TeamManager manager, CompassManager compassManager) {
        this.plugin = plugin;
        this.manager = manager;
        this.compassManager = compassManager;
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        if (plugin.getWorldControlManager() != null) {
            plugin.getWorldControlManager().applyWorldBorderToWorld(event.getWorld(), 0);
        }
    }

    /**
     * 첫 청크가 클라이언트로 전송되기 직전(PlayerLoginEvent)에 Anti-Xray 권한을 확정:
     * - 비 OP: 무조건 paper.antixray.bypass = false (Anti-Xray 강제 적용)
     * - OP (해제 ON): paper.antixray.bypass = true (전 높이 가짜 광물 0%)
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onLogin(PlayerLoginEvent event) {
        if (plugin.getAntiXrayManager() != null) {
            plugin.getAntiXrayManager().syncPlayerPermission(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        manager.syncPlayerVisuals(player);
        plugin.getEspManager().registerPlayer(player);
        if (plugin.getAntiXrayManager() != null) {
            plugin.getAntiXrayManager().syncPlayerPermission(player);
        }

        // 비정상 종료 등으로 남아있을 수 있는 만료된 만회 나침반 정리
        compassManager.purgeOrphanedRecoveryCompass(player);

        if (!manager.hasTeam(player.getUniqueId()) && !manager.isOpSpectator(player)) {
            compassManager.reclaimCompassIfNeeded(player, false);
        }

        Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.getEspManager().refreshForPlayer(player), 2L);
        if (plugin.getCombatManager() != null) {
            plugin.getCombatManager().handlePlayerJoin(player);
        }

        // 자동 원거리 스폰: 최초 접속 플레이어를 기존 플레이어들과 엄청 멀리 떨어진 안전 지대로 분산
        WorldControlManager wcm = plugin.getWorldControlManager();
        if (wcm != null && wcm.isAutoSpreadEnabled() && !player.hasPlayedBefore() && !manager.isOpSpectator(player)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    wcm.spreadSinglePlayer(player, true);
                }
            }, 4L);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (plugin.getCombatManager() != null) {
            plugin.getCombatManager().handlePlayerQuit(player);
        }
        compassManager.handlePlayerQuitForRecovery(player);
        manager.clearOpChatTargetTeam(player.getUniqueId());
        if (plugin.getAntiXrayManager() != null) {
            plugin.getAntiXrayManager().cleanupAttachment(player);
        }
        plugin.getEspManager().unregisterPlayer(player);
        rightClickCooldowns.remove(player.getUniqueId());
        lastPvpAttackers.remove(player.getUniqueId());
    }


    /**
     * PvP 전투(30초) 중 로비·스폰·홈 이동 명령어 차단
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        CombatManager cbm = plugin.getCombatManager();
        if (cbm != null && cbm.isBlockedEscapeCommand(player, event.getMessage())) {
            event.setCancelled(true);
            long rem = cbm.getRemainingSeconds(player.getUniqueId());
            player.sendMessage(manager.prefix().append(Component.text(
                    "⚔ PvP 전투 중에는 이동/로비 명령어를 사용할 수 없습니다! (" + rem + "초 남음 · 이탈 시 구속·실명·위치 공개)",
                    NamedTextColor.RED)));
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        WorldControlManager wcm = plugin.getWorldControlManager();
        if (wcm != null && wcm.isAutoSpreadEnabled() && !event.isBedSpawn() && !event.isAnchorSpawn()
                && !manager.isOpSpectator(player)) {
            org.bukkit.Location assigned = wcm.getAssignedSpawn(player.getUniqueId());
            if (assigned != null) {
                event.setRespawnLocation(assigned);
            } else {
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (player.isOnline()) {
                        wcm.spreadSinglePlayer(player, true);
                    }
                }, 3L);
            }
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            manager.syncPlayerVisuals(player);
            plugin.getEspManager().refreshForPlayer(player);
        }, 2L);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.getEspManager().refreshForPlayer(player), 2L);
        if (plugin.getAntiXrayManager() != null) {
            plugin.getAntiXrayManager().onOpWorldChange(player);
        }
    }

    @EventHandler
    public void onTrackEntity(PlayerTrackEntityEvent event) {
        if (event.getEntity() instanceof Player target) {
            Player viewer = event.getPlayer();
            Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.getEspManager().updateGlow(viewer, target), 1L);
        }
    }

    /**
     * 아군 공격 방지 (팀 설정 패널에서 팀별 ON/OFF 가능)
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        // 엔드 수정을 친 플레이어를 기록해 엔드 수정 PvP 처치도 정확히 킬러로 판별
        if (event.getEntity() instanceof EnderCrystal crystal) {
            Player crystalHitter = resolveAttacker(event.getDamager());
            if (crystalHitter != null) {
                crystalAttackers.put(crystal.getUniqueId(), new LastAttacker(crystalHitter.getUniqueId(), System.currentTimeMillis()));
            }
            return;
        }

        if (!(event.getEntity() instanceof Player victim)) return;

        Player attacker = resolveAttacker(event.getDamager());
        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) return;

        if (manager.areSameTeam(attacker.getUniqueId(), victim.getUniqueId())) {
            TeamData team = manager.getPlayerTeam(victim.getUniqueId());
            if (team != null && team.isFriendlyFireProtected()) {
                event.setCancelled(true);
                return;
            }
        }

        // 최근 PvP 공격자 기록 (낙사·용암·공허 밀치기·간접 폭발 처치에도 적 머리 정상 드롭)
        lastPvpAttackers.put(victim.getUniqueId(), new LastAttacker(attacker.getUniqueId(), System.currentTimeMillis()));

        // PvP 전투 상태(30초) 진입 / 갱신 (서로 맞으면 다시 30초로 복귀)
        if (plugin.getCombatManager() != null) {
            plugin.getCombatManager().tagPvp(attacker, victim);
        }
    }

    private Player resolveAttacker(Entity damager) {
        if (damager == null) return null;
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Player p) return p;
        if (damager instanceof TNTPrimed tnt && tnt.getSource() instanceof Player p) return p;
        if (damager instanceof AreaEffectCloud cloud && cloud.getSource() instanceof Player p) return p;
        if (damager instanceof Tameable tame && tame.isTamed() && tame.getOwner() instanceof Player p) return p;
        if (damager instanceof EnderCrystal crystal) {
            LastAttacker la = crystalAttackers.remove(crystal.getUniqueId());
            if (la != null && System.currentTimeMillis() - la.timestamp() <= 5_000L) {
                return Bukkit.getPlayer(la.attackerId());
            }
        }
        return null;
    }

    private Player resolveDeathKiller(PlayerDeathEvent event, Player victim) {
        Player killer = victim.getKiller();
        if (killer != null && !killer.getUniqueId().equals(victim.getUniqueId())) {
            return killer;
        }
        Entity causing = event.getDamageSource().getCausingEntity();
        Player fromCausing = resolveAttacker(causing);
        if (fromCausing != null && !fromCausing.getUniqueId().equals(victim.getUniqueId())) {
            return fromCausing;
        }
        Entity direct = event.getDamageSource().getDirectEntity();
        Player fromDirect = resolveAttacker(direct);
        if (fromDirect != null && !fromDirect.getUniqueId().equals(victim.getUniqueId())) {
            return fromDirect;
        }
        LastAttacker recent = lastPvpAttackers.get(victim.getUniqueId());
        if (recent != null && System.currentTimeMillis() - recent.timestamp() <= LAST_ATTACKER_WINDOW_MS) {
            Player recentPlayer = Bukkit.getPlayer(recent.attackerId());
            if (recentPlayer != null && recentPlayer.isOnline() && !recentPlayer.getUniqueId().equals(victim.getUniqueId())) {
                return recentPlayer;
            }
        }
        return null;
    }

    /**
     * 해로운 투척 포션에 대한 아군 공격 방지
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPotionSplash(PotionSplashEvent event) {
        if (!(event.getPotion().getShooter() instanceof Player thrower)) return;

        boolean hasHarmful = false;
        for (PotionEffect effect : event.getPotion().getEffects()) {
            if (HARMFUL_POTION_EFFECTS.contains(effect.getType())) {
                hasHarmful = true;
                break;
            }
        }
        if (!hasHarmful) return;

        TeamData throwerTeam = manager.getPlayerTeam(thrower.getUniqueId());
        boolean ffProtected = throwerTeam != null && throwerTeam.isFriendlyFireProtected();

        for (LivingEntity affected : event.getAffectedEntities()) {
            if (!(affected instanceof Player victim)) continue;
            if (victim.getUniqueId().equals(thrower.getUniqueId())) continue;

            if (ffProtected && manager.areSameTeam(thrower.getUniqueId(), victim.getUniqueId())) {
                event.setIntensity(victim, 0.0);
            } else if (event.getIntensity(victim) > 0.0) {
                lastPvpAttackers.put(victim.getUniqueId(), new LastAttacker(thrower.getUniqueId(), System.currentTimeMillis()));
                if (plugin.getCombatManager() != null) {
                    plugin.getCombatManager().tagPvp(thrower, victim);
                }
            }
        }
    }

    /**
     * 채팅 처리:
     * 1) 팀 전용 채팅 (!메시지 또는 팀 채팅 모드 ON)
     * 2) 일반 채팅: 팀 소속 시 메시지 맨 앞에 [팀이름] (팀 색깔) 자동 표시
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAsyncChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        String plain = PlainTextComponentSerializer.plainText().serialize(event.message());

        boolean prefixTeamChat = plain.startsWith("!") && plain.length() > 1;
        boolean modeTeamChat = manager.isTeamChatEnabled(player.getUniqueId());

        if (prefixTeamChat || modeTeamChat) {
            String textToSend = prefixTeamChat ? plain.substring(1).trim() : plain;

            // OP 전용 단축 문법: !@팀이름 메시지 -> 해당 팀의 팀 채팅으로 즉시 전송
            if (prefixTeamChat && player.isOp() && textToSend.startsWith("@")) {
                int spaceIdx = textToSend.indexOf(' ');
                if (spaceIdx > 1 && spaceIdx < textToSend.length() - 1) {
                    String targetTeamName = textToSend.substring(1, spaceIdx).trim();
                    String targetMsg = textToSend.substring(spaceIdx + 1).trim();
                    event.setCancelled(true);
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        TeamData targetTeam = manager.getTeamByName(targetTeamName);
                        if (targetTeam == null) {
                            player.sendMessage(manager.prefix().append(Component.text("'" + targetTeamName + "' 팀을 찾을 수 없습니다.", NamedTextColor.RED)));
                            return;
                        }
                        manager.sendTeamChatToTeam(player, targetTeam, targetMsg);
                    });
                    return;
                }
            }

            boolean hasChatDestination = manager.hasTeam(player.getUniqueId()) || manager.getOpChatTargetTeam(player) != null;
            if (hasChatDestination) {
                if (!textToSend.isEmpty()) {
                    event.setCancelled(true);
                    Bukkit.getScheduler().runTask(plugin, () -> manager.sendTeamChatMessage(player, textToSend));
                    return;
                }
            } else if (modeTeamChat) {
                manager.toggleTeamChat(player.getUniqueId());
            }
        }

        // 일반 채팅에서도 소속 팀명([팀이름])을 팀 색깔로 표시 (중복 방지)
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team != null) {
            String bracketTag = "[" + team.getName() + "]";
            Component teamPrefix = Component.text(bracketTag + " ", team.getColor().getColor());
            ChatRenderer originalRenderer = event.renderer();
            event.renderer((source, sourceDisplayName, message, viewer) -> {
                Component rendered = originalRenderer.render(source, sourceDisplayName, message, viewer);
                String plainRendered = PlainTextComponentSerializer.plainText().serialize(rendered);
                if (plainRendered.startsWith(bracketTag)) {
                    return rendered;
                }
                return teamPrefix.append(rendered);
            });
        }
    }

    // --- 적 플레이어 머리 설치/파괴 시 정보(이름/설명/PDC/스킨) 영구 보존 ---

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        ItemStack handItem = event.getItemInHand();
        if (plugin.getHeadManager().isEnemyHead(handItem)) {
            plugin.getHeadManager().copyItemToPlacedSkull(handItem, event.getBlockPlaced().getState());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockDropItem(BlockDropItemEvent event) {
        if (!plugin.getHeadManager().isEnemySkullBlock(event.getBlockState())) return;
        ItemStack rebuilt = plugin.getHeadManager().rebuildFromSkullBlock(event.getBlockState());
        if (rebuilt == null) return;

        for (Item itemEntity : event.getItems()) {
            if (itemEntity.getItemStack().getType() == Material.PLAYER_HEAD) {
                itemEntity.setItemStack(rebuilt.clone());
            }
        }
    }

    /**
     * 벽에 붙은 적 머리의 지지 블록이 부서져 떨어질 때도 정보 영구 보존
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockDestroy(BlockDestroyEvent event) {
        if (!event.willDrop()) return;
        if (!plugin.getHeadManager().isEnemySkullBlock(event.getBlock().getState())) return;
        ItemStack rebuilt = plugin.getHeadManager().rebuildFromSkullBlock(event.getBlock().getState());
        if (rebuilt == null) return;
        event.setWillDrop(false);
        event.getBlock().getWorld().dropItemNaturally(event.getBlock().getLocation().add(0.5, 0.5, 0.5), rebuilt);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBlockBreakBlock(BlockBreakBlockEvent event) {
        if (!plugin.getHeadManager().isEnemySkullBlock(event.getBlock().getState())) return;
        ItemStack rebuilt = plugin.getHeadManager().rebuildFromSkullBlock(event.getBlock().getState());
        if (rebuilt == null) return;

        List<ItemStack> drops = event.getDrops();
        for (int i = 0; i < drops.size(); i++) {
            if (drops.get(i).getType() == Material.PLAYER_HEAD) {
                drops.set(i, rebuilt.clone());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        preserveExplodedEnemyHeads(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        preserveExplodedEnemyHeads(event.blockList());
    }

    private void preserveExplodedEnemyHeads(List<Block> blocks) {
        Iterator<Block> it = blocks.iterator();
        while (it.hasNext()) {
            Block block = it.next();
            if (plugin.getHeadManager().isEnemySkullBlock(block.getState())) {
                ItemStack rebuilt = plugin.getHeadManager().rebuildFromSkullBlock(block.getState());
                it.remove();
                block.setType(Material.AIR);
                if (rebuilt != null) {
                    block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), rebuilt);
                }
            }
        }
    }

    /**
     * 팀 나침반을 손에 들고 F키 누르면 추적 대상 순환 전환
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        if (compassManager.isTeamCompass(event.getMainHandItem())
                || compassManager.isTeamCompass(event.getOffHandItem())) {
            event.setCancelled(true);
            compassManager.cycleTarget(event.getPlayer());
        }
    }

    /**
     * 1) 적 플레이어 머리 들고 허공에 Shift + 우클릭 -> 머리 1개 소비 & 20초 만회 나침반 + 임시 ESP 활성화
     * 2) 팀 나침반 / 만회 나침반 타용도 블록 차단 및 팀 나침반 우클릭/Shift+우클릭 조작
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        ItemStack item = event.getItem();
        if (item == null) return;

        Action action = event.getAction();
        Player player = event.getPlayer();

        // [1] 적 플레이어 머리 + 허공 + 웅크리기(Shift) 우클릭 -> 만회 나침반 발동
        if (action == Action.RIGHT_CLICK_AIR && player.isSneaking() && plugin.getHeadManager().isEnemyHead(item)) {
            if (event.getHand() == EquipmentSlot.OFF_HAND
                    && plugin.getHeadManager().isEnemyHead(player.getInventory().getItemInMainHand())) {
                return;
            }
            long now = System.currentTimeMillis();
            long last = rightClickCooldowns.getOrDefault(player.getUniqueId(), 0L);
            if (now - last < 300L) {
                event.setCancelled(true);
                return;
            }
            rightClickCooldowns.put(player.getUniqueId(), now);

            event.setCancelled(true);
            compassManager.activateRecoveryCompass(player, item, event.getHand() != null ? event.getHand() : EquipmentSlot.HAND);
            return;
        }

        // [2] 보호 나침반(팀 나침반 / 만회 나침반) 상호작용 제어
        if (!compassManager.isProtectedCompass(item)) return;
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        Block block = event.getClickedBlock();
        if (block != null) {
            Material type = block.getType();
            if (type == Material.LODESTONE || type == Material.DECORATED_POT
                    || type == Material.CHISELED_BOOKSHELF || type.name().endsWith("SHELF")) {
                event.setCancelled(true);
                player.sendActionBar(Component.text("이 나침반은 다른 용도로 사용할 수 없습니다!", NamedTextColor.RED));
                return;
            }
        }

        // 만회 나침반은 우클릭 시 팀 메뉴를 열지 않고 추적 전용으로만 동작
        if (compassManager.isRecoveryCompass(item)) {
            return;
        }

        if (event.getHand() == EquipmentSlot.OFF_HAND
                && compassManager.isTeamCompass(player.getInventory().getItemInMainHand())) {
            return;
        }

        if (!player.isSneaking() && action == Action.RIGHT_CLICK_BLOCK && block != null && block.getType().isInteractable()) {
            return;
        }

        long now = System.currentTimeMillis();
        long last = rightClickCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now - last < 250L) {
            event.setCancelled(true);
            return;
        }
        rightClickCooldowns.put(player.getUniqueId(), now);

        event.setCancelled(true);

        if (player.isSneaking()) {
            compassManager.triggerSosPing(player);
        } else {
            plugin.getDialogUI().openCompassTargetDialog(player);
        }
    }

    /**
     * 팀 나침반 / 만회 나침반 버리기(Q) 시 바닥에 떨어지지 않고 즉시 소멸
     * - 만회 나침반을 버리면 즉시 추적 및 임시 ESP도 함께 종료됨!
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrop(PlayerDropItemEvent event) {
        ItemStack dropped = event.getItemDrop().getItemStack();
        if (compassManager.isRecoveryCompass(dropped)) {
            event.getItemDrop().remove();
            compassManager.endRecoverySession(
                    event.getPlayer().getUniqueId(),
                    "만회 나침반을 버려 즉시 소멸되었으며 추적 및 임시 ESP가 종료되었습니다.",
                    true
            );
            return;
        }
        if (compassManager.isTeamCompass(dropped)) {
            event.getItemDrop().remove();
            event.getPlayer().sendMessage(manager.prefix()
                    .append(Component.text("팀 나침반이 소멸되었습니다. 필요할 때 /team compass로 다시 소환하세요.", NamedTextColor.YELLOW)));
        }
    }

    /**
     * 사망 시:
     * 1) 팀 나침반 및 만회 나침반 드롭 방지 (만회 나침반 추적 중이었으면 즉시 종료 + ESP 해제)
     * 2) 3분간 사망 위치 임시 추적 기록 및 팀원 알림
     * 3) 적 팀원 처치 시 정보 영구 보존 적 머리 드롭 (keepInventory 켜져 있어도 드롭)
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        event.getDrops().removeIf(compassManager::isProtectedCompass);

        // 사망한 플레이어가 만회 나침반 추적 중이었다면 즉시 정리 (ESP 잔류 방지)
        if (compassManager.hasActiveRecoverySession(victim.getUniqueId()) || compassManager.hasRecoveryCompass(victim)) {
            compassManager.endRecoverySession(
                    victim.getUniqueId(),
                    "사망하여 만회 나침반 추적과 임시 ESP가 종료되었습니다.",
                    false
            );
        }

        if (plugin.getCombatManager() != null) {
            plugin.getCombatManager().clearCombat(victim, false);
        }
        compassManager.recordDeath(victim);

        Player killer = resolveDeathKiller(event, victim);
        lastPvpAttackers.remove(victim.getUniqueId());

        if (!manager.isEnemyHeadDropEnabled()) return;
        if (killer == null || killer.getUniqueId().equals(victim.getUniqueId())) return;

        // 같은 팀이 아닌 모든 PvP 처치(적 팀원 + 무소속 플레이어 포함)에서 머리 드롭!
        if (!manager.areSameTeam(killer.getUniqueId(), victim.getUniqueId())) {
            TeamData victimTeam = manager.getPlayerTeam(victim.getUniqueId());
            TeamData killerTeam = manager.getPlayerTeam(killer.getUniqueId());
            String vTeamLabel = victimTeam != null ? "[" + victimTeam.getName() + "] " : "[무소속] ";
            NamedTextColor vColor = victimTeam != null ? victimTeam.getColor().getColor() : NamedTextColor.GRAY;

            // 머리 사용 직후 또는 최근 머리 드롭 후 2분(기본 120초) 동안은 머리 미드롭
            long headCdRem = plugin.getHeadManager().getHeadDropCooldownRemainingSeconds(victim.getUniqueId());
            if (headCdRem > 0L) {
                killer.sendMessage(manager.prefix()
                        .append(Component.text("⏳ [머리 드롭 보호] ", NamedTextColor.YELLOW))
                        .append(Component.text(vTeamLabel + victim.getName(), vColor))
                        .append(Component.text("님은 머리 드롭 쿨타임 중이라 머리가 떨어지지 않았습니다! (" + headCdRem + "초 남음)", NamedTextColor.GRAY)));
                return;
            }

            ItemStack head = plugin.getHeadManager().createEnemyHead(victim, victimTeam, killer, killerTeam);
            if (event.getKeepInventory()) {
                victim.getWorld().dropItemNaturally(victim.getLocation(), head);
            } else {
                event.getDrops().add(head);
            }

            // 머리가 드롭된 직후 2분간 중복 드롭 방지 쿨타임 적용
            plugin.getHeadManager().applyHeadDropCooldown(victim.getUniqueId());

            killer.sendMessage(manager.prefix()
                    .append(Component.text("💀 적 플레이어 ", NamedTextColor.GOLD))
                    .append(Component.text(vTeamLabel + victim.getName(), vColor))
                    .append(Component.text("님을 처치하여 머리를 떨어뜨렸습니다!", NamedTextColor.YELLOW)));
            killer.playSound(killer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.2f);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPickup(EntityPickupItemEvent event) {
        if (compassManager.isProtectedCompass(event.getItem().getItemStack())) {
            event.setCancelled(true);
            event.getItem().remove();
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();
        ItemStack hotbar = (event.getClick() == ClickType.NUMBER_KEY && event.getHotbarButton() >= 0)
                ? player.getInventory().getItem(event.getHotbarButton())
                : null;
        ItemStack offhand = (event.getClick() == ClickType.SWAP_OFFHAND)
                ? player.getInventory().getItemInOffHand()
                : null;

        boolean involvesCompass = compassManager.isProtectedCompass(current)
                || compassManager.isProtectedCompass(cursor)
                || compassManager.isProtectedCompass(hotbar)
                || compassManager.isProtectedCompass(offhand);

        if (!involvesCompass) return;

        if ((current != null && isBundle(current.getType())) || (cursor != null && isBundle(cursor.getType()))) {
            event.setCancelled(true);
            return;
        }

        Inventory top = event.getView().getTopInventory();
        InventoryType topType = top.getType();

        if (topType != InventoryType.CRAFTING && topType != InventoryType.PLAYER && topType != InventoryType.CREATIVE) {
            event.setCancelled(true);
            player.sendActionBar(Component.text("팀/만회 나침반은 상자나 다른 공간에 넣을 수 없습니다!", NamedTextColor.RED));
            return;
        }

        if (topType == InventoryType.CRAFTING && event.getRawSlot() >= 0 && event.getRawSlot() <= 4) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!compassManager.isProtectedCompass(event.getOldCursor())) return;

        Inventory top = event.getView().getTopInventory();
        InventoryType topType = top.getType();

        if (topType != InventoryType.CRAFTING && topType != InventoryType.PLAYER && topType != InventoryType.CREATIVE) {
            event.setCancelled(true);
            return;
        }

        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot < top.getSize()) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onHopperMove(InventoryMoveItemEvent event) {
        if (compassManager.isProtectedCompass(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCraft(PrepareItemCraftEvent event) {
        for (ItemStack item : event.getInventory().getMatrix()) {
            if (compassManager.isProtectedCompass(item)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAnvil(PrepareAnvilEvent event) {
        for (ItemStack item : event.getInventory().getContents()) {
            if (compassManager.isProtectedCompass(item)) {
                event.setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onGrindstone(PrepareGrindstoneEvent event) {
        for (ItemStack item : event.getInventory().getContents()) {
            if (compassManager.isProtectedCompass(item)) {
                event.setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSmithing(PrepareSmithingEvent event) {
        for (ItemStack item : event.getInventory().getContents()) {
            if (compassManager.isProtectedCompass(item)) {
                event.setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player p = event.getPlayer();
        boolean holdingCompass = compassManager.isProtectedCompass(p.getInventory().getItemInMainHand())
                || compassManager.isProtectedCompass(p.getInventory().getItemInOffHand());
        if (!holdingCompass) return;

        Entity target = event.getRightClicked();
        if (target instanceof ItemFrame || target instanceof ArmorStand || target instanceof Allay) {
            event.setCancelled(true);
            p.sendActionBar(Component.text("팀/만회 나침반은 거치하거나 줄 수 없습니다!", NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteractAtEntity(PlayerInteractAtEntityEvent event) {
        Player p = event.getPlayer();
        boolean holdingCompass = compassManager.isProtectedCompass(p.getInventory().getItemInMainHand())
                || compassManager.isProtectedCompass(p.getInventory().getItemInOffHand());
        if (!holdingCompass) return;

        if (event.getRightClicked() instanceof ArmorStand) {
            event.setCancelled(true);
        }
    }

    private boolean isBundle(Material mat) {
        return mat.name().endsWith("BUNDLE");
    }
}
