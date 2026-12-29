package fr.ph1lou.werewolfplugin.commands.admin.ingame;

import fr.ph1lou.werewolfapi.annotations.AdminCommand;
import fr.ph1lou.werewolfapi.basekeys.Prefix;
import fr.ph1lou.werewolfapi.commands.ICommand;
import fr.ph1lou.werewolfapi.game.WereWolfAPI;
import fr.ph1lou.werewolfapi.player.utils.Formatter;
import fr.ph1lou.werewolfapi.versions.VersionUtils;
import fr.ph1lou.werewolfplugin.Main;
import io.papermc.lib.PaperLib;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@AdminCommand(key = "werewolf.commands.admin.fixlake.command",
        descriptionKey = "werewolf.commands.admin.fixlake.description",
        argNumbers = {0, 1},
        moderatorAccess = true)
public class CommandFixLake implements ICommand {

    private static final int DEFAULT_RADIUS = 128;
    private static final int MIN_RADIUS = 16;
    private static final int MAX_FILL_DEPTH = 4;
    private static final long TICK_BUDGET_NANOS = 8_000_000L;

    private static BukkitRunnable activeTask;

    public static void stopActiveTask() {
        if (activeTask != null) {
            activeTask.cancel();
            activeTask = null;
        }
    }

    @Override
    public void execute(WereWolfAPI game, Player player, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("stop")) {
            if (activeTask == null) {
                player.sendMessage(game.translate(Prefix.RED, "werewolf.commands.admin.fixlake.not_running"));
                return;
            }
            stopActiveTask();
            player.sendMessage(game.translate(Prefix.YELLOW, "werewolf.commands.admin.fixlake.stopped"));
            return;
        }

        if (activeTask != null) {
            player.sendMessage(game.translate(Prefix.RED, "werewolf.commands.admin.fixlake.already_running"));
            return;
        }

        World world = game.getMapManager().getWorld();
        if (world == null) {
            player.sendMessage(game.translate(Prefix.RED, "werewolf.commands.admin.fixlake.no_world"));
            return;
        }

        if (game.getMapManager().getPercentageGenerated() < 100) {
            player.sendMessage(game.translate(Prefix.RED, "werewolf.commands.admin.fixlake.generating"));
            return;
        }

        int maxRadius = Math.max(MIN_RADIUS, game.getConfig().getBorderMax() / 2);
        int radius = Math.min(DEFAULT_RADIUS, maxRadius);
        if (args.length == 1) {
            try {
                radius = Integer.parseInt(args[0]);
            } catch (NumberFormatException e) {
                player.sendMessage(game.translate(Prefix.RED, "werewolf.commands.admin.fixlake.invalid_radius"));
                return;
            }
            radius = Math.max(MIN_RADIUS, Math.min(radius, maxRadius));
        }

        int centerX = player.getWorld().equals(world) ? player.getLocation().getBlockX() : 0;
        int centerZ = player.getWorld().equals(world) ? player.getLocation().getBlockZ() : 0;
        int centerChunkX = centerX >> 4;
        int centerChunkZ = centerZ >> 4;
        int chunkRadius = (radius + 15) >> 4;
        long radiusSq = (long) radius * (long) radius;

