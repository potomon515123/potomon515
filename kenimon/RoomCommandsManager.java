package mp.kenimon;

import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.stream.Collectors;

public class RoomCommandsManager implements CommandExecutor, TabCompleter {

    private final ZonePlugin plugin;

    public RoomCommandsManager(ZonePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Este comando solo puede ser usado por jugadores.");
            return true;
        }

        Player player = (Player) sender;

        if (label.equalsIgnoreCase("zonetp")) {
            if (args.length < 1) {
                player.sendMessage(ChatColor.RED + "Uso: /zonetp <nombre>");
                return true;
            }

            return handleTeleport(player, args[0]);
        }

        if (label.equalsIgnoreCase("zonerename")) {
            if (!player.hasPermission("zoneplugin.admin")) {
                Map<String, String> placeholders = new HashMap<>();
                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("error.invalidPermission", placeholders)));
                return true;
            }

            if (args.length < 2) {
                player.sendMessage(ChatColor.RED + "Uso: /zonerename <nombre_actual> <nuevo_nombre> [normal|clan|team]");
                return true;
            }

                    String currentName = args[0];
        String newName = args[1];
        String roomType = args.length > 2 ? args[2].toLowerCase() : "auto";
        
        // Auto-detectar tipo si no se especifica
        if (roomType.equals("auto")) {
            if (plugin.getClanDuelRooms().containsKey(currentName)) {
                roomType = "clan";
            } else if (plugin.getNormalTeamRooms().containsKey(currentName)) {
                roomType = "team";
            } else {
                roomType = "normal";
            }
        }

        return handleRename(player, currentName, newName, roomType);
        }

        return false;
    }

    private boolean handleTeleport(Player player, String roomName) {
        // BUGFIX: Validar parámetros
        if (player == null || roomName == null || roomName.trim().isEmpty()) {
            if (player != null) {
                player.sendMessage(ChatColor.RED + "Nombre de room inválido.");
            }
            return true;
        }
        
        // Verificar si tiene permiso de staff para ignorar restricciones
        boolean isStaff = player.hasPermission("zoneplugin.staff");

        // Buscar en rooms normales
        Zone zone = plugin.getZones().get(roomName);
        if (zone != null) {
            // Verificar si la zona está llena y el jugador no es staff
            if (zone.getPlayersInZone().size() >= zone.getAllowedPlayers() && !isStaff) {
                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("zone", roomName);
                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("zoneFull", placeholders)));
                return true;
            }

            // BUGFIX: Obtener ubicación de teleporte con validaciones
            if (zone.getTeleportLocation() != null && zone.getTeleportLocation().getWorld() != null) {
                try {
                    player.teleport(zone.getTeleportLocation());
                } catch (Exception e) {
                    plugin.getLogger().warning("Error teleportando a " + roomName + ": " + e.getMessage());
                    player.sendMessage(ChatColor.RED + "Error al teleportar a la zona.");
                    return true;
                }

                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("zone", roomName);
                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("teleportToZone", placeholders)));
                return true;
            } else {
                // BUGFIX: Validar mundo antes de teleportar al centro
                if (zone.getWorld() == null) {
                    player.sendMessage(ChatColor.RED + "El mundo de la zona no está disponible.");
                    return true;
                }
                
                try {
                    // Si no hay ubicación de teleporte específica, teleportar al centro
                    double x = (zone.getMinX() + zone.getMaxX()) / 2;
                    double y = (zone.getMinY() + zone.getMaxY()) / 2;
                    double z = (zone.getMinZ() + zone.getMaxZ()) / 2;
                    player.teleport(new org.bukkit.Location(zone.getWorld(), x, y, z));
                } catch (Exception e) {
                    plugin.getLogger().warning("Error calculando centro de zona " + roomName + ": " + e.getMessage());
                    player.sendMessage(ChatColor.RED + "Error al teleportar a la zona.");
                    return true;
                }

                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("zone", roomName);
                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("teleportToZone", placeholders)));
                return true;
            }
        }

        // NEW: Buscar en team rooms (2v2/4v4)
        NormalTeamRoom teamRoom = plugin.getNormalTeamRooms().get(roomName);
        if (teamRoom != null) {
            if (teamRoom.getTeleportLocation() != null && teamRoom.getTeleportLocation().getWorld() != null) {
                try {
                    player.teleport(teamRoom.getTeleportLocation());
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("room", roomName);
                    player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            plugin.getMessage("teleportToZone", placeholders)));
                    return true;
                } catch (Exception e) {
                    plugin.getLogger().warning("Error teleportando a team room " + roomName + ": " + e.getMessage());
                    player.sendMessage(ChatColor.RED + "Error al teleportar a la team room.");
                    return true;
                }
            } else {
                player.sendMessage(ChatColor.RED + "La team room " + roomName + " no tiene un punto de teleporte configurado.");
                return true;
            }
        }

        // Buscar en rooms de clanes
        ClanDuelRoom clanRoom = plugin.getClanDuelRooms().get(roomName);
        if (clanRoom != null) {
            // Verificar si la room está llena y el jugador no es staff
            if (clanRoom.isFull() && !isStaff) {
                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("zone", roomName);
                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("zoneFull", placeholders)));
                return true;
            }

            // Obtener ubicación de teleporte
            if (clanRoom.getTeleportLocation() != null) {
                player.teleport(clanRoom.getTeleportLocation());

                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("zone", roomName);
                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("teleportToZone", placeholders)));
                return true;
            } else {
                // Si no hay ubicación de teleporte específica, teleportar al centro
                double x = (clanRoom.getMinX() + clanRoom.getMaxX()) / 2;
                double y = (clanRoom.getMinY() + clanRoom.getMaxY()) / 2;
                double z = (clanRoom.getMinZ() + clanRoom.getMaxZ()) / 2;
                player.teleport(new org.bukkit.Location(clanRoom.getWorld(), x, y, z));

                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("zone", roomName);
                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("teleportToZone", placeholders)));
                return true;
            }
        }

        // Si no se encontró la room
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("zone", roomName);
        player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                plugin.getMessage("error.zoneNotFound", placeholders)));
        return true;
    }

    private boolean handleRename(Player player, String currentName, String newName, String roomType) {
        // BUGFIX: Verificar si el nuevo nombre ya existe en CUALQUIER tipo de room
        if (plugin.getZones().containsKey(newName) || 
            plugin.getClanDuelRooms().containsKey(newName) ||
            plugin.getNormalTeamRooms().containsKey(newName)) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("name", newName);
            player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                    plugin.getMessage("error.zoneAlreadyExists", placeholders)));
            return true;
        }

        // NEW: Buscar en TODOS los tipos de rooms y determinar qué existe
        Zone normalZone = plugin.getZones().get(currentName);
        ClanDuelRoom clanRoom = plugin.getClanDuelRooms().get(currentName);
        NormalTeamRoom teamRoom = plugin.getNormalTeamRooms().get(currentName);
        
        // Verificar que existe al menos una room
        if (normalZone == null && clanRoom == null && teamRoom == null) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("zone", currentName);
            player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                    plugin.getMessage("error.zoneNotFound", placeholders)));
            return true;
        }

        // Renombrar según el tipo encontrado
        if (roomType.equals("clan") && clanRoom != null) {
            ClanDuelRoom room = plugin.getClanDuelRooms().get(currentName);
            if (room == null) {
                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("zone", currentName);
                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("error.zoneNotFound", placeholders)));
                return true;
            }

            // Renombrar en el objeto
            room.setName(newName);

            // Actualizar en el mapa
            plugin.getClanDuelRooms().remove(currentName);
            plugin.getClanDuelRooms().put(newName, room);

            // Actualizar en la configuración
            plugin.getConfig().set("clanDuelRooms." + newName, plugin.getConfig().getConfigurationSection("clanDuelRooms." + currentName));
            plugin.getConfig().set("clanDuelRooms." + currentName, null);
            plugin.saveConfig();

            // Actualizar los listeners si existen
            if (plugin.getClanRoomListeners().containsKey(currentName)) {
                ClanDuelRoomListener listener = plugin.getClanRoomListeners().remove(currentName);
                plugin.getClanRoomListeners().put(newName, listener);
            }
        } else {
            Zone zone = plugin.getZones().get(currentName);
            if (zone == null) {
                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("zone", currentName);
                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("error.zoneNotFound", placeholders)));
                return true;
            }

            // BUGFIX: Crear nueva instancia de Zone con el nuevo nombre (constructor correcto: 8 parámetros)
            Zone newZone = new Zone(
                newName, 
                zone.getWorld(), 
                zone.getMinX(), zone.getMinY(), zone.getMinZ(), 
                zone.getMaxX(), zone.getMaxY(), zone.getMaxZ()
            );
            
            // BUGFIX: Copiar todas las propiedades de la zona original
            if (zone.getTeleportLocation() != null) {
                newZone.setTeleportLocation(zone.getTeleportLocation());
            }
            newZone.setAllowedPlayers(zone.getAllowedPlayers());
            
            // Transferir jugadores si los hay
            for (UUID playerId : zone.getPlayersInZone()) {
                newZone.addPlayer(playerId);
            }

            // Actualizar en el mapa
            plugin.getZones().remove(currentName);
            plugin.getZones().put(newName, newZone);

            // Actualizar en la configuración
            plugin.getConfig().set("zones." + newName, plugin.getConfig().getConfigurationSection("zones." + currentName));
            plugin.getConfig().set("zones." + currentName, null);
            plugin.saveConfig();
        }

        // Notificar éxito
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("oldName", currentName);
        placeholders.put("newName", newName);
        player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                plugin.getMessage("zoneRenamed", placeholders)));

        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();

        if (command.getName().equalsIgnoreCase("zonetp") && args.length == 1) {
            // BUGFIX: Listar TODAS las rooms (tradicionales, clan, team)
            completions.addAll(plugin.getZones().keySet());
            completions.addAll(plugin.getClanDuelRooms().keySet());
            completions.addAll(plugin.getNormalTeamRooms().keySet());
        }

        if (command.getName().equalsIgnoreCase("zonerename")) {
            if (args.length == 1) {
                // BUGFIX: Listar TODAS las rooms para renombrar
                completions.addAll(plugin.getZones().keySet());
                completions.addAll(plugin.getClanDuelRooms().keySet());
                completions.addAll(plugin.getNormalTeamRooms().keySet());
            } else if (args.length == 3) {
                // BUGFIX: Incluir todos los tipos de rooms
                completions.add("normal");
                completions.add("clan");
                completions.add("team");
            }
        }

        // Filtrar por lo que el usuario ha escrito
        String currentArg = args[args.length - 1].toLowerCase();
        return completions.stream()
                .filter(s -> s.toLowerCase().startsWith(currentArg))
                .collect(Collectors.toList());
    }
}