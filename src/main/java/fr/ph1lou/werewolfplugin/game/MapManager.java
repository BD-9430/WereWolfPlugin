package fr.ph1lou.werewolfplugin.game;

import fr.ph1lou.werewolfapi.basekeys.Prefix;
import fr.ph1lou.werewolfapi.enums.StateGame;
import fr.ph1lou.werewolfapi.enums.UniversalPotionEffectType;
import fr.ph1lou.werewolfapi.game.IMapManager;
import fr.ph1lou.werewolfapi.game.WereWolfAPI;
import fr.ph1lou.werewolfapi.player.impl.PotionModifier;
import fr.ph1lou.werewolfapi.player.interfaces.IPlayerWW;
import fr.ph1lou.werewolfapi.utils.BukkitUtils;
import fr.ph1lou.werewolfapi.versions.VersionUtils;
import fr.ph1lou.werewolfplugin.Main;
import fr.ph1lou.werewolfplugin.worldloader.WorldFillTask;
import org.apache.commons.io.FileUtils;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;


public class MapManager implements IMapManager {

    public static final String NO_FALL = "no_fall";
    private final WereWolfAPI game;
    private World world;
    private WorldFillTask wft = null;

    public MapManager(WereWolfAPI game) {
        this.game = game;
        Main main = JavaPlugin.getPlugin(Main.class);
        File mapFolder = new File(main.getDataFolder() +
                File.separator + "maps");
        if (!mapFolder.exists()) {
            if (!mapFolder.mkdirs()) {
                Bukkit.getLogger().warning("[WereWolfPlugin] Folder Map Creation Failed");
            }
        }
    }

    public void init() {
        setLobbyWorld();
        createMap(true);
    }

    @Override
    public void generateMap(int mapRadius) {

        int chunksPerRun = 80;
        if (this.wft == null) {
            this.wft = new WorldFillTask(
                    world,
                    chunksPerRun,
                    false,
                    mapRadius);

            this.wft.setTaskID(BukkitUtils.scheduleSyncRepeatingTask(game, this.wft, 1, 1));
        }
    }


    @Override
    public void createMap() {
        createMap(true);
    }


    private static final int CENTER_DARK_FOREST_RADIUS = 320;
    private static final int CENTER_DARK_FOREST_MIN_Y = 48;
    private static final int MAX_CENTER_ATTEMPTS = 20;
    private static final int MAX_HEIGHT_ABOVE_SEA = 20;
    private static final int MIN_SUITABLE_POINTS = 17;
    private static final int[][] CENTER_CHECK_POINTS = {
            {0, 0},
            {64, 0}, {-64, 0}, {0, 64}, {0, -64},
            {64, 64}, {-64, 64}, {64, -64}, {-64, -64},
            {128, 0}, {-128, 0}, {0, 128}, {0, -128},
            {128, 128}, {-128, 128}, {128, -128}, {-128, -128},
            {192, 0}, {-192, 0}, {0, 192}, {0, -192}
    };

    public void createMap(boolean roofed) {
        Bukkit.broadcastMessage(game.translate(Prefix.RED, "werewolf.commands.admin.preview.create"));
        boolean useBiomeProvider = roofed && isBiomeProviderAvailable();
        Random random = new Random();
        World created = null;

        int maxAttempts = useBiomeProvider ? MAX_CENTER_ATTEMPTS : 1;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            WorldCreator wc = new WorldCreator("werewolf_map");
            wc.environment(World.Environment.NORMAL);
            wc.type(WorldType.NORMAL);
            if (useBiomeProvider) {
                long seed = random.nextLong();
                wc.seed(seed);
                CenterDarkForestBiomeProvider.attach(wc, seed, CENTER_DARK_FOREST_RADIUS, CENTER_DARK_FOREST_MIN_Y);
            }
            created = wc.createWorld();
            if (created == null) {
                continue;
            }
            if (!useBiomeProvider || isCenterSuitable(created) || attempt == maxAttempts) {
                break;
            }
            File worldFolder = created.getWorldFolder();
            Bukkit.getLogger().info("[WereWolfPlugin] Center unsuitable (liquid or too high), regenerating map (attempt " + attempt + "/" + maxAttempts + ")");
            if (!Bukkit.unloadWorld(created, false)) {
                break;
            }
            try {
                FileUtils.deleteDirectory(worldFolder);
            } catch (IOException e) {
                break;
            }
        }

