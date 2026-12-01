package com.kaiser.teamplugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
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
import java.util.concurrent.ThreadLocalRandom;

public class WorldControlManager {
    public static final double DEFAULT_BORDER_SIZE = 10000.0;
    public static final double MIN_BORDER_SIZE = 100.0;
    public static final double MAX_BORDER_SIZE = 59999968.0;

    public static final int DEFAULT_SPREAD_RADIUS = 4500;
    public static final int DEFAULT_MIN_PLAYER_DISTANCE = 1500;
    public static final int MIN_SPREAD_RADIUS = 20;

    private final TeamPlugin plugin;
    private File configFile;
    private FileConfiguration config;

    // 월드보더 설정 (기본 10000 x 10000, 중심 0, 0 — 오버월드/네더/엔드 전 차원 적용)
    private volatile double borderSize = DEFAULT_BORDER_SIZE;
    private volatile double borderCenterX = 0.0;
    private volatile double borderCenterZ = 0.0;
    // true: 네더 1:8 축척 연동 (예: 오버월드 10000 -> 네더 1250), false: 모든 차원 1:1 동일 크기
    private volatile boolean netherScale8 = false;

    // 스폰 분포도 설정 (OP만 변경 가능)
    private volatile boolean autoSpreadEnabled = true;
    private volatile int spreadRadius = DEFAULT_SPREAD_RADIUS;
    private volatile int minPlayerDistance = DEFAULT_MIN_PLAYER_DISTANCE;

    // 플레이어별 원거리 스폰 좌표 캐시 (재접속 / 침대 없는 리스폰용)
    private final Map<UUID, Location> assignedSpawns = new ConcurrentHashMap<>();
    private final Set<UUID> spreadingInProgress = ConcurrentHashMap.newKeySet();
    private volatile boolean bulkSpreadRunning = false;

    public WorldControlManager(TeamPlugin plugin) {
        this.plugin = plugin;
        load();
        applyWorldBorder(0);
    }

    public World getMainWorld() {
        for (World w : Bukkit.getWorlds()) {
            if (w.getEnvironment() == World.Environment.NORMAL) {
                return w;
            }
        }
        return Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().getFirst();
    }

    public World getWorldByEnvironment(World.Environment env) {
        for (World w : Bukkit.getWorlds()) {
            if (w.getEnvironment() == env) {
                return w;
            }
        }
        return null;
    }

    public void load() {
        configFile = new File(plugin.getDataFolder(), "world_settings.yml");
        if (!configFile.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                configFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().warning("world_settings.yml 생성 실패: " + e.getMessage());
            }
        }
        config = YamlConfiguration.loadConfiguration(configFile);

        this.borderSize = clampDouble(config.getDouble("world-border.size", DEFAULT_BORDER_SIZE), MIN_BORDER_SIZE, MAX_BORDER_SIZE);
        this.borderCenterX = config.getDouble("world-border.center-x", 0.0);
        this.borderCenterZ = config.getDouble("world-border.center-z", 0.0);
        this.netherScale8 = config.getBoolean("world-border.nether-scale-8", false);

        this.autoSpreadEnabled = config.getBoolean("spawn-spread.auto-enabled", true);
        int maxSafeRadius = getMaxSafeSpreadRadius(this.borderSize);
        int loadedRadius = config.getInt("spawn-spread.radius", DEFAULT_SPREAD_RADIUS);
        this.spreadRadius = Math.max(MIN_SPREAD_RADIUS, Math.min(loadedRadius, maxSafeRadius));
        this.minPlayerDistance = Math.max(50, config.getInt("spawn-spread.min-distance", DEFAULT_MIN_PLAYER_DISTANCE));

