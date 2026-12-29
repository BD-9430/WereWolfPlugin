package fr.ph1lou.werewolfplugin.guis;

import fr.minuskube.inv.ClickableItem;
import fr.minuskube.inv.SmartInventory;
import fr.minuskube.inv.content.InventoryContents;
import fr.minuskube.inv.content.InventoryProvider;
import fr.minuskube.inv.content.Pagination;
import fr.minuskube.inv.content.SlotIterator;
import fr.ph1lou.werewolfapi.enums.UniversalMaterial;
import fr.ph1lou.werewolfapi.game.WereWolfAPI;
import fr.ph1lou.werewolfapi.player.utils.Formatter;
import fr.ph1lou.werewolfapi.utils.ItemBuilder;
import fr.ph1lou.werewolfapi.versions.VersionUtils;
import fr.ph1lou.werewolfplugin.Main;
import fr.ph1lou.werewolfplugin.listeners.CustomEffectListener;
import fr.ph1lou.werewolfplugin.listeners.CustomEffectListener.CustomEffectType;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class CustomEffectsGUI implements InventoryProvider {

    private static final double SPEED_LEVEL_PERCENT = 20.0;
    private static final DecimalFormat FORMAT =
            new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));

    public static final SmartInventory INVENTORY = SmartInventory.builder()
            .id("customEffects")
            .manager(JavaPlugin.getPlugin(Main.class).getInvManager())
            .provider(new CustomEffectsGUI())
            .size(4, 9)
            .title(JavaPlugin.getPlugin(Main.class)
                    .getWereWolfAPI().translate("werewolf.menus.custom_effects.name"))
            .closeable(true)
            .build();

    @Override
    public void init(Player player, InventoryContents contents) {
        WereWolfAPI game = JavaPlugin.getPlugin(Main.class).getWereWolfAPI();
        contents.set(0, 0, ClickableItem.of(
                new ItemBuilder(UniversalMaterial.COMPASS.getType())
                        .setDisplayName(game.translate("werewolf.menus.return"))
                        .build(),
                e -> AdvancedSettingsGUI.INVENTORY.open(player)));
    }

    @Override
    public void update(Player player, InventoryContents contents) {
        WereWolfAPI game = JavaPlugin.getPlugin(Main.class).getWereWolfAPI();
        CustomEffectListener listener = CustomEffectListener.get(game);
        if (listener == null) {
            return;
        }

        List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        ClickableItem[] items = new ClickableItem[online.size()];

        for (int i = 0; i < online.size(); i++) {
            Player target = online.get(i);
            UUID targetUuid = target.getUniqueId();
            ItemStack skull = UniversalMaterial.PLAYER_HEAD.getStack();
            if (skull.getItemMeta() instanceof SkullMeta) {
                SkullMeta meta = (SkullMeta) skull.getItemMeta();
                VersionUtils.getVersionUtils().setSkullOwner(meta, target, target.getName());
                skull.setItemMeta(meta);
            }
            double strength = listener.getEffectPercent(targetUuid, CustomEffectType.STRENGTH);
            double resistance = listener.getEffectPercent(targetUuid, CustomEffectType.RESISTANCE);
            double speed = listener.getEffectPercent(targetUuid, CustomEffectType.SPEED);
            List<String> lore = Arrays.asList(
                    game.translate("werewolf.menus.custom_effects.strength",
                            Formatter.format("&percent&", FORMAT.format(strength) + "%"),
                            Formatter.format("&level&", FORMAT.format(toLevel(game, CustomEffectType.STRENGTH, strength)))),
                    game.translate("werewolf.menus.custom_effects.resistance",
                            Formatter.format("&percent&", FORMAT.format(resistance) + "%"),
                            Formatter.format("&level&", FORMAT.format(toLevel(game, CustomEffectType.RESISTANCE, resistance)))),
                    game.translate("werewolf.menus.custom_effects.speed",
                            Formatter.format("&percent&", FORMAT.format(speed) + "%"),
                            Formatter.format("&level&", FORMAT.format(toLevel(game, CustomEffectType.SPEED, speed))))
            );
            items[i] = ClickableItem.of(
                    new ItemBuilder(skull)
                            .setDisplayName(game.translate("werewolf.menus.custom_effects.player",
                                    Formatter.player(target.getName())))
                            .setLore(lore)
                            .build(),
                    e -> openPlayerEditor(targetUuid, target.getName()).open(player));
        }

        Pagination pagination = contents.pagination();
        pagination.setItems(items);
        pagination.setItemsPerPage(27);
        pagination.addToIterator(contents.newIterator(SlotIterator.Type.HORIZONTAL, 1, 0));

        if (!pagination.isFirst()) {
            contents.set(0, 3, ClickableItem.of(
                    new ItemBuilder(Material.ARROW).setDisplayName(game.translate("werewolf.menus.previous")).build(),
                    e -> INVENTORY.open(player, pagination.previous().getPage())));
        }
        if (!pagination.isLast()) {
            contents.set(0, 5, ClickableItem.of(
                    new ItemBuilder(Material.ARROW).setDisplayName(game.translate("werewolf.menus.next")).build(),
                    e -> INVENTORY.open(player, pagination.next().getPage())));
        }
    }

    private static SmartInventory openPlayerEditor(UUID targetUuid, String targetName) {
        return SmartInventory.builder()
                .id("customEffects_" + targetUuid)
                .manager(JavaPlugin.getPlugin(Main.class).getInvManager())
                .provider(new PlayerEditor(targetUuid, targetName))
                .size(1, 9)
                .title(JavaPlugin.getPlugin(Main.class).getWereWolfAPI().translate(
                        "werewolf.menus.custom_effects.player", Formatter.player(targetName)))
                .closeable(true)
                .build();
    }

    private static double toLevel(WereWolfAPI game, CustomEffectType type, double percent) {
        double base = getBaseRate(game, type);
        return base == 0 ? 0 : percent / base;
    }

    private static double getBaseRate(WereWolfAPI game, CustomEffectType type) {
        switch (type) {
            case STRENGTH:
                return game.getConfig().getStrengthRate();
            case RESISTANCE:
                return game.getConfig().getResistanceRate();
            case SPEED:
            default:
                return SPEED_LEVEL_PERCENT;
        }
    }

    private static class PlayerEditor implements InventoryProvider {

        private final UUID targetUuid;
        private final String targetName;

        private PlayerEditor(UUID targetUuid, String targetName) {
            this.targetUuid = targetUuid;
            this.targetName = targetName;
        }

        @Override
        public void init(Player player, InventoryContents contents) {
            WereWolfAPI game = JavaPlugin.getPlugin(Main.class).getWereWolfAPI();
            contents.set(0, 0, ClickableItem.of(
                    new ItemBuilder(UniversalMaterial.COMPASS.getType())
                            .setDisplayName(game.translate("werewolf.menus.return"))
                            .build(),
                    e -> INVENTORY.open(player)));
        }

        @Override
        public void update(Player player, InventoryContents contents) {
            WereWolfAPI game = JavaPlugin.getPlugin(Main.class).getWereWolfAPI();
            CustomEffectListener listener = CustomEffectListener.get(game);
            if (listener == null) {
                return;
            }

            List<String> lore = Arrays.asList(
                    game.translate("werewolf.menus.custom_effects.left"),
                    game.translate("werewolf.menus.custom_effects.right"),
                    game.translate("werewolf.menus.custom_effects.shift")
            );

            setEffectSlot(contents, game, listener, 2, Material.BLAZE_POWDER, CustomEffectType.STRENGTH,
                    "werewolf.menus.custom_effects.strength", lore);
            setEffectSlot(contents, game, listener, 4, Material.IRON_CHESTPLATE, CustomEffectType.RESISTANCE,
                    "werewolf.menus.custom_effects.resistance", lore);
            setEffectSlot(contents, game, listener, 6, Material.SUGAR, CustomEffectType.SPEED,
                    "werewolf.menus.custom_effects.speed", lore);

            contents.set(0, 8, ClickableItem.of(
                    new ItemBuilder(Material.BARRIER)
                            .setDisplayName(game.translate("werewolf.menus.custom_effects.clear",
                                    Formatter.player(targetName)))
                            .build(),
                    e -> {
                        listener.clearEffects(targetUuid);
                        update(player, contents);
                    }));
        }

        private void setEffectSlot(InventoryContents contents, WereWolfAPI game, CustomEffectListener listener,
                                   int col, Material material, CustomEffectType type,
                                   String key, List<String> lore) {
            double current = listener.getEffectPercent(targetUuid, type);
            String title = game.translate(key,
                    Formatter.format("&percent&", FORMAT.format(current) + "%"),
                    Formatter.format("&level&", FORMAT.format(toLevel(game, type, current))));

            contents.set(0, col, ClickableItem.of(
                    new ItemBuilder(material)
                            .setDisplayName(title)
                            .setLore(lore)
                            .build(),
                    e -> {
                        double step = e.isShiftClick() ? 1.0 : 5.0;
                        double next = e.isLeftClick() ? current + step : current - step;
                        if (Math.abs(next) < 0.01) {
                            next = 0.0;
                        }
                        if (type == CustomEffectType.RESISTANCE) {
                            next = Math.max(0.0, Math.min(100.0, next));
                        } else if (type == CustomEffectType.SPEED) {
                            next = Math.max(-90.0, Math.min(400.0, next));
                        } else {
                            next = Math.max(0.0, Math.min(400.0, next));
                        }
                        listener.setEffect(targetUuid, type, next, 0);
                        setEffectSlot(contents, game, listener, col, material, type, key, lore);
                    }));
        }
    }
}
