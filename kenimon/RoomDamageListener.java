package mp.kenimon;

import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import java.util.HashMap;
import java.util.Map;

public class RoomDamageListener implements Listener {

    private final ZonePlugin plugin;

    public RoomDamageListener(ZonePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        // BUGFIX: Validaciones NPE críticas
        if (event == null || event.getEntity() == null || event.getDamager() == null) {
            return;
        }
        
        if (!(event.getEntity() instanceof Player) || !(event.getDamager() instanceof Player)) {
            return;
        }

        Player victim = (Player) event.getEntity();
        Player attacker = (Player) event.getDamager();
        
        // BUGFIX: Validar que los jugadores no sean null
        if (victim == null || attacker == null || plugin == null) {
            return;
        }

        // BUGFIX: Verificar si la víctima está en una room con validaciones
        Zone victimZone = null;
        try {
            if (plugin.getZones() != null && victim.getLocation() != null) {
                for (Zone zone : plugin.getZones().values()) {
                    if (zone != null && zone.isInZone(victim.getLocation())) {
                        victimZone = zone;
                        break;
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Error verificando zona de víctima: " + e.getMessage());
            return;
        }

        // Si la víctima está en una room
        if (victimZone != null) {
            // BUGFIX: Verificar si el atacante está en la misma room con validaciones
            try {
                if (attacker.getLocation() != null && victimZone.isInZone(attacker.getLocation())) {
                    // BUGFIX: Verificar que la room tenga nombre válido
                    String roomName = victimZone.getName();
                    if (roomName == null || roomName.trim().isEmpty()) {
                        plugin.getLogger().warning("Room sin nombre válido detectada");
                        return;
                    }
                    
                    String roomMode = plugin.getConfig().getString("zones." + roomName + ".roomMode", "traditional");

                if (!isRoomComplete(victimZone, roomMode) && !victimZone.isBarrierActive()) {
                    event.setCancelled(true);
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("current", String.valueOf(victimZone.getPlayersInZone().size()));

                    // BUGFIX: Usar método utilitario para consistencia
                    int required = RoomUtils.getRequiredPlayersForMode(roomMode);

                    placeholders.put("required", String.valueOf(required));
                    attacker.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            plugin.getMessage("pvpBlockedUntilFull", placeholders)));
                    return;
                }

                    // BUGFIX: Si la room está lista, registrar daño de manera segura
                    try {
                        if (attacker.getUniqueId() != null && victim.getUniqueId() != null) {
                            victimZone.registerCombatDamage(attacker.getUniqueId(), victim.getUniqueId());
                        }
                    } catch (Exception e) {
                        plugin.getLogger().warning("Error registrando daño de combate: " + e.getMessage());
                    }
                }
                // Si el atacante no está en la misma room, cancelar daño
                else {
                    event.setCancelled(true);
                    Map<String, String> placeholders = new HashMap<>();
                    attacker.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            plugin.getMessage("cannotAttackInRoom", placeholders)));
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Error verificando ubicación de atacante: " + e.getMessage());
                event.setCancelled(true);
            }
        }
    }

    /**
     * BUGFIX: Verifica si una room está completa basándose en su modo - Usa clase utilitaria
     * @deprecated Use RoomUtils.isRoomComplete() instead
     */
    @Deprecated
    private boolean isRoomComplete(Zone zone, String roomMode) {
        return RoomUtils.isRoomComplete(zone, roomMode, plugin);
    }
}