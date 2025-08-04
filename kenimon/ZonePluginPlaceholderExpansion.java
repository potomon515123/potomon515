package mp.kenimon;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public class ZonePluginPlaceholderExpansion extends PlaceholderExpansion {

    private final ZonePlugin plugin;

    public ZonePluginPlaceholderExpansion(ZonePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean register() {
        return super.register();
    }

    @Override
    public String getIdentifier() {
        return "zoneplugin";
    }

    @Override
    public String getAuthor() {
        return String.join(", ", plugin.getDescription().getAuthors());
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public String onRequest(OfflinePlayer player, String identifier) {
        if (player == null) {
            return "";
        }

        // --- ESTADÍSTICAS PERSONALES ---

        // Kills en rooms normales: %zoneplugin_myNormalKills%
        if (identifier.equalsIgnoreCase("myNormalKills")) {
            int kills = RoomStatsManager.getNormalRoomKills(player.getUniqueId());
            String format = plugin.getMessage("placeholder.normalKillFormat");
            return format.replace("{kills}", String.valueOf(kills));
        }

        // Kills en rooms de clanes: %zoneplugin_myClanKills%
        if (identifier.equalsIgnoreCase("myClanKills")) {
            int kills = RoomStatsManager.getClanRoomKills(player.getUniqueId());
            String format = plugin.getMessage("placeholder.clanKillFormat");
            return format.replace("{kills}", String.valueOf(kills));
        }

        // Muertes en rooms normales: %zoneplugin_myNormalDeaths%
        if (identifier.equalsIgnoreCase("myNormalDeaths")) {
            int deaths = RoomStatsManager.getNormalRoomDeaths(player.getUniqueId());
            String format = plugin.getMessage("placeholder.normalDeathFormat");
            return format.replace("{deaths}", String.valueOf(deaths));
        }

        // Muertes en rooms de clanes: %zoneplugin_myClanDeaths%
        if (identifier.equalsIgnoreCase("myClanDeaths")) {
            int deaths = RoomStatsManager.getClanRoomDeaths(player.getUniqueId());
            String format = plugin.getMessage("placeholder.clanDeathFormat");
            return format.replace("{deaths}", String.valueOf(deaths));
        }

        // Victorias en rooms normales: %zoneplugin_myNormalWins%
        if (identifier.equalsIgnoreCase("myNormalWins")) {
            int wins = RoomStatsManager.getNormalRoomWins(player.getUniqueId());
            String format = plugin.getMessage("placeholder.normalWinFormat");
            return format.replace("{wins}", String.valueOf(wins));
        }

        // Victorias en rooms de clanes: %zoneplugin_myClanWins%
        if (identifier.equalsIgnoreCase("myClanWins")) {
            int wins = RoomStatsManager.getClanRoomWins(player.getUniqueId());
            String format = plugin.getMessage("placeholder.clanWinFormat");
            return format.replace("{wins}", String.valueOf(wins));
        }

        // Derrotas en rooms normales: %zoneplugin_myNormalLosses%
        if (identifier.equalsIgnoreCase("myNormalLosses")) {
            int losses = RoomStatsManager.getNormalRoomLosses(player.getUniqueId());
            String format = plugin.getMessage("placeholder.normalLossFormat");
            return format.replace("{losses}", String.valueOf(losses));
        }

        // Derrotas en rooms de clanes: %zoneplugin_myClanLosses%
        if (identifier.equalsIgnoreCase("myClanLosses")) {
            int losses = RoomStatsManager.getClanRoomLosses(player.getUniqueId());
            String format = plugin.getMessage("placeholder.clanLossFormat");
            return format.replace("{losses}", String.valueOf(losses));
        }

        // --- RANKINGS GLOBALES ---

        // Top victorias en rooms normales: %zoneplugin_top_normal_wins_1% ... %zoneplugin_top_normal_wins_10%
        if (identifier.toLowerCase().startsWith("top_normal_wins_")) {
            try {
                int position = Integer.parseInt(identifier.split("_")[3]) - 1;
                if (position < 0 || position >= 10) return plugin.getMessage("placeholder.naValue");

                List<Map.Entry<UUID, Integer>> topWins = RoomStatsManager.getTopNormalRoomWins(10);
                if (position < topWins.size()) {
                    Map.Entry<UUID, Integer> entry = topWins.get(position);
                    OfflinePlayer topPlayer = Bukkit.getOfflinePlayer(entry.getKey());
                    String playerName = topPlayer.getName() == null ? "???" : topPlayer.getName();
                    int wins = entry.getValue();

                    String format = plugin.getMessage("placeholder.topNormalWinsFormat");
                    format = format.replace("{player}", playerName);
                    format = format.replace("{wins}", String.valueOf(wins));
                    format = format.replace("{position}", String.valueOf(position + 1));
                    return format;
                } else {
                    return plugin.getMessage("placeholder.naValue");
                }
            } catch (Exception e) {
                return plugin.getMessage("placeholder.naValue");
            }
        }

        // Top victorias en rooms de clanes: %zoneplugin_top_clan_wins_1% ... %zoneplugin_top_clan_wins_10%
        if (identifier.toLowerCase().startsWith("top_clan_wins_")) {
            try {
                int position = Integer.parseInt(identifier.split("_")[3]) - 1;
                if (position < 0 || position >= 10) return plugin.getMessage("placeholder.naValue");

                List<Map.Entry<UUID, Integer>> topWins = RoomStatsManager.getTopClanRoomWins(10);
                if (position < topWins.size()) {
                    Map.Entry<UUID, Integer> entry = topWins.get(position);
                    OfflinePlayer topPlayer = Bukkit.getOfflinePlayer(entry.getKey());
                    String playerName = topPlayer.getName() == null ? "???" : topPlayer.getName();
                    int wins = entry.getValue();

                    String format = plugin.getMessage("placeholder.topClanWinsFormat");
                    format = format.replace("{player}", playerName);
                    format = format.replace("{wins}", String.valueOf(wins));
                    format = format.replace("{position}", String.valueOf(position + 1));
                    return format;
                } else {
                    return plugin.getMessage("placeholder.naValue");
                }
            } catch (Exception e) {
                return plugin.getMessage("placeholder.naValue");
            }
        }

        // Top kills en rooms normales: %zoneplugin_top_normal_kills_1% ... %zoneplugin_top_normal_kills_10%
        if (identifier.toLowerCase().startsWith("top_normal_kills_")) {
            try {
                int position = Integer.parseInt(identifier.split("_")[3]) - 1;
                if (position < 0 || position >= 10) return plugin.getMessage("placeholder.naValue");

                List<Map.Entry<UUID, Integer>> topKills = RoomStatsManager.getTopNormalRoomKills(10);
                if (position < topKills.size()) {
                    Map.Entry<UUID, Integer> entry = topKills.get(position);
                    OfflinePlayer topPlayer = Bukkit.getOfflinePlayer(entry.getKey());
                    String playerName = topPlayer.getName() == null ? "???" : topPlayer.getName();
                    int kills = entry.getValue();

                    String format = plugin.getMessage("placeholder.topNormalKillsFormat");
                    format = format.replace("{player}", playerName);
                    format = format.replace("{kills}", String.valueOf(kills));
                    format = format.replace("{position}", String.valueOf(position + 1));
                    return format;
                } else {
                    return plugin.getMessage("placeholder.naValue");
                }
            } catch (Exception e) {
                return plugin.getMessage("placeholder.naValue");
            }
        }

        // Top kills en rooms de clanes: %zoneplugin_top_clan_kills_1% ... %zoneplugin_top_clan_kills_10%
        if (identifier.toLowerCase().startsWith("top_clan_kills_")) {
            try {
                int position = Integer.parseInt(identifier.split("_")[3]) - 1;
                if (position < 0 || position >= 10) return plugin.getMessage("placeholder.naValue");

                List<Map.Entry<UUID, Integer>> topKills = RoomStatsManager.getTopClanRoomKills(10);
                if (position < topKills.size()) {
                    Map.Entry<UUID, Integer> entry = topKills.get(position);
                    OfflinePlayer topPlayer = Bukkit.getOfflinePlayer(entry.getKey());
                    String playerName = topPlayer.getName() == null ? "???" : topPlayer.getName();
                    int kills = entry.getValue();

                    String format = plugin.getMessage("placeholder.topClanKillsFormat");
                    format = format.replace("{player}", playerName);
                    format = format.replace("{kills}", String.valueOf(kills));
                    format = format.replace("{position}", String.valueOf(position + 1));
                    return format;
                } else {
                    return plugin.getMessage("placeholder.naValue");
                }
            } catch (Exception e) {
                return plugin.getMessage("placeholder.naValue");
            }
        }

        // Top muertes en rooms normales: %zoneplugin_top_normal_deaths_1% ... %zoneplugin_top_normal_deaths_10%
        if (identifier.toLowerCase().startsWith("top_normal_deaths_")) {
            try {
                int position = Integer.parseInt(identifier.split("_")[3]) - 1;
                if (position < 0 || position >= 10) return plugin.getMessage("placeholder.naValue");

                List<Map.Entry<UUID, Integer>> topDeaths = RoomStatsManager.getTopNormalRoomDeaths(10);
                if (position < topDeaths.size()) {
                    Map.Entry<UUID, Integer> entry = topDeaths.get(position);
                    OfflinePlayer topPlayer = Bukkit.getOfflinePlayer(entry.getKey());
                    String playerName = topPlayer.getName() == null ? "???" : topPlayer.getName();
                    int deaths = entry.getValue();

                    String format = plugin.getMessage("placeholder.topNormalDeathsFormat");
                    format = format.replace("{player}", playerName);
                    format = format.replace("{deaths}", String.valueOf(deaths));
                    format = format.replace("{position}", String.valueOf(position + 1));
                    return format;
                } else {
                    return plugin.getMessage("placeholder.naValue");
                }
            } catch (Exception e) {
                return plugin.getMessage("placeholder.naValue");
            }
        }

        // Top muertes en rooms de clanes: %zoneplugin_top_clan_deaths_1% ... %zoneplugin_top_clan_deaths_10%
        if (identifier.toLowerCase().startsWith("top_clan_deaths_")) {
            try {
                int position = Integer.parseInt(identifier.split("_")[3]) - 1;
                if (position < 0 || position >= 10) return plugin.getMessage("placeholder.naValue");

                List<Map.Entry<UUID, Integer>> topDeaths = RoomStatsManager.getTopClanRoomDeaths(10);
                if (position < topDeaths.size()) {
                    Map.Entry<UUID, Integer> entry = topDeaths.get(position);
                    OfflinePlayer topPlayer = Bukkit.getOfflinePlayer(entry.getKey());
                    String playerName = topPlayer.getName() == null ? "???" : topPlayer.getName();
                    int deaths = entry.getValue();

                    String format = plugin.getMessage("placeholder.topClanDeathsFormat");
                    format = format.replace("{player}", playerName);
                    format = format.replace("{deaths}", String.valueOf(deaths));
                    format = format.replace("{position}", String.valueOf(position + 1));
                    return format;
                } else {
                    return plugin.getMessage("placeholder.naValue");
                }
            } catch (Exception e) {
                return plugin.getMessage("placeholder.naValue");
            }
        }

        return null;
    }
}