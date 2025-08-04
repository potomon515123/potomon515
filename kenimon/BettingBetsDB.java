package mp.kenimon;

import org.bukkit.inventory.ItemStack;
import java.sql.*;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Clase adaptadora para mantener compatibilidad con el código existente.
 * Ahora delega todas las operaciones a DatabaseManager.
 */
public class BettingBetsDB {

    private final ZonePlugin plugin;
    private final DatabaseManager databaseManager;

    public BettingBetsDB(ZonePlugin plugin) {
        this.plugin = plugin;
        this.databaseManager = plugin.getDatabaseManager();
    }

    // Para compatibilidad, no hacer nada
    private void initializeDatabase() {}

    // Método para asegurar que la conexión está activa
    private boolean checkConnection() {
        return databaseManager.isConnectionValid();
    }

    public void setBet(String panelKey, String playerUUID, int slot, ItemStack item, int team, String targetPlayerName) {
        databaseManager.setBet(panelKey, playerUUID, slot, item, team, targetPlayerName);
    }

    public void setBet(String panelKey, String playerUUID, int slot, ItemStack item) {
        databaseManager.setBet(panelKey, playerUUID, slot, item);
    }

    public void setTargetPlayerName(String panelKey, String playerUUID, String targetPlayerName) {
        databaseManager.setTargetPlayerName(panelKey, playerUUID, targetPlayerName);
    }

    public void setTeam(String panelKey, String playerUUID, int team) {
        databaseManager.setTeam(panelKey, playerUUID, team);
    }

    public BetData getBet(String panelKey, String playerUUID) {
        return databaseManager.getBet(panelKey, playerUUID);
    }

    public Map<String, BetData> getAllBets(String panelKey) {
        return databaseManager.getAllBets(panelKey);
    }

    public Map<String, BetData> getBetsByTeam(String panelKey, int team) {
        return databaseManager.getBetsByTeam(panelKey, team);
    }

    public Map<String, BetData> getBetsByPlayerName(String panelKey, String targetPlayerName) {
        return databaseManager.getBetsByPlayerName(panelKey, targetPlayerName);
    }

    public void removeBet(String panelKey, String playerUUID) {
        databaseManager.removeBet(panelKey, playerUUID);
    }

    public void clearBets(String panelKey) {
        databaseManager.clearBets(panelKey);
    }

    public boolean hasBets(String panelKey) {
        return databaseManager.hasBets(panelKey);
    }

    public void closeConnection() {
        // No hacer nada, la conexión se gestiona centralmente
    }

    // Clase de datos
    public static class BetData {
        public final int slot;
        public final ItemStack item;
        public final int team;
        public final String targetPlayerName;

        // Constructor original para compatibilidad
        public BetData(int slot, ItemStack item) {
            this.slot = slot;
            this.item = item;
            this.team = -1;
            this.targetPlayerName = null;
        }

        // Constructor completo
        public BetData(int slot, ItemStack item, int team, String targetPlayerName) {
            this.slot = slot;
            this.item = item;
            this.team = team;
            this.targetPlayerName = targetPlayerName;
        }
    }

    // Métodos estáticos
    public static ItemStack deserializeItemStack(String serialized) {
        return DatabaseManager.deserializeItemStack(serialized);
    }

    public static String serializeItemStack(ItemStack item) {
        return DatabaseManager.serializeItemStack(item);
    }
}