package mp.kenimon;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Clase adaptadora para mantener compatibilidad con el código existente.
 * Ahora delega todas las operaciones a DatabaseManager.
 */
public class RoomKillsDB {

    private final ZonePlugin plugin;
    private final DatabaseManager databaseManager;

    public RoomKillsDB(ZonePlugin plugin) {
        this.plugin = plugin;
        this.databaseManager = plugin.getDatabaseManager();
    }

    // Método adaptador para mantener compatibilidad
    public int getKills(UUID uuid) {
        return databaseManager.getKills(uuid);
    }

    // Método adaptador para mantener compatibilidad
    public void addKill(UUID uuid) {
        databaseManager.addKill(uuid);
    }

    // Método adaptador para mantener compatibilidad
    public Map<UUID, Integer> getAllKills() {
        return databaseManager.getAllKills();
    }

    // Método adaptador para mantener compatibilidad
    public void closeConnection() {
        // No hacer nada, la conexión se gestiona centralmente
    }
}