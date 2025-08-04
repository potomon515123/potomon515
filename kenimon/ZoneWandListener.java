package mp.kenimon;

import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public class ZoneWandListener implements Listener {

    private final ZonePlugin plugin;
    private final ZoneWand zoneWand;

    public ZoneWandListener(ZonePlugin plugin, ZoneWand zoneWand) {
        this.plugin = plugin;
        this.zoneWand = zoneWand;
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        // Evitar procesamiento doble en versiones nuevas de Bukkit/Spigot
        if (event.getHand() != null && event.getHand() != EquipmentSlot.HAND) {
            return;
        }

        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItemInMainHand();

        // Verificar si es el hacha creadora de zonas
        if (!zoneWand.isZoneWand(item)) {
            return;
        }

        // Si se cancela, evita la interacción normal con bloques
        event.setCancelled(true);

        Action action = event.getAction();

        if (action == Action.LEFT_CLICK_BLOCK) {
            // Establecer primer punto según el modo
            zoneWand.setPoint(player, event.getClickedBlock().getLocation(), true);
        } else if (action == Action.RIGHT_CLICK_BLOCK) {
            // Establecer segundo punto según el modo
            zoneWand.setPoint(player, event.getClickedBlock().getLocation(), false);
        } else if (action == Action.LEFT_CLICK_AIR || action == Action.RIGHT_CLICK_AIR) {
            // BUGFIX: Eliminar mensaje directo - solo deben aparecer los mensajes del ZoneWand
            // El usuario solo quiere los mensajes manejados por el MessageManager del ZoneWand
        }
    }
}
