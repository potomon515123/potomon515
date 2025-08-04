package mp.kenimon;

import java.util.Map;
import java.util.UUID;

public class RoomKillsManager {

    private static RoomKillsDB db;

    public static void init(ZonePlugin plugin) {
        db = new RoomKillsDB(plugin);
    }

    public static void addKill(UUID playerId) {
        db.addKill(playerId);
    }

    public static int getRoomKills(UUID playerId) {
        return db.getKills(playerId);
    }

    public static Map<UUID, Integer> getAllRoomKills() {
        return db.getAllKills();
    }
}
