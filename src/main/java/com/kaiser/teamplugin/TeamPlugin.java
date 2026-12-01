package com.kaiser.teamplugin;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

public class TeamPlugin extends JavaPlugin {
    private HeadManager headManager;
    private TeamManager teamManager;
    private CompassManager compassManager;
    private TeamDialogUI dialogUI;
    private WorldControlManager worldControlManager;
    private AntiXrayManager antiXrayManager;
    private CombatManager combatManager;
    private EspManager espManager = new EspManager.Disabled();

    @Override
    public void onEnable() {
        this.headManager = new HeadManager(this);
        this.compassManager = new CompassManager(this);
        this.teamManager = new TeamManager(this);
        this.worldControlManager = new WorldControlManager(this);
        this.antiXrayManager = new AntiXrayManager(this);
        this.combatManager = new CombatManager(this);

        if (Bukkit.getPluginManager().isPluginEnabled("packetevents")
                || Bukkit.getPluginManager().isPluginEnabled("PacketEvents")) {
            this.espManager = new PacketEventsEspManager(this, teamManager);
            getLogger().info("PacketEvents 감지됨 -> 아군 전용 ESP, 만회 나침반 임시 ESP 및 OP 전체 팀 관전 ESP가 활성화되었습니다!");
        } else {
            this.espManager = new EspManager.Disabled();
            getLogger().warning("========================================================");
            getLogger().warning("PacketEvents 플러그인이 설치되어 있지 않습니다!");
            getLogger().warning("상대 팀 노출 방지를 위해 ESP 기능이 비활성화되었습니다.");
            getLogger().warning("Modrinth/Hangar에서 PacketEvents(Spigot/Paper)를 받아");
            getLogger().warning("서버 plugins 폴더에 넣은 뒤 재시작해주세요.");
            getLogger().warning("========================================================");
        }

        this.dialogUI = new TeamDialogUI(this, teamManager);

        TeamCommand cmd = new TeamCommand(this, teamManager, dialogUI);
        if (getCommand("team") != null) {
            getCommand("team").setExecutor(cmd);
            getCommand("team").setTabCompleter(cmd);
        }
        if (getCommand("tc") != null) {
            getCommand("tc").setExecutor(cmd);
            getCommand("tc").setTabCompleter(cmd);
        }

        getServer().getPluginManager().registerEvents(new TeamListener(this, teamManager, compassManager), this);

        Bukkit.getScheduler().runTaskTimer(this, () -> {
            compassManager.tickAllPlayers();
            combatManager.tickCombat();
        }, 10L, 5L);
        Bukkit.getScheduler().runTaskTimer(this, () -> antiXrayManager.auditOnlinePlayers(), 100L, 100L);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            worldControlManager.applyWorldBorder(0);
            espManager.refreshAll();
        }, 2L);

        getLogger().info("TeamPlugin v2.2.0 (2m Head Drop Protection + 30s PvP Anti-Combat-Log) 활성화 완료!");
    }

    @Override
    public void onDisable() {
        if (combatManager != null) {
            combatManager.shutdown();
        }
        if (compassManager != null) {
            compassManager.shutdownAllRecoverySessions();
        }
        if (espManager != null) {
            espManager.shutdown();
        }
        if (teamManager != null) {
            teamManager.saveTeams();
        }
        if (headManager != null) {
            headManager.saveSettings();
        }
        if (antiXrayManager != null) {
            antiXrayManager.shutdown();
        }
        if (worldControlManager != null) {
            worldControlManager.save();
        }
        getLogger().info("TeamPlugin 비활성화 완료!");
    }

    public HeadManager getHeadManager() {
        return headManager;
    }

    public TeamManager getTeamManager() {
        return teamManager;
    }

    public CompassManager getCompassManager() {
        return compassManager;
    }

    public TeamDialogUI getDialogUI() {
        return dialogUI;
    }

    public EspManager getEspManager() {
        return espManager;
    }

    public WorldControlManager getWorldControlManager() {
        return worldControlManager;
    }

    public AntiXrayManager getAntiXrayManager() {
        return antiXrayManager;
    }

    public CombatManager getCombatManager() {
        return combatManager;
    }
}
