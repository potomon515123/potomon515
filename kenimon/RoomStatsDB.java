package mp.kenimon;

import java.util.*;

/**
 * Clase adaptadora para mantener compatibilidad con el código existente.
 * Ahora delega todas las operaciones a DatabaseManager.
 */
public class RoomStatsDB {

    private final ZonePlugin plugin;
    private final DatabaseManager databaseManager;

    public RoomStatsDB(ZonePlugin plugin) {
        this.plugin = plugin;
        this.databaseManager = plugin.getDatabaseManager();
    }

    // Método adaptador para mantener compatibilidad
    public void recordRoomResult(UUID playerUUID, String roomName, String roomType,
                                 boolean isWin, UUID opponentUUID, String opponentName) {
        databaseManager.recordRoomResult(playerUUID, roomName, roomType, isWin, opponentUUID, opponentName);
    }

    // Método adaptador para mantener compatibilidad
    public void recordKill(UUID killerUUID, String roomType) {
        databaseManager.recordKill(killerUUID, roomType);
    }

    // Método adaptador para mantener compatibilidad
    public void recordDeath(UUID victimUUID, String roomType) {
        databaseManager.recordDeath(victimUUID, roomType);
    }

    // Método adaptador para mantener compatibilidad
    public int getWins(UUID playerUUID, String roomType) {
        return databaseManager.getWins(playerUUID, roomType);
    }

    // Método adaptador para mantener compatibilidad
    public int getLosses(UUID playerUUID, String roomType) {
        return databaseManager.getLosses(playerUUID, roomType);
    }

    // Método adaptador para mantener compatibilidad
    public int getKills(UUID playerUUID, String roomType) {
        return databaseManager.getKills(playerUUID, roomType);
    }

    // Método adaptador para mantener compatibilidad
    public int getDeaths(UUID playerUUID, String roomType) {
        return databaseManager.getDeaths(playerUUID, roomType);
    }

    // Método adaptador para mantener compatibilidad
    public List<Map.Entry<UUID, Integer>> getTopWins(String roomType, int limit) {
        return databaseManager.getTopWins(roomType, limit);
    }

    // Método adaptador para mantener compatibilidad
    public List<Map.Entry<UUID, Integer>> getTopKills(String roomType, int limit) {
        return databaseManager.getTopKills(roomType, limit);
    }

    // Método adaptador para mantener compatibilidad
    public List<Map.Entry<UUID, Integer>> getTopDeaths(String roomType, int limit) {
        return databaseManager.getTopDeaths(roomType, limit);
    }

    // Método adaptador para mantener compatibilidad
    public void closeConnection() {
        // No hacer nada, la conexión se gestiona centralmente
    }
}