        this.world = created;
        setWorld(roofed, useBiomeProvider);
    }

    @Override
    public void loadMap() {
        loadMap(null);
    }

    @Override
    public void loadMap(@Nullable File map) {

        File werewolfWorld = this.world.getWorldFolder();

        deleteMap();
        if (map != null && map.exists()) {
            try {
                FileUtils.copyDirectory(map, werewolfWorld);
                createMap(false);
            } catch (IOException ignored) {
                this.createMap();
            }
        } else {
            this.createMap();
        }

    }

    @Override
    public void deleteMap() {

        if (world == null) {
            return;
        }

        if (wft != null) {
            wft.cancel();
            wft = null;
        }

        World lobby = Bukkit.getWorlds().get(0);

        Bukkit.getOnlinePlayers()
                .stream()
                .filter(player -> player.getWorld().equals(world))
                .forEach(player -> player.teleport(lobby.getSpawnLocation()));

        try {
            if (!Bukkit.unloadWorld(world, false)) {
                Bukkit.getLogger().warning("[WereWolfPlugin] Failed to unload world " + world.getName());
                return;
            }
            File worldFolder = world.getWorldFolder();
            this.world = null;
            FileUtils.deleteDirectory(worldFolder);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private void generatePlatform(World world, int x, int z) {

        world.setSpawnLocation(x, 151, z);

        for (int i = -16; i <= 16; i++) {

            for (int j = -16; j <= 16; j++) {
                Location location1 = new Location(world, i + x, 150, j + z);
                Location location2 = new Location(world, i + x, 154, j + z);

                location1.getBlock().setType(Material.BARRIER, false);
                location2.getBlock().setType(Material.BARRIER, false);
            }
            for (int j = 151; j < 154; j++) {

                Location location1 = new Location(world, i + x, j, z - 16);
                Location location2 = new Location(world, i + x, j, z + 16);
                Location location3 = new Location(world, x - 16, j, i + z);
                Location location4 = new Location(world, x + 16, j, i + z);

                location1.getBlock().setType(Material.BARRIER, false);
                location2.getBlock().setType(Material.BARRIER, false);
                location3.getBlock().setType(Material.BARRIER, false);
                location4.getBlock().setType(Material.BARRIER, false);
            }
        }
        if (world.equals(this.world)) {
            generateMap(game.getConfig().getBorderMax() / 2);
        }
    }

    @Override
    public void changeBorder(int mapRadius) {

        if (!game.isState(StateGame.LOBBY)) {
            return;
        }

        if (wft != null) {
            wft.cancel();
            wft = null;
            generateMap(mapRadius);
        }
    }

    @Override
    public void transportation(IPlayerWW playerWW, double d) {

        Player player = Bukkit.getPlayer(playerWW.getUUID());

        if (player != null) {
            player.setFoodLevel(20);
            player.setSaturation(20);
            player.setGameMode(GameMode.SURVIVAL);
        }

        WorldBorder wb = world.getWorldBorder();

        double radius = wb.getSize() / 3;

        if (radius <= 50) {
            playerWW.teleport(this.world.getSpawnLocation().add(new Vector(0, -3, 0)));
        } else {
            int x = (int) (Math.round(radius * Math.cos(d) + world.getSpawnLocation().getX()));
            int z = (int) (Math.round(radius * Math.sin(d) + world.getSpawnLocation().getZ()));
            playerWW.teleport(new Location(world, x, world.getHighestBlockYAt(x, z) + 100, z));
        }
        playerWW.addPotionModifier(PotionModifier.add(UniversalPotionEffectType.WITHER, 400, 0, NO_FALL));
    }

    @Override
    public World getWorld() {
        return this.world;
    }

    public void setWorld(boolean roofed) {
        setWorld(roofed, false);
    }

    private void setWorld(boolean roofed, boolean usedBiomeProvider) {

        Main main = JavaPlugin.getPlugin(Main.class);

        world.setAutoSave(false);
        world.setWeatherDuration(0);
        world.setThundering(false);
        world.setTime(0);
        world.setPVP(false);
        VersionUtils.getVersionUtils().setGameRuleValue(world, "doFireTick", false);
        VersionUtils.getVersionUtils().setGameRuleValue(world, "reducedDebugInfo", true);
        VersionUtils.getVersionUtils().setGameRuleValue(world, "naturalRegeneration", false);
        VersionUtils.getVersionUtils().setGameRuleValue(world, "keepInventory", true);
        VersionUtils.getVersionUtils().setGameRuleValue(world, "announceAdvancements", false);
        world.save();

        world.getWorldBorder().reset();
        world.getWorldBorder().setCenter(0, 0);

        if (roofed && !usedBiomeProvider) {
            VersionUtils.getVersionUtils().findBiome(world)
                    .thenAccept(location -> Bukkit.getScheduler()
                            .scheduleSyncDelayedTask(main, () -> this
                                    .generatePlatform(world, location.getBlockX(), location.getBlockZ())));
        } else {
            this.generatePlatform(world, 0, 0);
        }
    }

    private static boolean isBiomeProviderAvailable() {
        try {
            Class.forName("org.bukkit.generator.BiomeProvider");
            return CenterDarkForestBiomeProvider.isAvailable();
        } catch (ClassNotFoundException | LinkageError ignored) {
            return false;
        }
    }

    private static boolean isCenterSuitable(World targetWorld) {
        Set<Material> wetMaterials = new HashSet<>();
        for (String name : Arrays.asList("KELP", "KELP_PLANT", "SEAGRASS", "TALL_SEAGRASS",
                "BUBBLE_COLUMN", "ICE", "PACKED_ICE", "BLUE_ICE", "FROSTED_ICE", "LILY_PAD", "WATER_LILY")) {
            Material m = Material.matchMaterial(name);
            if (m != null) {
                wetMaterials.add(m);
            }
        }

        int seaLevel = targetWorld.getSeaLevel();
        int minY = seaLevel - 1;
        int maxY = seaLevel + MAX_HEIGHT_ABOVE_SEA;
        int suitableCount = 0;

        for (int i = 0; i < CENTER_CHECK_POINTS.length; i++) {
            int x = CENTER_CHECK_POINTS[i][0];
            int z = CENTER_CHECK_POINTS[i][1];
            int groundY = findGroundY(targetWorld, x, z, wetMaterials);
            if (groundY < minY || groundY > maxY) {
                if (i == 0) {
                    return false;
                }
                continue;
            }
            suitableCount++;
        }
        return suitableCount >= MIN_SUITABLE_POINTS;
    }

    private static int findGroundY(World targetWorld, int x, int z, Set<Material> wetMaterials) {
        int startY = Math.min(targetWorld.getMaxHeight() - 1,
                Math.max(targetWorld.getSeaLevel() + 2, targetWorld.getHighestBlockYAt(x, z) + 1));
        for (int y = startY; y >= 1; y--) {
            Block block = targetWorld.getBlockAt(x, y, z);
            Material mat = block.getType();
            if (isAirOrCanopy(mat)) {
                continue;
            }
            if (block.isLiquid() || wetMaterials.contains(mat)) {
                return -1;
            }
            return y;
        }
        return -1;
    }

    private static boolean isAirOrCanopy(Material mat) {
        String name = mat.name();
        if (name.equals("AIR") || name.equals("CAVE_AIR") || name.equals("VOID_AIR")
                || name.equals("SNOW") || name.equals("VINE")
                || name.equals("SHORT_GRASS") || name.equals("TALL_GRASS") || name.equals("LONG_GRASS")
                || name.equals("FERN") || name.equals("LARGE_FERN") || name.equals("DEAD_BUSH")
                || name.equals("DANDELION") || name.equals("POPPY") || name.equals("YELLOW_FLOWER")
                || name.equals("RED_ROSE") || name.equals("DOUBLE_PLANT") || name.equals("ROSE_BUSH")
                || name.equals("PEONY") || name.equals("LILAC") || name.equals("SUNFLOWER")
                || name.equals("RED_MUSHROOM") || name.equals("BROWN_MUSHROOM")
                || name.equals("SWEET_BERRY_BUSH") || name.equals("SUGAR_CANE")
                || name.equals("LEAF_LITTER") || name.equals("WILDFLOWERS") || name.equals("BUSH")
                || name.equals("FIREFLY_BUSH") || name.equals("SHORT_DRY_GRASS") || name.equals("TALL_DRY_GRASS")) {
            return true;
        }
        return name.endsWith("_LEAVES") || name.equals("LEAVES") || name.equals("LEAVES_2")
                || name.endsWith("_LOG") || name.equals("LOG") || name.equals("LOG_2") || name.endsWith("_WOOD")
                || name.equals("MUSHROOM_STEM") || name.equals("RED_MUSHROOM_BLOCK") || name.equals("BROWN_MUSHROOM_BLOCK")
                || name.equals("HUGE_MUSHROOM_1") || name.equals("HUGE_MUSHROOM_2");
    }

    @Override
    public double getPercentageGenerated() {
        if (wft == null) return 0;

        return wft.getPercentageCompleted();
    }

    public void setLobbyWorld() {

        Main main = JavaPlugin.getPlugin(Main.class);

        World world = Bukkit.getWorlds().get(0);
        world.setWeatherDuration(0);
        world.setThundering(false);
        VersionUtils.getVersionUtils().setGameRuleValue(world, "doFireTick", false);
        VersionUtils.getVersionUtils().setGameRuleValue(world, "reducedDebugInfo", true);
        VersionUtils.getVersionUtils().setGameRuleValue(world, "naturalRegeneration", false);
        VersionUtils.getVersionUtils().setGameRuleValue(world, "keepInventory", true);
        VersionUtils.getVersionUtils().setGameRuleValue(world, "announceAdvancements", false);
        int x = world.getSpawnLocation().getBlockX();
        int z = world.getSpawnLocation().getBlockZ();
        world.getWorldBorder().reset();

        if (main.getConfig().getBoolean("default_lobby")) {
            this.generatePlatform(world, x, z);
        }
    }
}
