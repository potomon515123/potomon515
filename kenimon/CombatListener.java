package mp.kenimon;  // Ajusta al paquete correspondiente

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

import java.util.UUID;

public class CombatListener implements Listener {

    private final ZonePlugin plugin;
    private final BettingGUIListener bettingGUI;

    public CombatListener(ZonePlugin plugin, BettingGUIListener bettingGUI) {
        this.plugin = plugin;
        this.bettingGUI = bettingGUI;
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        // BUGFIX: Validaciones NPE críticas
        if (event == null) return;
        
        Player deadPlayer = event.getEntity();
        if (deadPlayer == null) return;
        
        UUID deadPlayerUUID = deadPlayer.getUniqueId();
        if (deadPlayerUUID == null) return;

        // BUGFIX: Validar que los objetos necesarios no sean null
        if (plugin == null || plugin.getPlayerZoneMap() == null) {
            plugin.getLogger().warning("Plugin o PlayerZoneMap es null en CombatListener");
            return;
        }

        // Buscar en qué zona estaba el jugador
        Zone zone = plugin.getPlayerZoneMap().get(deadPlayerUUID);
        if (zone != null) {
            // BUGFIX: Validar que bettingGUI no sea null y que la zona tenga nombre
            if (bettingGUI != null && zone.getName() != null) {
                try {
                    // Procesar el resultado del combate
                    bettingGUI.processRoomCombatResult(zone.getName(), deadPlayerUUID);
                } catch (Exception e) {
                    plugin.getLogger().warning("Error procesando resultado de combate: " + e.getMessage());
                }
            }

            // BUGFIX: Remover jugador de manera segura
            try {
                zone.removePlayer(deadPlayerUUID);
                plugin.getPlayerZoneMap().remove(deadPlayerUUID);
            } catch (Exception e) {
                plugin.getLogger().warning("Error removiendo jugador de zona: " + e.getMessage());
            }
        }
    }
}
