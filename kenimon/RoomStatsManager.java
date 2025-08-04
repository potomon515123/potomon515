package mp.kenimon;

import org.bukkit.entity.Player;
import java.util.*;

public class RoomStatsManager {

    private static RoomStatsDB db;
    private static ZonePlugin plugin;

    public static void init(ZonePlugin p) {
        plugin = p;
        db = new RoomStatsDB(plugin);
    }

    // Constantes para tipos de room
    public static final String ROOM_TYPE_NORMAL = "normal";
    public static final String ROOM_TYPE_CLAN = "clan";

    /**
     * Registra una victoria para un jugador
     */
    public static void recordWin(Player player, String roomName, String roomType, Player opponent) {
        if (player == null || roomName == null || roomType == null) return;

        UUID opponentUuid = opponent != null ? opponent.getUniqueId() : null;
        String opponentName = opponent != null ? opponent.getName() : "desconocido";

        db.recordRoomResult(
                player.getUniqueId(),
                roomName,
                roomType,
                true, // isWin = true
                opponentUuid,
                opponentName
        );
    }

    /**
     * Registra una derrota para un jugador
     */
    public static void recordLoss(Player player, String roomName, String roomType, Player opponent) {
        if (player == null || roomName == null || roomType == null) return;

        UUID opponentUuid = opponent != null ? opponent.getUniqueId() : null;
        String opponentName = opponent != null ? opponent.getName() : "desconocido";

        db.recordRoomResult(
                player.getUniqueId(),
                roomName,
                roomType,
                false, // isWin = false
                opponentUuid,
                opponentName
        );
    }

    /**
     * Registra una kill en un tipo específico de room
     */
    public static void recordKill(Player killer, String roomType) {
        if (killer == null || roomType == null) return;
        db.recordKill(killer.getUniqueId(), roomType);
    }

    /**
     * Registra una muerte en un tipo específico de room
     */
    public static void recordDeath(Player victim, String roomType) {
        if (victim == null || roomType == null) return;
        db.recordDeath(victim.getUniqueId(), roomType);
    }

    /**
     * Obtiene el número de victorias de un jugador en rooms normales
     */
    public static int getNormalRoomWins(UUID playerUUID) {
        return db.getWins(playerUUID, ROOM_TYPE_NORMAL);
    }

    /**
     * Obtiene el número de victorias de un jugador en rooms de clanes
     */
    public static int getClanRoomWins(UUID playerUUID) {
        return db.getWins(playerUUID, ROOM_TYPE_CLAN);
    }

    /**
     * Obtiene el número de derrotas de un jugador en rooms normales
     */
    public static int getNormalRoomLosses(UUID playerUUID) {
        return db.getLosses(playerUUID, ROOM_TYPE_NORMAL);
    }

    /**
     * Obtiene el número de derrotas de un jugador en rooms de clanes
     */
    public static int getClanRoomLosses(UUID playerUUID) {
        return db.getLosses(playerUUID, ROOM_TYPE_CLAN);
    }

    /**
     * Obtiene el número de kills de un jugador en rooms normales
     */
    public static int getNormalRoomKills(UUID playerUUID) {
        return db.getKills(playerUUID, ROOM_TYPE_NORMAL);
    }

    /**
     * Obtiene el número de kills de un jugador en rooms de clanes
     */
    public static int getClanRoomKills(UUID playerUUID) {
        return db.getKills(playerUUID, ROOM_TYPE_CLAN);
    }

    /**
     * Obtiene el número de muertes de un jugador en rooms normales
     */
    public static int getNormalRoomDeaths(UUID playerUUID) {
        return db.getDeaths(playerUUID, ROOM_TYPE_NORMAL);
    }

    /**
     * Obtiene el número de muertes de un jugador en rooms de clanes
     */
    public static int getClanRoomDeaths(UUID playerUUID) {
        return db.getDeaths(playerUUID, ROOM_TYPE_CLAN);
    }

    /**
     * Obtiene el top de victorias en rooms normales
     */
    public static List<Map.Entry<UUID, Integer>> getTopNormalRoomWins(int limit) {
        return db.getTopWins(ROOM_TYPE_NORMAL, limit);
    }

    /**
     * Obtiene el top de victorias en rooms de clanes
     */
    public static List<Map.Entry<UUID, Integer>> getTopClanRoomWins(int limit) {
        return db.getTopWins(ROOM_TYPE_CLAN, limit);
    }

    /**
     * Obtiene el top de kills en rooms normales
     */
    public static List<Map.Entry<UUID, Integer>> getTopNormalRoomKills(int limit) {
        return db.getTopKills(ROOM_TYPE_NORMAL, limit);
    }

    /**
     * Obtiene el top de kills en rooms de clanes
     */
    public static List<Map.Entry<UUID, Integer>> getTopClanRoomKills(int limit) {
        return db.getTopKills(ROOM_TYPE_CLAN, limit);
    }

    /**
     * Obtiene el top de muertes en rooms normales
     */
    public static List<Map.Entry<UUID, Integer>> getTopNormalRoomDeaths(int limit) {
        return db.getTopDeaths(ROOM_TYPE_NORMAL, limit);
    }

    /**
     * Obtiene el top de muertes en rooms de clanes
     */
    public static List<Map.Entry<UUID, Integer>> getTopClanRoomDeaths(int limit) {
        return db.getTopDeaths(ROOM_TYPE_CLAN, limit);
    }

    /**
     * Cierra la conexión de base de datos
     */
    public static void closeConnection() {
        if (db != null) {
            db.closeConnection();
        }
    }
}