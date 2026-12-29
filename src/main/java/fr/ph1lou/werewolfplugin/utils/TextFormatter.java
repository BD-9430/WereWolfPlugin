package fr.ph1lou.werewolfplugin.utils;

import fr.ph1lou.werewolfapi.utils.BukkitUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.ChatColor;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TextFormatter {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final boolean SUPPORTS_HEX = BukkitUtils.loadServerVersion() >= 16;
    private static final LegacyComponentSerializer LEGACY_SERIALIZER = SUPPORTS_HEX
            ? LegacyComponentSerializer.builder()
            .character('§')
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build()
            : LegacyComponentSerializer.legacySection();

    private static final Pattern AMPERSAND_HEX_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private static final Pattern MINIMESSAGE_TAG_PATTERN = Pattern.compile(
            "</?(?:[a-zA-Z_][a-zA-Z0-9_-]*(?::[^<>]*)?|#[A-Fa-f0-9]{6})>");
    private static final Map<Character, String> LEGACY_TO_TAG = createLegacyTagMap();

    private TextFormatter() {
    }

    public static String format(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        String result = translateAmpersand(input);
        if (!MINIMESSAGE_TAG_PATTERN.matcher(result).find()) {
            return result;
        }
        String miniInput = convertSectionCodesToMiniMessage(result);
        try {
            Component component = MINI_MESSAGE.deserialize(miniInput);
            return LEGACY_SERIALIZER.serialize(component);
        } catch (RuntimeException ignored) {
            return result;
        }
    }

    private static String translateAmpersand(String input) {
        String text = input;
        if (text.indexOf('#') >= 0) {
            Matcher matcher = AMPERSAND_HEX_PATTERN.matcher(text);
            StringBuffer buffer = new StringBuffer();
            while (matcher.find()) {
                String hex = matcher.group(1);
                if (SUPPORTS_HEX) {
                    StringBuilder replacement = new StringBuilder("§x");
                    for (int i = 0; i < hex.length(); i++) {
                        replacement.append('§').append(Character.toLowerCase(hex.charAt(i)));
                    }
                    matcher.appendReplacement(buffer, replacement.toString());
                } else {
                    matcher.appendReplacement(buffer, Matcher.quoteReplacement("<#" + hex + ">"));
                }
            }
            matcher.appendTail(buffer);
            text = buffer.toString();
        }
        return text.indexOf('&') >= 0 ? ChatColor.translateAlternateColorCodes('&', text) : text;
    }

    private static String convertSectionCodesToMiniMessage(String input) {
        if (input.indexOf('§') < 0) {
            return input;
        }
        StringBuilder sb = new StringBuilder(input.length() + 16);
        int i = 0;
        int len = input.length();
        while (i < len) {
            char c = input.charAt(i);
            if (c == '§' && i + 1 < len) {
                char code = Character.toLowerCase(input.charAt(i + 1));
                if (code == 'x' && i + 13 < len) {
                    StringBuilder hex = new StringBuilder(6);
                    boolean valid = true;
                    for (int j = 2; j <= 12; j += 2) {
                        if (input.charAt(i + j) != '§') {
                            valid = false;
                            break;
                        }
                        hex.append(input.charAt(i + j + 1));
                    }
                    if (valid) {
                        sb.append("<#").append(hex).append('>');
                        i += 14;
                        continue;
                    }
                }
                String tag = LEGACY_TO_TAG.get(code);
                if (tag != null) {
                    sb.append(tag);
                    i += 2;
                    continue;
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    private static Map<Character, String> createLegacyTagMap() {
        Map<Character, String> map = new HashMap<>();
        map.put('0', "<reset><black>");
        map.put('1', "<reset><dark_blue>");
        map.put('2', "<reset><dark_green>");
        map.put('3', "<reset><dark_aqua>");
        map.put('4', "<reset><dark_red>");
        map.put('5', "<reset><dark_purple>");
        map.put('6', "<reset><gold>");
        map.put('7', "<reset><gray>");
        map.put('8', "<reset><dark_gray>");
        map.put('9', "<reset><blue>");
        map.put('a', "<reset><green>");
        map.put('b', "<reset><aqua>");
        map.put('c', "<reset><red>");
        map.put('d', "<reset><light_purple>");
        map.put('e', "<reset><yellow>");
        map.put('f', "<reset><white>");
        map.put('k', "<obfuscated>");
        map.put('l', "<bold>");
        map.put('m', "<strikethrough>");
        map.put('n', "<underlined>");
        map.put('o', "<italic>");
        map.put('r', "<reset>");
        return map;
    }
}
