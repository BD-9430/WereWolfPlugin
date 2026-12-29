package fr.ph1lou.werewolfplugin.listeners;

import fr.ph1lou.werewolfapi.enums.UniversalPotionEffectType;
import fr.ph1lou.werewolfapi.events.game.game_cycle.StopEvent;
import fr.ph1lou.werewolfapi.game.WereWolfAPI;
import fr.ph1lou.werewolfapi.utils.BukkitUtils;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class CustomEffectListener implements Listener {

    public enum CustomEffectType {
        STRENGTH,
        RESISTANCE,
        SPEED
    }

    private static final float BASE_WALK_SPEED = 0.2f;
    private static final Map<UUID, CustomEffectListener> INSTANCES = new ConcurrentHashMap<>();

    private final WereWolfAPI game;
    private final Map<UUID, Map<CustomEffectType, Double>> effects = new ConcurrentHashMap<>();
    private final Map<String, Integer> expiryTasks = new ConcurrentHashMap<>();
    private final Set<UUID> speedApplied = ConcurrentHashMap.newKeySet();
    private final int speedTaskId;

    public CustomEffectListener(WereWolfAPI game) {
        this.game = game;
        if (game.getGameUUID() != null) {
            INSTANCES.put(game.getGameUUID(), this);
        }
        this.speedTaskId = BukkitUtils.scheduleSyncRepeatingTask(game, this::refreshOnlineSpeeds, 10L, 10L);
    }

    public static CustomEffectListener get(WereWolfAPI game) {
        if (game == null || game.getGameUUID() == null) {
            return null;
        }
        return INSTANCES.get(game.getGameUUID());
    }

    public void setEffect(UUID uuid, CustomEffectType type, double percent, int durationSeconds) {
        cancelExpiryTask(uuid, type);
        if (Math.abs(percent) < 1e-6) {
            removeEffect(uuid, type);
            return;
        }
        effects.computeIfAbsent(uuid, ignored -> new ConcurrentHashMap<>()).put(type, percent);
        if (type == CustomEffectType.SPEED) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                refreshSpeed(player);
            }
        }
        if (durationSeconds > 0) {
            int taskId = BukkitUtils.scheduleSyncDelayedTask(game, () -> removeEffect(uuid, type), durationSeconds * 20L);
            expiryTasks.put(taskKey(uuid, type), taskId);
        }
    }

    public void removeEffect(UUID uuid, CustomEffectType type) {
        cancelExpiryTask(uuid, type);
        Map<CustomEffectType, Double> playerEffects = effects.get(uuid);
        if (playerEffects != null) {
            playerEffects.remove(type);
            if (playerEffects.isEmpty()) {
                effects.remove(uuid);
            }
        }
        if (type == CustomEffectType.SPEED) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                refreshSpeed(player);
            }
        }
    }

    public void clearEffects(UUID uuid) {
        for (CustomEffectType type : CustomEffectType.values()) {
            cancelExpiryTask(uuid, type);
        }
        effects.remove(uuid);
        Player player = Bukkit.getPlayer(uuid);
        if (player != null) {
            refreshSpeed(player);
        }
    }

    public double getEffectPercent(UUID uuid, CustomEffectType type) {
        Map<CustomEffectType, Double> playerEffects = effects.get(uuid);
        if (playerEffects == null) {
            return 0.0;
        }
        return playerEffects.getOrDefault(type, 0.0);
    }

    private void cancelExpiryTask(UUID uuid, CustomEffectType type) {
        Integer taskId = expiryTasks.remove(taskKey(uuid, type));
        if (taskId != null && taskId != -1) {
            Bukkit.getScheduler().cancelTask(taskId);
        }
    }

    private static String taskKey(UUID uuid, CustomEffectType type) {
        return uuid.toString() + ":" + type.name();
    }

    private static void applyWalkSpeed(Player player, double percent) {
        float speed = (float) (BASE_WALK_SPEED * (1.0 + percent / 100.0));
        player.setWalkSpeed(Math.max(0.0f, Math.min(1.0f, speed)));
    }

    private void refreshOnlineSpeeds() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (getEffectPercent(player.getUniqueId(), CustomEffectType.SPEED) > 0
                    || speedApplied.contains(player.getUniqueId())) {
                refreshSpeed(player);
            }
        }
    }

    private void refreshSpeed(Player player) {
        double percent = getEffectPercent(player.getUniqueId(), CustomEffectType.SPEED);
        boolean hasSpeed = player.hasPotionEffect(UniversalPotionEffectType.SPEED.getPotionEffectType());
        if (percent > 0 && hasSpeed) {
            applyWalkSpeed(player, percent);
            speedApplied.add(player.getUniqueId());
            return;
        }
        if (speedApplied.remove(player.getUniqueId())) {
            player.setWalkSpeed(BASE_WALK_SPEED);
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        refreshSpeed(event.getPlayer());
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        BukkitUtils.scheduleSyncDelayedTask(game, () -> {
            if (player.isOnline()) {
                refreshSpeed(player);
            }
        });
    }

    @EventHandler
    public void onStop(StopEvent event) {
        for (UUID uuid : effects.keySet()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                player.setWalkSpeed(BASE_WALK_SPEED);
            }
        }
        for (Integer taskId : expiryTasks.values()) {
            if (taskId != null && taskId != -1) {
                Bukkit.getScheduler().cancelTask(taskId);
            }
        }
        if (speedTaskId != -1) {
            Bukkit.getScheduler().cancelTask(speedTaskId);
        }
        expiryTasks.clear();
        effects.clear();
        speedApplied.clear();
        if (game.getGameUUID() != null) {
            INSTANCES.remove(game.getGameUUID());
        }
    }
}