        assignedSpawns.clear();
        ConfigurationSection spawnsSec = config.getConfigurationSection("assigned-spawns");
        if (spawnsSec != null) {
            for (String uuidStr : spawnsSec.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(uuidStr);
                    String worldName = spawnsSec.getString(uuidStr + ".world");
                    World w = worldName != null ? Bukkit.getWorld(worldName) : getMainWorld();
                    if (w == null) continue;
                    double x = spawnsSec.getDouble(uuidStr + ".x");
                    double y = spawnsSec.getDouble(uuidStr + ".y");
                    double z = spawnsSec.getDouble(uuidStr + ".z");
                    assignedSpawns.put(uuid, new Location(w, x, y, z));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        save();
    }

    public void save() {
        if (config == null || configFile == null) return;

        config.set("world-border.size", borderSize);
        config.set("world-border.center-x", borderCenterX);
        config.set("world-border.center-z", borderCenterZ);
        config.set("world-border.nether-scale-8", netherScale8);

        config.set("spawn-spread.auto-enabled", autoSpreadEnabled);
        config.set("spawn-spread.radius", spreadRadius);
        config.set("spawn-spread.min-distance", minPlayerDistance);

        config.set("assigned-spawns", null);
        for (Map.Entry<UUID, Location> entry : assignedSpawns.entrySet()) {
            Location loc = entry.getValue();
            if (loc == null || loc.getWorld() == null) continue;
            String p = "assigned-spawns." + entry.getKey();
            config.set(p + ".world", loc.getWorld().getName());
            config.set(p + ".x", loc.getX());
            config.set(p + ".y", loc.getY());
            config.set(p + ".z", loc.getZ());
        }

        try {
            config.save(configFile);
        } catch (IOException e) {
            plugin.getLogger().warning("world_settings.yml 저장 실패: " + e.getMessage());
        }
    }

    // --- 전 차원 월드보더 제어 (오버월드 / 네더 / 엔드 / 커스텀 월드) ---

    public double getTargetSizeForWorld(World world) {
        if (world != null && world.getEnvironment() == World.Environment.NETHER && netherScale8) {
            return Math.max(16.0, borderSize / 8.0);
        }
        return borderSize;
    }

    public double getTargetCenterXForWorld(World world) {
        if (world == null) return borderCenterX;
        if (world.getEnvironment() == World.Environment.THE_END) {
            // 엔드는 드래곤 섬(0, 0)과 흑요석 스폰 플랫폼(100, 49, 0)이 잘리지 않도록 항상 중심 0, 0 유지
            return 0.0;
        }
        if (world.getEnvironment() == World.Environment.NETHER && netherScale8) {
            return borderCenterX / 8.0;
        }
        return borderCenterX;
    }

    public double getTargetCenterZForWorld(World world) {
        if (world == null) return borderCenterZ;
        if (world.getEnvironment() == World.Environment.THE_END) {
            return 0.0;
        }
        if (world.getEnvironment() == World.Environment.NETHER && netherScale8) {
            return borderCenterZ / 8.0;
        }
        return borderCenterZ;
    }

    public void applyWorldBorderToWorld(World world, long durationSeconds) {
        if (world == null) return;
        WorldBorder border = world.getWorldBorder();
        border.setCenter(getTargetCenterXForWorld(world), getTargetCenterZForWorld(world));
        double targetSize = getTargetSizeForWorld(world);
        if (durationSeconds > 0) {
            border.setSize(targetSize, durationSeconds);
        } else {
            border.setSize(targetSize);
        }
    }

    /**
     * 서버에 로드된 모든 차원(오버월드, 네더, 엔드 포함)에 월드보더 일괄 적용
     */
    public void applyWorldBorder(long durationSeconds) {
        for (World world : Bukkit.getWorlds()) {
            applyWorldBorderToWorld(world, durationSeconds);
        }
    }

    public void setWorldBorderSize(double newSize, long durationSeconds) {
        this.borderSize = clampDouble(newSize, MIN_BORDER_SIZE, MAX_BORDER_SIZE);
        int maxSafeRadius = getMaxSafeSpreadRadius(this.borderSize);
        if (this.spreadRadius > maxSafeRadius) {
            this.spreadRadius = maxSafeRadius;
        }
        applyWorldBorder(durationSeconds);
        save();
    }

    /**
     * 중심 좌표만 변경 (진행 중인 월드보더 축소 타이머를 끊지 않음)
     */
    public void setWorldBorderCenter(double x, double z) {
        this.borderCenterX = Math.floor(x) + 0.5;
        this.borderCenterZ = Math.floor(z) + 0.5;
        for (World world : Bukkit.getWorlds()) {
            world.getWorldBorder().setCenter(getTargetCenterXForWorld(world), getTargetCenterZForWorld(world));
        }
        save();
    }

    /**
     * 플레이어 현재 위치 기준으로 월드보더 중심 변경:
     * - 엔드: 드래곤 섬(0,0) 보호를 위해 중심 이동 차단 (false 반환)
     * - 네더 + 1:8 축척 ON: 오버월드 기준 좌표(*8)로 자동 환산해 네더 중심이 정확히 플레이어 위치에 맞도록 보정
     */
    public boolean setWorldBorderCenterFromPlayer(Player player) {
        if (player == null) return false;
        World.Environment env = player.getWorld().getEnvironment();
        if (env == World.Environment.THE_END) {
            return false;
        }
        double x = player.getLocation().getX();
        double z = player.getLocation().getZ();
        if (env == World.Environment.NETHER && netherScale8) {
            x *= 8.0;
            z *= 8.0;
        }
        setWorldBorderCenter(x, z);
        return true;
    }

    public boolean isNetherScale8() {
        return netherScale8;
    }

    public boolean toggleNetherScale8() {
        this.netherScale8 = !this.netherScale8;
        World nether = getWorldByEnvironment(World.Environment.NETHER);
        if (nether != null) {
            applyWorldBorderToWorld(nether, 0);
        } else {
            applyWorldBorder(0);
        }
        save();
        return this.netherScale8;
    }

    public void resetWorldBorderDefault() {
        this.borderSize = DEFAULT_BORDER_SIZE;
        this.borderCenterX = 0.0;
        this.borderCenterZ = 0.0;
        this.netherScale8 = false;
        this.spreadRadius = DEFAULT_SPREAD_RADIUS;
        this.minPlayerDistance = DEFAULT_MIN_PLAYER_DISTANCE;
        applyWorldBorder(0);
        save();
    }

    public double getBorderSize() {
        return borderSize;
    }

    public double getNetherBorderSize() {
        return netherScale8 ? Math.max(16.0, borderSize / 8.0) : borderSize;
    }

    public double getLiveBorderSize() {
        World w = getMainWorld();
        return w != null ? w.getWorldBorder().getSize() : borderSize;
    }

    public double getLiveBorderSize(World.Environment env) {
        World w = getWorldByEnvironment(env);
        if (w != null) return w.getWorldBorder().getSize();
        return env == World.Environment.NETHER ? getNetherBorderSize() : borderSize;
    }

    public double getBorderCenterX() {
        return borderCenterX;
    }

    public double getBorderCenterZ() {
        return borderCenterZ;
    }

    // --- 스폰 분포도 설정 (OP 전용) ---

    public int getMaxSafeSpreadRadius(double currentBorderSize) {
        return Math.max(MIN_SPREAD_RADIUS, (int) Math.floor(currentBorderSize / 2.0) - 24);
    }

    public boolean isAutoSpreadEnabled() {
        return autoSpreadEnabled;
    }

    public boolean toggleAutoSpread() {
        this.autoSpreadEnabled = !this.autoSpreadEnabled;
        save();
        return this.autoSpreadEnabled;
    }

    public int getSpreadRadius() {
        return spreadRadius;
    }

    public int getEffectiveSpreadRadius() {
        int maxBorderRadius = getMaxSafeSpreadRadius(getLiveBorderSize());
        return Math.max(MIN_SPREAD_RADIUS, Math.min(spreadRadius, maxBorderRadius));
    }

    public int getMinPlayerDistance() {
        return minPlayerDistance;
    }

    public void setSpreadSettings(int newRadius, int newMinDistance) {
        int maxBorderRadius = getMaxSafeSpreadRadius(borderSize);
        this.spreadRadius = Math.max(MIN_SPREAD_RADIUS, Math.min(newRadius, maxBorderRadius));
        this.minPlayerDistance = Math.max(50, Math.min(newMinDistance, this.spreadRadius * 2));
        save();
    }

    public Location getAssignedSpawn(UUID uuid) {
        Location loc = assignedSpawns.get(uuid);
        if (loc == null || loc.getWorld() == null) return null;
        if (!isInsideCurrentBorder(loc)) {
            assignedSpawns.remove(uuid);
            return null;
        }
        return loc.clone();
    }

    private boolean isInsideCurrentBorder(Location loc) {
        double half = Math.max(16.0, (getLiveBorderSize() / 2.0) - 16.0);
        return Math.abs(loc.getX() - borderCenterX) <= half
                && Math.abs(loc.getZ() - borderCenterZ) <= half;
    }

    public boolean isBulkSpreadRunning() {
        return bulkSpreadRunning;
    }

    // --- 원거리 개인 스폰 배정 & 전체 분산 ---

    public void spreadSinglePlayer(Player player, boolean notify) {
        if (player == null || !player.isOnline()) return;
        if (!spreadingInProgress.add(player.getUniqueId())) return;

        World world = getMainWorld();
        if (world == null) {
            spreadingInProgress.remove(player.getUniqueId());
            return;
        }

        List<double[]> existingPoints = collectExistingPoints(player.getUniqueId());
        List<int[]> candidates = generateFarCandidates(existingPoints, 30);

        findSafeLocationAsync(world, candidates, 0, safeLoc -> {
            spreadingInProgress.remove(player.getUniqueId());
            if (!player.isOnline()) return;

            Location finalLoc = safeLoc != null ? safeLoc : world.getSpawnLocation();
            assignedSpawns.put(player.getUniqueId(), finalLoc.clone());
            save();

            player.teleportAsync(finalLoc).thenAccept(success -> {
                if (!success || !player.isOnline()) return;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    applySpawnSafetyBuffs(player);
                    if (notify) {
                        player.sendMessage(plugin.getTeamManager().prefix()
                                .append(Component.text("🌍 원거리 안전 지대로 스폰되었습니다! ", NamedTextColor.GREEN))
                                .append(Component.text(String.format("(X:%d, Y:%d, Z:%d)",
                                        finalLoc.getBlockX(), finalLoc.getBlockY(), finalLoc.getBlockZ()), NamedTextColor.AQUA)));
                    }
                });
            }).exceptionally(ex -> {
                plugin.getLogger().warning("원거리 스폰 텔레포트 실패: " + ex.getMessage());
                return null;
            });
        });
    }

    public int spreadAllOnlinePlayers(Player executor) {
        if (bulkSpreadRunning) {
            return -1;
        }
        World world = getMainWorld();
        if (world == null) return 0;

        TeamManager tm = plugin.getTeamManager();
        List<Player> targets = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (tm.isOpSpectator(p)) continue;
            targets.add(p);
        }

        if (targets.isEmpty()) return 0;

        bulkSpreadRunning = true;
        Collections.shuffle(targets);
        assignedSpawns.clear();

        List<double[]> reservedPoints = Collections.synchronizedList(new ArrayList<>());

        Bukkit.broadcast(tm.prefix()
                .append(Component.text("🌍 관리자가 전체 플레이어 원거리 랜덤 분산을 시작합니다! ", NamedTextColor.GOLD))
                .append(Component.text("(분포 반경 ±" + getEffectiveSpreadRadius() + "m / 최소 거리 " + minPlayerDistance + "m)", NamedTextColor.GRAY)));

        spreadNextPlayerInQueue(world, targets, 0, reservedPoints, executor);
        return targets.size();
    }

    private void spreadNextPlayerInQueue(World world, List<Player> targets, int index,
                                         List<double[]> reservedPoints, Player executor) {
        if (index >= targets.size()) {
            bulkSpreadRunning = false;
            save();
            Bukkit.broadcast(plugin.getTeamManager().prefix()
                    .append(Component.text("✔ 총 " + targets.size() + "명의 플레이어가 원거리 안전 지대로 분산 완료되었습니다!", NamedTextColor.GREEN)));
            return;
        }

        Player target = targets.get(index);
        if (target == null || !target.isOnline()) {
            spreadNextPlayerInQueue(world, targets, index + 1, reservedPoints, executor);
            return;
        }

        List<int[]> candidates = generateFarCandidates(new ArrayList<>(reservedPoints), 30);
        findSafeLocationAsync(world, candidates, 0, safeLoc -> {
            Location finalLoc = safeLoc != null ? safeLoc : world.getSpawnLocation();
            reservedPoints.add(new double[]{finalLoc.getX(), finalLoc.getZ()});
            assignedSpawns.put(target.getUniqueId(), finalLoc.clone());

            if (target.isOnline()) {
                target.teleportAsync(finalLoc).whenComplete((success, ex) -> {
                    if (ex != null) {
                        plugin.getLogger().warning("일괄 분산 텔레포트 실패(" + target.getName() + "): " + ex.getMessage());
                    }
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (ex == null && Boolean.TRUE.equals(success) && target.isOnline()) {
                            applySpawnSafetyBuffs(target);
                            target.sendMessage(plugin.getTeamManager().prefix()
                                    .append(Component.text("🌍 원거리 안전 지대로 분산되었습니다! ", NamedTextColor.GREEN))
                                    .append(Component.text(String.format("(X:%d, Y:%d, Z:%d)",
                                            finalLoc.getBlockX(), finalLoc.getBlockY(), finalLoc.getBlockZ()), NamedTextColor.AQUA)));
                            target.playSound(target.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.1f);
                        }
                        Bukkit.getScheduler().runTaskLater(plugin,
                                () -> spreadNextPlayerInQueue(world, targets, index + 1, reservedPoints, executor), 2L);
                    });
                });
            } else {
                Bukkit.getScheduler().runTaskLater(plugin,
                        () -> spreadNextPlayerInQueue(world, targets, index + 1, reservedPoints, executor), 1L);
            }
        });
    }

    private void applySpawnSafetyBuffs(Player player) {
        player.setFallDistance(0f);
        player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 80, 4, false, false));
        player.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 60, 0, false, false));
    }

    private List<double[]> collectExistingPoints(UUID excludeUuid) {
        List<double[]> points = new ArrayList<>();
        World mainWorld = getMainWorld();

        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.getUniqueId().equals(excludeUuid)) continue;
            if (plugin.getTeamManager().isOpSpectator(online)) continue;
            if (mainWorld != null && online.getWorld().equals(mainWorld)) {
                Location loc = online.getLocation();
                points.add(new double[]{loc.getX(), loc.getZ()});
            }
        }
        for (Map.Entry<UUID, Location> entry : assignedSpawns.entrySet()) {
            if (entry.getKey().equals(excludeUuid)) continue;
            Location loc = entry.getValue();
            if (loc != null && (mainWorld == null || mainWorld.equals(loc.getWorld()))) {
                points.add(new double[]{loc.getX(), loc.getZ()});
            }
        }
        return points;
    }

    private List<int[]> generateFarCandidates(List<double[]> existingPoints, int maxCandidates) {
        int radius = getEffectiveSpreadRadius();
        ThreadLocalRandom rng = ThreadLocalRandom.current();

        record ScoredPoint(int x, int z, double minDistSq) {}
        List<ScoredPoint> pool = new ArrayList<>(180);

        for (int i = 0; i < 180; i++) {
            int x = (int) Math.round(borderCenterX + rng.nextInt(-radius, radius + 1));
            int z = (int) Math.round(borderCenterZ + rng.nextInt(-radius, radius + 1));

            double minDistSq;
            if (existingPoints.isEmpty()) {
                double dx = x - borderCenterX;
                double dz = z - borderCenterZ;
                minDistSq = dx * dx + dz * dz;
            } else {
                minDistSq = Double.MAX_VALUE;
                for (double[] pt : existingPoints) {
                    double dx = x - pt[0];
                    double dz = z - pt[1];
                    double dSq = dx * dx + dz * dz;
                    if (dSq < minDistSq) {
                        minDistSq = dSq;
                    }
                }
            }
            pool.add(new ScoredPoint(x, z, minDistSq));
        }

        pool.sort((a, b) -> Double.compare(b.minDistSq(), a.minDistSq()));

        double minReqSq = (double) minPlayerDistance * (double) minPlayerDistance;
        List<int[]> result = new ArrayList<>(maxCandidates);
        for (ScoredPoint sp : pool) {
            if (result.size() >= maxCandidates) break;
            if (!existingPoints.isEmpty() && sp.minDistSq() < minReqSq && result.size() >= 8) {
                break;
            }
            result.add(new int[]{sp.x(), sp.z()});
        }
        if (result.size() < maxCandidates) {
            for (ScoredPoint sp : pool) {
                if (result.size() >= maxCandidates) break;
                int[] pair = new int[]{sp.x(), sp.z()};
                boolean dup = false;
                for (int[] ex : result) {
                    if (ex[0] == pair[0] && ex[1] == pair[1]) {
                        dup = true;
                        break;
                    }
                }
                if (!dup) result.add(pair);
            }
        }
        return result;
    }

    private void findSafeLocationAsync(World world, List<int[]> candidates, int index,
                                       java.util.function.Consumer<Location> callback) {
        if (index >= candidates.size()) {
            if (!candidates.isEmpty()) {
                int[] fallback = candidates.getFirst();
                world.getChunkAtAsync(fallback[0] >> 4, fallback[1] >> 4).whenComplete((chunk, ex) ->
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (ex != null || chunk == null) {
                                callback.accept(null);
                                return;
                            }
                            int y = Math.max(world.getMinHeight() + 5, world.getHighestBlockYAt(fallback[0], fallback[1]) + 1);
                            callback.accept(new Location(world, fallback[0] + 0.5, y, fallback[1] + 0.5));
                        }));
            } else {
                callback.accept(null);
            }
            return;
        }

        int x = candidates.get(index)[0];
        int z = candidates.get(index)[1];

        world.getChunkAtAsync(x >> 4, z >> 4).whenComplete((chunk, ex) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (ex != null || chunk == null) {
                        findSafeLocationAsync(world, candidates, index + 1, callback);
                        return;
                    }
                    Location safe = evaluateSafeColumn(world, x, z);
                    if (safe != null) {
                        callback.accept(safe);
                    } else {
                        findSafeLocationAsync(world, candidates, index + 1, callback);
                    }
                })
        );
    }

    private Location evaluateSafeColumn(World world, int x, int z) {
        int highestY = world.getHighestBlockYAt(x, z);
        if (highestY <= world.getMinHeight() + 1) return null;

        Block ground = world.getBlockAt(x, highestY, z);
        Material groundType = ground.getType();

        if (ground.isLiquid() || !groundType.isSolid()) return null;
        if (isHazardGround(groundType)) return null;

        Block feet = world.getBlockAt(x, highestY + 1, z);
        Block head = world.getBlockAt(x, highestY + 2, z);
        if (!feet.isPassable() || feet.isLiquid()) return null;
        if (!head.isPassable() || head.isLiquid()) return null;

        return new Location(world, x + 0.5, highestY + 1.0, z + 0.5);
    }

    private boolean isHazardGround(Material mat) {
        return mat == Material.LAVA
                || mat == Material.WATER
                || mat == Material.MAGMA_BLOCK
                || mat == Material.CACTUS
                || mat == Material.FIRE
                || mat == Material.SOUL_FIRE
                || mat == Material.CAMPFIRE
                || mat == Material.SOUL_CAMPFIRE
                || mat == Material.POWDER_SNOW
                || mat == Material.SWEET_BERRY_BUSH
                || mat == Material.WITHER_ROSE
                || mat == Material.POINTED_DRIPSTONE;
    }

    private double clampDouble(double val, double min, double max) {
        return Math.max(min, Math.min(max, val));
    }
}
