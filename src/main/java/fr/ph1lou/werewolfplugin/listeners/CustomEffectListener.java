package fr.ph1lou.werewolfplugin.listeners;

import fr.ph1lou.werewolfapi.events.game.game_cycle.StopEvent;
import fr.ph1lou.werewolfapi.game.WereWolfAPI;
import fr.ph1lou.werewolfapi.utils.BukkitUtils;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.Map;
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

    public CustomEffectListener(WereWolfAPI game) {
        this.game = game;
        if (game.getGameUUID() != null) {
            INSTANCES.put(game.getGameUUID(), this);
        }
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
                applyWalkSpeed(player, percent);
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
                player.setWalkSpeed(BASE_WALK_SPEED);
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
            player.setWalkSpeed(BASE_WALK_SPEED);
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

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStrengthDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player)) {
            return;
        }
        double strengthPercent = getEffectPercent(event.getDamager().getUniqueId(), CustomEffectType.STRENGTH);
        if (Math.abs(strengthPercent) < 1e-6) {
            return;
        }
        double multiplier = Math.max(0.0, 1.0 + strengthPercent / 100.0);
        event.setDamage(event.getDamage() * multiplier);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onResistanceDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        double resistancePercent = getEffectPercent(event.getEntity().getUniqueId(), CustomEffectType.RESISTANCE);
        if (Math.abs(resistancePercent) < 1e-6) {
            return;
        }
        DamageCause cause = event.getCause();
        if (cause == DamageCause.VOID || cause == DamageCause.SUICIDE || cause == DamageCause.KILL) {
            return;
        }
        if (resistancePercent >= 100.0) {
            event.setCancelled(true);
            return;
        }
        double multiplier = Math.max(0.0, 1.0 - resistancePercent / 100.0);
        event.setDamage(event.getDamage() * multiplier);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        double speedPercent = getEffectPercent(player.getUniqueId(), CustomEffectType.SPEED);
        if (Math.abs(speedPercent) >= 1e-6) {
            applyWalkSpeed(player, speedPercent);
        }
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        double speedPercent = getEffectPercent(player.getUniqueId(), CustomEffectType.SPEED);
        if (Math.abs(speedPercent) >= 1e-6) {
            BukkitUtils.scheduleSyncDelayedTask(game, () -> {
                if (player.isOnline()) {
                    applyWalkSpeed(player, speedPercent);
                }
            });
        }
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
        expiryTasks.clear();
        effects.clear();
        if (game.getGameUUID() != null) {
            INSTANCES.remove(game.getGameUUID());
        }
    }
}
