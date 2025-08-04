package mp.kenimon;

/**
 * BUGFIX: Clase utilitaria para centralizar lógica común de rooms
 * Evita duplicación de código entre diferentes listeners
 */
public class RoomUtils {
    
    /**
     * Verifica si una room está completa basándose en su modo
     * BUGFIX: Lógica centralizada para evitar inconsistencias
     * NOTE: 2v2/4v4 rooms are now handled by NormalTeamRoom class
     */
    public static boolean isRoomComplete(Zone zone, String roomMode, ZonePlugin plugin) {
        // BUGFIX: Validar parámetros
        if (zone == null || roomMode == null) {
            return false;
        }
        
        try {
            int playerCount = zone.getPlayersInZone().size();

            switch (roomMode) {
                case "traditional": // Traditional 1v1 rooms only
                    return playerCount >= 2;
                case "normal_2v2": // These are now handled by NormalTeamRoom
                case "normal_4v4": // These are now handled by NormalTeamRoom
                    // For compatibility, redirect to NormalTeamRoom if available
                    if (plugin != null) {
                        NormalTeamRoom teamRoom = plugin.getNormalTeamRooms().get(zone.getName());
                        if (teamRoom != null) {
                            return teamRoom.isReadyForBattle();
                        }
                    }
                    // Fallback for migration period
                    return roomMode.equals("normal_2v2") ? playerCount >= 4 : playerCount >= 8;
                default:
                    return playerCount >= zone.getAllowedPlayers();
            }
        } catch (Exception e) {
            if (plugin != null) {
                plugin.getLogger().warning("Error verificando si room está completa: " + e.getMessage());
            }
            return false;
        }
    }
    
    /**
     * Obtiene el número de jugadores requeridos para una room según su modo
     * BUGFIX: Método utilitario para mensajes consistentes
     * NOTE: 2v2/4v4 numbers are now managed by NormalTeamRoom.RoomMode
     */
    public static int getRequiredPlayersForMode(String roomMode) {
        if (roomMode == null) return 2;
        
        switch (roomMode) {
            case "normal_2v2":
                return NormalTeamRoom.RoomMode.NORMAL_2V2.getMaxTotal();
            case "normal_4v4":
                return NormalTeamRoom.RoomMode.NORMAL_4V4.getMaxTotal();
            case "traditional":
            default:
                return 2;
        }
    }
    
    /**
     * Determina el modo de room basándose en la configuración
     * BUGFIX: Método utilitario para obtener modo de manera consistente
     */
    public static String getRoomMode(String roomName, ZonePlugin plugin) {
        if (plugin == null || roomName == null) {
            return "traditional";
        }
        
        return plugin.getConfig().getString("zones." + roomName + ".roomMode", "traditional");
    }
    
    /**
     * Verifica si una room de clanes está completa
     * BUGFIX: Método específico para rooms de clanes
     */
    public static boolean isClanRoomComplete(ClanDuelRoom room) {
        if (room == null) return false;
        
        try {
            return room.readyForBarrier();
        } catch (Exception e) {
            return false;
        }
    }
}