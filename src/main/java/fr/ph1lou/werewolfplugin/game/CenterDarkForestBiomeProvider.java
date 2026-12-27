package fr.ph1lou.werewolfplugin.game;

import org.bukkit.Bukkit;
import org.bukkit.Registry;
import org.bukkit.WorldCreator;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.WorldInfo;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public class CenterDarkForestBiomeProvider extends BiomeProvider {

    private static final Method VANILLA_PROVIDER_METHOD = resolveVanillaProviderMethod();
    private static final Biome DARK_FOREST = resolveBiome("DARK_FOREST");
    private static final Biome PLAINS = resolveBiome("PLAINS");
    private static final Biome FOREST = resolveBiome("FOREST");

    private static final Set<String> NON_OVERWORLD_KEYS = new HashSet<>(Arrays.asList(
            "the_void",
            "nether_wastes",
            "soul_sand_valley",
            "crimson_forest",
            "warped_forest",
            "basalt_deltas",
            "the_end",
            "small_end_islands",
            "end_midlands",
            "end_highlands",
            "end_barrens",
            "custom"
    ));

    private static final Set<String> LIQUID_BIOME_KEYS = new HashSet<>(Arrays.asList(
            "river",
            "frozen_river",
            "ocean",
            "deep_ocean",
            "cold_ocean",
            "deep_cold_ocean",
            "frozen_ocean",
            "deep_frozen_ocean",
            "lukewarm_ocean",
            "deep_lukewarm_ocean",
            "warm_ocean",
            "deep_warm_ocean"
    ));

    private static final Set<String> SNOW_AND_MOUNTAIN_KEYS = new HashSet<>(Arrays.asList(
            "grove",
            "snowy_slopes",
            "jagged_peaks",
            "frozen_peaks",
            "stony_peaks",
            "windswept_hills",
            "windswept_gravelly_hills",
            "windswept_forest"
    ));

    private static final List<Biome> FALLBACK_OVERWORLD_BIOMES = resolveOverworldBiomes();

    private final long seed;
    private final int baseRadius;
    private final int coreRadius;
    private final int maxRadius;
    private final double radiusVariation;
    private final int minY;
    private final AtomicBoolean loggedError = new AtomicBoolean(false);
    private volatile BiomeProvider cachedVanilla;

    public CenterDarkForestBiomeProvider(long seed, int baseRadius, int minY) {
        this.seed = seed;
        this.baseRadius = baseRadius;
        this.coreRadius = Math.max(48, (int) (baseRadius * 0.8));
        this.radiusVariation = Math.max(24, baseRadius * 0.2);
        this.maxRadius = baseRadius + (int) Math.ceil(this.radiusVariation) + 4;
        this.minY = minY;
    }

    public static boolean isAvailable() {
        return VANILLA_PROVIDER_METHOD != null && DARK_FOREST != null;
    }

    public static boolean attach(WorldCreator creator, long seed, int radius, int minY) {
        if (!isAvailable()) {
            return false;
        }
        creator.biomeProvider(new CenterDarkForestBiomeProvider(seed, radius, minY));
        return true;
    }

    @Override
    public @NotNull Biome getBiome(@NotNull WorldInfo worldInfo, int x, int y, int z) {
        if (isInsideDarkForest(x, y, z)) {
            return DARK_FOREST;
        }
        BiomeProvider vanilla = getVanillaProvider(worldInfo);
        if (vanilla == null) {
            return DARK_FOREST;
        }
        Biome biome = vanilla.getBiome(worldInfo, x, y, z);
        if (y < minY) {
            return biome;
        }
        String key = biome.getKey().getKey();
        if (LIQUID_BIOME_KEYS.contains(key)) {
            return PLAINS != null ? PLAINS : DARK_FOREST;
        }
        if (SNOW_AND_MOUNTAIN_KEYS.contains(key)) {
            return FOREST != null ? FOREST : DARK_FOREST;
        }
        return biome;
    }

    @Override
    public @NotNull List<Biome> getBiomes(@NotNull WorldInfo worldInfo) {
        BiomeProvider vanilla = getVanillaProvider(worldInfo);
        List<Biome> source = vanilla != null ? vanilla.getBiomes(worldInfo) : FALLBACK_OVERWORLD_BIOMES;
        List<Biome> result = new ArrayList<>();
        for (Biome biome : source) {
            String key = biome.getKey().getKey();
            if (!LIQUID_BIOME_KEYS.contains(key) && !SNOW_AND_MOUNTAIN_KEYS.contains(key)) {
                result.add(biome);
            }
        }
        addIfMissing(result, DARK_FOREST);
        addIfMissing(result, PLAINS);
        addIfMissing(result, FOREST);
        return result.isEmpty() ? Collections.singletonList(DARK_FOREST) : result;
    }

    private boolean isInsideDarkForest(int x, int y, int z) {
        if (y < minY) {
            return false;
        }
        double distSq = (double) x * (double) x + (double) z * (double) z;
        if (distSq <= (double) coreRadius * coreRadius) {
            return true;
        }
        if (distSq > (double) maxRadius * maxRadius) {
            return false;
        }
        double dist = Math.sqrt(distSq);
        double noise = valueNoise(x * 0.012, z * 0.012, seed) * 0.65
                + valueNoise(x * 0.028 + 17.3, z * 0.028 - 29.1, seed ^ 0x9E3779B97F4A7C15L) * 0.35;
        return dist <= baseRadius + noise * radiusVariation;
    }

    private static double valueNoise(double x, double z, long s) {
        int x0 = (int) Math.floor(x);
        int z0 = (int) Math.floor(z);
        double fx = x - x0;
        double fz = z - z0;
        double u = fx * fx * (3.0 - 2.0 * fx);
        double v = fz * fz * (3.0 - 2.0 * fz);
        double n00 = hash2D(x0, z0, s);
        double n10 = hash2D(x0 + 1, z0, s);
        double n01 = hash2D(x0, z0 + 1, s);
        double n11 = hash2D(x0 + 1, z0 + 1, s);
        double nx0 = n00 + (n10 - n00) * u;
        double nx1 = n01 + (n11 - n01) * u;
        return nx0 + (nx1 - nx0) * v;
    }

    private static double hash2D(int x, int z, long s) {
        long h = s ^ (x * 374761393L) ^ (z * 668265263L);
        h = (h ^ (h >>> 13)) * 1274126177L;
        h = h ^ (h >>> 16);
        return ((h & 0xFFFFL) / 32767.5) - 1.0;
    }

    @Nullable
    private BiomeProvider getVanillaProvider(WorldInfo worldInfo) {
        BiomeProvider cached = this.cachedVanilla;
        if (cached != null) {
            return cached;
        }
        if (VANILLA_PROVIDER_METHOD == null) {
            return null;
        }
        try {
            Object result = VANILLA_PROVIDER_METHOD.invoke(worldInfo);
            if (result instanceof BiomeProvider) {
                this.cachedVanilla = (BiomeProvider) result;
                return this.cachedVanilla;
            }
        } catch (Throwable t) {
            if (loggedError.compareAndSet(false, true)) {
                Bukkit.getLogger().warning("[WereWolfPlugin] vanillaBiomeProvider() unavailable: " + t.getMessage());
            }
        }
        return null;
    }

    private static void addIfMissing(List<Biome> list, @Nullable Biome biome) {
        if (biome != null && !list.contains(biome)) {
            list.add(biome);
        }
    }

    @Nullable
    private static Method resolveVanillaProviderMethod() {
        try {
            return WorldInfo.class.getMethod("vanillaBiomeProvider");
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    @Nullable
    private static Biome resolveBiome(String name) {
        try {
            Field field = Biome.class.getField(name);
            Object value = field.get(null);
            if (value instanceof Biome) {
                return (Biome) value;
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return null;
    }

    private static List<Biome> resolveOverworldBiomes() {
        List<Biome> list = new ArrayList<>();
        try {
            for (Biome biome : Registry.BIOME) {
                String key = biome.getKey().getKey();
                if (!NON_OVERWORLD_KEYS.contains(key)
                        && !LIQUID_BIOME_KEYS.contains(key)
                        && !SNOW_AND_MOUNTAIN_KEYS.contains(key)) {
                    list.add(biome);
                }
            }
        } catch (Throwable ignored) {
        }
        addIfMissing(list, DARK_FOREST);
        addIfMissing(list, PLAINS);
        addIfMissing(list, FOREST);
        return Collections.unmodifiableList(list);
    }
}