        List<int[]> chunks = new ArrayList<>();
        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                int cx = centerChunkX + dx;
                int cz = centerChunkZ + dz;
                int nearestX = clamp(centerX, cx << 4, (cx << 4) + 15) - centerX;
                int nearestZ = clamp(centerZ, cz << 4, (cz << 4) + 15) - centerZ;
                if ((long) nearestX * nearestX + (long) nearestZ * nearestZ <= radiusSq) {
                    chunks.add(new int[]{cx, cz});
                }
            }
        }

        if (chunks.isEmpty()) {
            return;
        }

        Material topMaterial = resolveGrassBlockMaterial();
        Set<Material> wetMaterials = resolveMaterials(
                "KELP", "KELP_PLANT", "SEAGRASS", "TALL_SEAGRASS",
                "BUBBLE_COLUMN", "ICE", "PACKED_ICE", "BLUE_ICE", "FROSTED_ICE"
        );
        Set<Material> floatingMaterials = resolveMaterials("LILY_PAD", "WATER_LILY");
        int seaLevel = world.getSeaLevel();
        int minSurfaceY = Math.max(1, seaLevel - 6);
        int maxHeight = world.getMaxHeight() - 1;
        UUID playerUuid = player.getUniqueId();
        Main main = JavaPlugin.getPlugin(Main.class);

        player.sendMessage(game.translate(Prefix.YELLOW, "werewolf.commands.admin.fixlake.start",
                Formatter.number(radius),
                Formatter.format("&chunks&", chunks.size())));

        activeTask = new BukkitRunnable() {
            int index = 0;
            int lastPercent = -1;
            long replacedBlocks = 0;
            boolean loadingChunk = false;

            @Override
            public void run() {
                if (!world.equals(game.getMapManager().getWorld())) {
                    cancel();
                    activeTask = null;
                    return;
                }
                if (loadingChunk) {
                    return;
                }

                long deadline = System.nanoTime() + TICK_BUDGET_NANOS;
                while (index < chunks.size() && System.nanoTime() < deadline) {
                    int[] coords = chunks.get(index);
                    int cx = coords[0];
                    int cz = coords[1];
                    if (!world.isChunkLoaded(cx, cz)) {
                        loadingChunk = true;
                        PaperLib.getChunkAtAsync(world, cx, cz, false).whenComplete((chunk, error) ->
                                Bukkit.getScheduler().runTask(main, () -> finishAsyncChunk(
                                        error == null ? chunk : null, cx, cz, true)));
                        return;
                    }
                    Chunk chunk = world.getChunkAt(cx, cz);
                    replacedBlocks += processChunk(chunk, centerX, centerZ, radiusSq,
                            seaLevel, minSurfaceY, maxHeight, topMaterial, wetMaterials, floatingMaterials);
                    index++;
                }

                publishProgress();
            }

            private void finishAsyncChunk(Chunk chunk, int cx, int cz, boolean unloadAfter) {
                if (activeTask != this) {
                    return;
                }
                if (!world.equals(game.getMapManager().getWorld())) {
                    cancel();
                    activeTask = null;
                    loadingChunk = false;
                    return;
                }
                if (chunk != null) {
                    replacedBlocks += processChunk(chunk, centerX, centerZ, radiusSq,
                            seaLevel, minSurfaceY, maxHeight, topMaterial, wetMaterials, floatingMaterials);
                    if (unloadAfter) {
                        world.unloadChunkRequest(cx, cz);
                    }
                }
                index++;
                loadingChunk = false;
                publishProgress();
            }

            private void publishProgress() {
                int percent = chunks.isEmpty() ? 100 : (index * 100) / chunks.size();
                if (percent >= lastPercent + 10 || index >= chunks.size()) {
                    lastPercent = percent;
                    Player online = Bukkit.getPlayer(playerUuid);
                    if (online != null) {
                        VersionUtils.getVersionUtils().sendActionBar(online,
                                game.translate("werewolf.commands.admin.fixlake.progress",
                                        Formatter.number(percent)));
                    }
                }

                if (index >= chunks.size()) {
                    cancel();
                    activeTask = null;
                    Player online = Bukkit.getPlayer(playerUuid);
                    if (online != null) {
                        online.sendMessage(game.translate(Prefix.GREEN, "werewolf.commands.admin.fixlake.done",
                                Formatter.format("&chunks&", chunks.size()),
                                Formatter.format("&blocks&", replacedBlocks)));
                    }
                }
            }
        };
        activeTask.runTaskTimer(main, 1L, 1L);
    }

    private static long processChunk(Chunk chunk, int centerX, int centerZ, long radiusSq,
                                     int seaLevel, int minSurfaceY, int maxHeight,
                                     Material topMaterial, Set<Material> wetMaterials, Set<Material> floatingMaterials) {
        World world = chunk.getWorld();
        int baseX = chunk.getX() << 4;
        int baseZ = chunk.getZ() << 4;
        long replaced = 0;

        for (int lx = 0; lx < 16; lx++) {
            int wx = baseX + lx;
            long dx = wx - centerX;
            for (int lz = 0; lz < 16; lz++) {
                int wz = baseZ + lz;
                long dz = wz - centerZ;
                if (dx * dx + dz * dz > radiusSq) {
                    continue;
                }
                int startY = Math.min(maxHeight, Math.max(seaLevel + 2, world.getHighestBlockYAt(wx, wz) + 1));
                int topY = -1;
                for (int y = startY; y >= minSurfaceY; y--) {
                    Block block = chunk.getBlock(lx, y, lz);
                    Material mat = block.getType();
                    if (isAirOrCanopy(mat)) {
                        continue;
                    }
                    if (floatingMaterials.contains(mat)) {
                        block.setType(Material.AIR, false);
                        continue;
                    }
                    topY = y;
                    break;
                }
                if (topY < minSurfaceY) {
                    continue;
                }
                Block top = chunk.getBlock(lx, topY, lz);
                if (!top.isLiquid() && !wetMaterials.contains(top.getType())) {
                    continue;
                }
                top.setType(topMaterial, false);
                replaced++;
                int minFillY = Math.max(1, topY - MAX_FILL_DEPTH);
                for (int y = topY - 1; y >= minFillY; y--) {
                    Block below = chunk.getBlock(lx, y, lz);
                    Material belowMat = below.getType();
                    if (!below.isLiquid() && !wetMaterials.contains(belowMat) && !isAirMaterial(belowMat)) {
                        break;
                    }
                    below.setType(Material.DIRT, false);
                    replaced++;
                }
            }
        }
        return replaced;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static boolean isAirMaterial(Material mat) {
        String name = mat.name();
        return name.equals("AIR") || name.equals("CAVE_AIR") || name.equals("VOID_AIR");
    }

    private static boolean isAirOrCanopy(Material mat) {
        String name = mat.name();
        if (name.equals("AIR") || name.equals("CAVE_AIR") || name.equals("VOID_AIR")
                || name.equals("BARRIER") || name.equals("SNOW") || name.equals("VINE")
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

    private static Material resolveGrassBlockMaterial() {
        for (String name : new String[]{"GRASS_BLOCK", "GRASS"}) {
            Material m = Material.matchMaterial(name);
            if (m != null) {
                return m;
            }
        }
        return Material.DIRT;
    }

    private static Set<Material> resolveMaterials(String... names) {
        Set<Material> set = new HashSet<>();
        for (String name : names) {
            Material m = Material.matchMaterial(name);
            if (m != null) {
                set.add(m);
            }
        }
        return set;
    }
}
