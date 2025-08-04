package mp.kenimon;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

public class BettingGUI implements CommandExecutor {

    private final ZonePlugin plugin;
    // Mapa para guardar el color asignado a cada room
    private static final Map<String, Material> roomShulkerColors = new java.util.HashMap<>();
    private final Random random = new Random();

    // Array de posibles shulker box de colores
    private final Material[] shulkerColors = {
            Material.PURPLE_SHULKER_BOX,
            Material.BLUE_SHULKER_BOX,
            Material.GREEN_SHULKER_BOX,
            Material.RED_SHULKER_BOX,
            Material.YELLOW_SHULKER_BOX
    };

    public BettingGUI(ZonePlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Ejecuta el comando /apostar mostrando un inventario con las rooms activas.
     */
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        // BUGFIX: Validaciones NPE críticas
        if (sender == null || command == null || plugin == null) {
            return true;
        }
        
        if (!(sender instanceof Player))
            return true;
        Player player = (Player) sender;
        
        if (player == null) return true;

        // BUGFIX: Filtrar rooms activas con validaciones NPE + RESTRICCIÓN SOLO 1v1
        Map<String, Zone> activeRooms = new HashMap<>();
        try {
            if (plugin.getZones() != null) {
                activeRooms = plugin.getZones().entrySet().stream()
                        .filter(e -> {
                            if (e == null || e.getValue() == null || e.getValue().getPlayers().isEmpty()) {
                                return false;
                            }
                            // BUGFIX CRÍTICO: Solo rooms tradicionales (1v1) pueden tener apuestas
                            String roomMode = plugin.getConfig().getString("zones." + e.getKey() + ".roomMode", "traditional");
                            return roomMode.equals("traditional");
                        })
                        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Error obteniendo rooms activas: " + e.getMessage());
            player.sendMessage(ChatColor.RED + "Error cargando rooms activas.");
            return true;
        }

        if (activeRooms.isEmpty()) {
            try {
                String message = plugin.getMessage("noActiveRooms");
                player.sendMessage(ChatColor.RED + (message != null ? message : "No hay rooms activas."));
            } catch (Exception e) {
                player.sendMessage(ChatColor.RED + "No hay rooms activas.");
            }
            return true;
        }

        // Cálculo dinámico del tamaño del inventario (filas de 9 slots)
        int roomsCount = activeRooms.size();
        int rowsNeeded = (int) Math.ceil(roomsCount / 9.0);
        // Limitar a un máximo de 6 filas (54 slots) – en caso de haber más, se podría implementar paginación
        if (rowsNeeded > 6) {
            rowsNeeded = 6;
            player.sendMessage(ChatColor.YELLOW + "Hay más rooms activas de las que se pueden mostrar. Mostrando las primeras 54.");
        }
        Inventory inv = Bukkit.createInventory(null, rowsNeeded * 9, ChatColor.AQUA + "Selecciona una Room para Apostar");

        int slot = 0;
        for (Map.Entry<String, Zone> entry : activeRooms.entrySet()) {
            try {
                if (slot >= inv.getSize()) break; // Solo se muestran las rooms que caben en el inventario
                
                // BUGFIX: Validar entry y sus componentes
                if (entry == null || entry.getKey() == null || entry.getValue() == null) {
                    continue;
                }
                
                String roomName = entry.getKey();
                Material shulker;
                
                if (roomShulkerColors.containsKey(roomName)) {
                    shulker = roomShulkerColors.get(roomName);
                } else {
                    shulker = shulkerColors[random.nextInt(shulkerColors.length)];
                    roomShulkerColors.put(roomName, shulker);
                }

                ItemStack item = new ItemStack(shulker);
                ItemMeta meta = item.getItemMeta();
                
                // BUGFIX: Validar que meta no sea null
                if (meta == null) {
                    plugin.getLogger().warning("ItemMeta es null para shulker box");
                    continue;
                }
                
                meta.setDisplayName(ChatColor.GREEN + "Room: " + roomName);
                
                // BUGFIX: Obtener players de manera segura
                int playerCount = 0;
                try {
                    playerCount = entry.getValue().getPlayers().size();
                } catch (Exception e) {
                    plugin.getLogger().warning("Error obteniendo jugadores de room " + roomName);
                }
                
                meta.setLore(java.util.Arrays.asList(ChatColor.YELLOW + "Jugadores: " + playerCount));
                item.setItemMeta(meta);

                inv.setItem(slot, item);
                slot++;
            } catch (Exception e) {
                plugin.getLogger().warning("Error creando item para room: " + e.getMessage());
                // Continuar con la siguiente room
            }
        }

        player.openInventory(inv);
        return true;
    }
}
