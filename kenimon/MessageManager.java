package mp.kenimon;

import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.HashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sistema centralizado para manejo de mensajes con formato profesional.
 */
public class MessageManager {
    private final ZonePlugin plugin;
    private final String prefix;
    private final Pattern placeholderPattern = Pattern.compile("\\{([^}]+)\\}");

    // Colores predefinidos para diferentes tipos de mensajes
    private final String COLOR_SUCCESS = "#00E676"; // Verde brillante
    private final String COLOR_ERROR = "#FF3D00";   // Rojo brillante
    private final String COLOR_INFO = "#40C4FF";    // Azul claro
    private final String COLOR_WARN = "#FFAB00";    // Naranja
    private final String COLOR_HIGHLIGHT = "#E040FB"; // Púrpura

    public MessageManager(ZonePlugin plugin) {
        this.plugin = plugin;
        this.prefix = colorize("");
    }

    /**
     * Envía un mensaje de éxito al jugador
     */
    public void sendSuccess(Player player, String message, Map<String, String> placeholders) {
        player.sendMessage(colorize("&a✓ " + replacePlaceholders(message, placeholders)));
    }

    /**
     * Envía un mensaje de error al jugador
     */
    public void sendError(Player player, String message, Map<String, String> placeholders) {
        player.sendMessage(colorize("&c✗ " + replacePlaceholders(message, placeholders)));
    }

    /**
     * Envía un mensaje informativo al jugador
     */
    public void sendInfo(Player player, String message, Map<String, String> placeholders) {
        player.sendMessage(colorize("&b• " + replacePlaceholders(message, placeholders)));
    }

    /**
     * Envía un mensaje de advertencia al jugador
     */
    public void sendWarning(Player player, String message, Map<String, String> placeholders) {
        player.sendMessage(colorize("&e! " + replacePlaceholders(message, placeholders)));
    }

    /**
     * Envía un título a la pantalla del jugador
     */
    public void sendTitle(Player player, String title, String subtitle, int fadeIn, int stay, int fadeOut) {
        player.sendTitle(colorize(title), colorize(subtitle), fadeIn, stay, fadeOut);
    }

    /**
     * Envía una lista de mensajes formateados al jugador
     */
    public void sendList(Player player, String header, String[] items) {
        player.sendMessage(colorize("&b" + header + ":"));
        for (String item : items) {
            player.sendMessage(colorize("  &7- &f" + item));
        }
    }

    /**
     * Reemplaza los placeholders en un mensaje
     */
    private String replacePlaceholders(String message, Map<String, String> placeholders) {
        if (placeholders == null || placeholders.isEmpty()) {
            return message;
        }

        Matcher matcher = placeholderPattern.matcher(message);
        StringBuffer buffer = new StringBuffer();

        while (matcher.find()) {
            String placeholder = matcher.group(1);
            String value = placeholders.getOrDefault(placeholder, "{" + placeholder + "}");
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(value));
        }

        matcher.appendTail(buffer);
        return buffer.toString();
    }

    /**
     * Colorea un mensaje usando códigos de color
     */
    public String colorize(String message) {
        return ChatColor.translateAlternateColorCodes('&', message);
    }

    /**
     * Crea un mapa de placeholders
     */
    public static Map<String, String> placeholders() {
        return new HashMap<>();
    }
}