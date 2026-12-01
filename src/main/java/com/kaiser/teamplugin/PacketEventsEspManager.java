package com.kaiser.teamplugin;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class PacketEventsEspManager extends PacketListenerAbstract implements EspManager {
    private static final byte GLOWING_FLAG = 0x40;

    private final TeamPlugin plugin;
    private final TeamManager teamManager;
    private final Map<Integer, UUID> entityIdToUuid = new ConcurrentHashMap<>();
    private final PacketListenerCommon registeredListener;

    public PacketEventsEspManager(TeamPlugin plugin, TeamManager teamManager) {
        super(PacketListenerPriority.NORMAL);
        this.plugin = plugin;
        this.teamManager = teamManager;

        for (Player p : Bukkit.getOnlinePlayers()) {
            entityIdToUuid.put(p.getEntityId(), p.getUniqueId());
        }
        this.registeredListener = PacketEvents.getAPI().getEventManager().registerListener(this);
    }

    @Override
    public boolean isActive() {
        return true;
    }

    @Override
    public void registerPlayer(Player player) {
        entityIdToUuid.put(player.getEntityId(), player.getUniqueId());
    }

    @Override
    public void unregisterPlayer(Player player) {
        entityIdToUuid.remove(player.getEntityId());
    }

    private boolean shouldViewerSeeGlow(Player viewer, UUID targetUuid) {
        UUID viewerUuid = viewer.getUniqueId();
        if (viewerUuid.equals(targetUuid)) return false;

        if (viewer.isOp() && teamManager.isOpSpectatorFlag(viewerUuid)) {
            return teamManager.hasTeam(targetUuid);
        }

        // 만회 나침반 20초 임시 ESP (추적자 본인 화면에만 대상 플레이어 표시)
        if (plugin.getCompassManager() != null
                && plugin.getCompassManager().isRecoveryEspActive(viewerUuid, targetUuid)) {
            return true;
        }

        return teamManager.areSameTeam(viewerUuid, targetUuid)
                && teamManager.isEspEnabled(viewerUuid);
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.getPacketType() != PacketType.Play.Server.ENTITY_METADATA) return;

        Object playerObj = event.getPlayer();
        if (!(playerObj instanceof Player viewer)) return;

        WrapperPlayServerEntityMetadata wrapper = new WrapperPlayServerEntityMetadata(event);
        UUID targetUuid = entityIdToUuid.get(wrapper.getEntityId());
        if (targetUuid == null) return;
        if (viewer.getUniqueId().equals(targetUuid)) return;

        boolean shouldGlow = shouldViewerSeeGlow(viewer, targetUuid);

        List<EntityData> original = wrapper.getEntityMetadata();
        if (original == null || original.isEmpty()) return;

        List<EntityData> updated = null;
        for (int i = 0; i < original.size(); i++) {
            EntityData data = original.get(i);
            if (data.getIndex() == 0 && data.getValue() instanceof Byte flags) {
                byte newFlags = shouldGlow
                        ? (byte) (flags | GLOWING_FLAG)
                        : (byte) (flags & ~GLOWING_FLAG);

                if (newFlags != flags) {
                    updated = new ArrayList<>(original);
                    updated.set(i, new EntityData(0, EntityDataTypes.BYTE, newFlags));
                }
                break;
            }
        }

        if (updated != null) {
            wrapper.setEntityMetadata(updated);
            event.markForReEncode(true);
        }
    }

    @Override
    public void updateGlow(Player viewer, Player target) {
        if (viewer == null || target == null) return;
        if (!viewer.isOnline() || !target.isOnline()) return;
        if (viewer.getUniqueId().equals(target.getUniqueId())) return;
        if (!viewer.getWorld().equals(target.getWorld())) return;
        if (!viewer.canSee(target)) return;

        boolean shouldGlow = shouldViewerSeeGlow(viewer, target.getUniqueId());
        byte flags = computeEntityFlags(target, shouldGlow);

        List<EntityData> dataList = new ArrayList<>(1);
        dataList.add(new EntityData(0, EntityDataTypes.BYTE, flags));

        WrapperPlayServerEntityMetadata packet = new WrapperPlayServerEntityMetadata(target.getEntityId(), dataList);
        PacketEvents.getAPI().getPlayerManager().sendPacketSilently(viewer, packet);
    }

    private byte computeEntityFlags(Player target, boolean shouldGlow) {
        byte flags = 0;
        if (target.getFireTicks() > 0) flags |= 0x01;
        if (target.isSneaking()) flags |= 0x02;
        if (target.isSprinting()) flags |= 0x08;
        if (target.isSwimming()) flags |= 0x10;
        if (target.isInvisible()) flags |= 0x20;
        if (shouldGlow) flags |= GLOWING_FLAG;
        if (target.isGliding()) flags |= (byte) 0x80;
        return flags;
    }

    @Override
    public void refreshViewer(Player viewer) {
        if (viewer == null || !viewer.isOnline()) return;
        for (Player target : Bukkit.getOnlinePlayers()) {
            if (!viewer.getUniqueId().equals(target.getUniqueId())) {
                updateGlow(viewer, target);
            }
        }
    }

    @Override
    public void refreshForPlayer(Player player) {
        if (player == null || !player.isOnline()) return;
        registerPlayer(player);
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!player.getUniqueId().equals(other.getUniqueId())) {
                updateGlow(player, other);
                updateGlow(other, player);
            }
        }
    }

    @Override
    public void refreshAll() {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            registerPlayer(viewer);
            for (Player target : Bukkit.getOnlinePlayers()) {
                if (!viewer.getUniqueId().equals(target.getUniqueId())) {
                    updateGlow(viewer, target);
                }
            }
        }
    }

    @Override
    public void shutdown() {
        if (registeredListener != null) {
            PacketEvents.getAPI().getEventManager().unregisterListener(registeredListener);
        }
        entityIdToUuid.clear();
    }
}
