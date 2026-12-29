package fr.ph1lou.werewolfplugin.game;

import fr.ph1lou.werewolfapi.utils.BukkitUtils;
import fr.ph1lou.werewolfplugin.Main;
import org.bukkit.Bukkit;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.OptionalLong;

public final class SeedBank {

    private static List<Long> cachedSeeds;
    private static int nextIndex;

    private SeedBank() {
    }

    public static synchronized void preload() {
        loadSeeds();
    }

    public static synchronized OptionalLong nextSeed() {
        List<Long> seeds = loadSeeds();
        if (seeds.isEmpty()) {
            return OptionalLong.empty();
        }
        if (nextIndex >= seeds.size()) {
            Collections.shuffle(seeds);
            nextIndex = 0;
        }
        return OptionalLong.of(seeds.get(nextIndex++));
    }

    private static List<Long> loadSeeds() {
        if (cachedSeeds != null) {
            return cachedSeeds;
        }
        String resource = resolveResourcePath(BukkitUtils.loadServerVersion());
        List<Long> list = new ArrayList<>();
        try (InputStream is = Main.class.getResourceAsStream(resource)) {
            if (is == null) {
                Bukkit.getLogger().warning("[WereWolfPlugin] Seed bank resource not found: " + resource);
                cachedSeeds = Collections.emptyList();
                return cachedSeeds;
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty()) {
                        try {
                            list.add(Long.parseLong(trimmed));
                        } catch (NumberFormatException ignored) {
                            Bukkit.getLogger().warning("[WereWolfPlugin] Ignoring invalid seed in " + resource + ": " + trimmed);
                        }
                    }
                }
            }
        } catch (IOException e) {
            Bukkit.getLogger().warning("[WereWolfPlugin] Failed to load seed bank " + resource + ": " + e.getMessage());
            return list;
        }
        Collections.shuffle(list);
        cachedSeeds = list;
        nextIndex = 0;
        return cachedSeeds;
    }

    private static String resolveResourcePath(int version) {
        if (version < 13) {
            return "/seeds/dark_forest_1_8.txt";
        }
        if (version < 18) {
            return "/seeds/dark_forest_1_13.txt";
        }
        return "/seeds/dark_forest_1_18.txt";
    }
}
