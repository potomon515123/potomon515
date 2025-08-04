package mp.kenimon;

import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

public class ZoneCreateCommand implements CommandExecutor, TabCompleter {

    private final ZonePlugin plugin;
    private final ZoneWand zoneWand;

    public ZoneCreateCommand(ZonePlugin plugin, ZoneWand zoneWand) {
        this.plugin = plugin;
        this.zoneWand = zoneWand;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        // BUGFIX: Validaciones NPE críticas
        if (sender == null || command == null || label == null || args == null) {
            return true;
        }
        
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Este comando solo puede ser usado por jugadores.");
            return true;
        }

        Player player = (Player) sender;
        
        // BUGFIX: Validar que player no sea null
        if (player == null) {
            return true;
        }

        // Comprobar permiso
        if (!player.hasPermission("zoneplugin.create")) {
            player.sendMessage(ChatColor.RED + "No tienes permiso para usar este comando.");
            return true;
        }

        // Comando: /zonewand [clan|normal] [2v2|4v4]
        if (label.equalsIgnoreCase("zonewand")) {
            boolean forClanZone = false;
            boolean useTeams = false;  // Por defecto, tradicional (1v1)
            int roomSize = 2;          // Por defecto, 2 jugadores total (1v1)

            if (args.length >= 1) {
                String type = args[0].toLowerCase();

                if (type.equals("clan")) {
                    forClanZone = true;
                    useTeams = true;

                    // Verificar si se especificó tamaño
                    if (args.length >= 2) {
                        if (args[1].equalsIgnoreCase("4v4")) {
                            roomSize = 4;
                        } else if (args[1].equalsIgnoreCase("2v2")) {
                            roomSize = 2;
                        }
                    }
                }
                else if (type.equals("normal")) {
                    forClanZone = false;
                    
                    // Verificar si se especificó tamaño para teams
                    if (args.length >= 2) {
                        if (args[1].equalsIgnoreCase("4v4")) {
                            useTeams = true;
                            roomSize = 4;
                        } else if (args[1].equalsIgnoreCase("2v2")) {
                            useTeams = true;
                            roomSize = 2;
                        } else {
                            // Argumento no reconocido, usar tradicional
                            useTeams = false;
                            roomSize = 2;
                        }
                    } else {
                        // Sin argumentos adicionales = room tradicional 1v1
                        useTeams = false;
                        roomSize = 2;
                    }
                }
            }

            // BUGFIX: Verificar que zoneWand no sea null
            if (zoneWand == null) {
                player.sendMessage(ChatColor.RED + "Error interno: ZoneWand no disponible.");
                return true;
            }
            
            try {
                zoneWand.giveWand(player, forClanZone, useTeams, roomSize);
            } catch (Exception e) {
                player.sendMessage(ChatColor.RED + "Error dando varita: " + e.getMessage());
                plugin.getLogger().warning("Error en /zonewand: " + e.getMessage());
            }

            return true;
        }

        // Comando: /zonecreate <name>
        if (label.equalsIgnoreCase("zonecreate")) {
            if (args.length < 1) {
                player.sendMessage(ChatColor.RED + "Uso: /zonecreate <nombre>");
                return true;
            }

            String zoneName = args[0];
            // BUGFIX: Validar nombre de zona
            if (zoneName == null || zoneName.trim().isEmpty()) {
                player.sendMessage(ChatColor.RED + "El nombre de la zona no puede estar vacío.");
                return true;
            }
            
            // BUGFIX: Validar caracteres válidos en el nombre
            if (!zoneName.matches("^[a-zA-Z0-9_-]+$")) {
                player.sendMessage(ChatColor.RED + "El nombre de la zona solo puede contener letras, números, guiones y guiones bajos.");
                return true;
            }
            
            // BUGFIX: Verificar si la zona ya existe
            if (plugin.getZones().containsKey(zoneName) || plugin.getClanDuelRooms().containsKey(zoneName)) {
                player.sendMessage(ChatColor.RED + "Ya existe una zona con ese nombre.");
                return true;
            }
            
            try {
                zoneWand.createZone(player, zoneName);
            } catch (Exception e) {
                player.sendMessage(ChatColor.RED + "Error creando zona: " + e.getMessage());
                plugin.getLogger().warning("Error en /zonecreate: " + e.getMessage());
            }
            return true;
        }

        // Comando: /zonedelete <name> [type]
        if (label.equalsIgnoreCase("zonedelete")) {
            if (args.length < 1) {
                player.sendMessage(ChatColor.RED + "Uso: /zonedelete <nombre> [normal|clan|team]");
                return true;
            }

            String zoneName = args[0];
            // BUGFIX: Validar nombre de zona
            if (zoneName == null || zoneName.trim().isEmpty()) {
                player.sendMessage(ChatColor.RED + "El nombre de la zona no puede estar vacío.");
                return true;
            }
            
            boolean isClanZone = args.length > 1 && args[1].equalsIgnoreCase("clan");

            // BUGFIX: Verificar que la zona existe antes de intentar borrarla
            boolean exists = false;
            if (isClanZone) {
                exists = plugin.getClanDuelRooms().containsKey(zoneName);
            } else {
                // NEW: Buscar en zones tradicionales Y team rooms
                exists = plugin.getZones().containsKey(zoneName) || 
                        plugin.getNormalTeamRooms().containsKey(zoneName);
            }
            
            if (!exists) {
                player.sendMessage(ChatColor.RED + "No existe una zona con ese nombre.");
                return true;
            }
            
            try {
                zoneWand.deleteZone(player, zoneName, isClanZone);
            } catch (Exception e) {
                player.sendMessage(ChatColor.RED + "Error eliminando zona: " + e.getMessage());
                plugin.getLogger().warning("Error en /zonedelete: " + e.getMessage());
            }
            return true;
        }

        // Comando: /zonemode <mode>
        if (label.equalsIgnoreCase("zonemode")) {
            if (args.length < 1) {
                player.sendMessage(ChatColor.RED + "Uso: /zonemode <main|barrier|teleport>");
                return true;
            }

            String mode = args[0].toLowerCase();
            ZoneWand.WandSelectionMode selectionMode;

            switch (mode) {
                case "main":
                    selectionMode = ZoneWand.WandSelectionMode.MAIN_ZONE;
                    break;
                case "barrier":
                    selectionMode = ZoneWand.WandSelectionMode.BARRIER;
                    break;
                case "teleport":
                    selectionMode = ZoneWand.WandSelectionMode.TELEPORT;
                    break;
                default:
                    player.sendMessage(ChatColor.RED + "Modo no válido. Opciones: main, barrier, teleport");
                    return true;
            }

            zoneWand.setSelectionMode(player, selectionMode);
            return true;
        }

        // Comando: /zoneedit <name> [type]
        if (label.equalsIgnoreCase("zoneedit")) {
            if (args.length < 1) {
                player.sendMessage(ChatColor.RED + "Uso: /zoneedit <nombre> [normal|clan|team]");
                return true;
            }

            String zoneName = args[0];
            boolean isClanZone = args.length > 1 && args[1].equalsIgnoreCase("clan");

            zoneWand.startEditing(player, zoneName, isClanZone);
            return true;
        }

        // Comando: /zonesave
        if (label.equalsIgnoreCase("zonesave")) {
            zoneWand.saveEditedZone(player);
            return true;
        }

        // Comando: /zonecancel
        if (label.equalsIgnoreCase("zonecancel")) {
            zoneWand.cancelZoneCreation(player);
            return true;
        }

        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (alias.equalsIgnoreCase("zonewand")) {
            List<String> completions = new ArrayList<>();

            if (args.length == 1) {
                completions.add("clan");
                completions.add("normal");
            } else if (args.length == 2) {
                // Solo mostrar opciones de tamaño si el primer arg es clan o normal
                if (args[0].equalsIgnoreCase("clan") || args[0].equalsIgnoreCase("normal")) {
                    completions.add("2v2");
                    completions.add("4v4");
                }
            }

            // Filtrar por lo que el usuario ha escrito
            String lastArg = args[args.length - 1].toLowerCase();
            return completions.stream()
                    .filter(s -> s.toLowerCase().startsWith(lastArg))
                    .collect(Collectors.toList());
        }

        if (alias.equalsIgnoreCase("zonemode") && args.length == 1) {
            return Arrays.asList("main", "barrier", "teleport");
        }

        if ((alias.equalsIgnoreCase("zonedelete") || alias.equalsIgnoreCase("zoneedit")) && args.length == 1) {
            // BUGFIX: Incluir TODAS las rooms (tradicionales, clan, team)
            List<String> zoneNames = new ArrayList<>();
            zoneNames.addAll(plugin.getZones().keySet());
            zoneNames.addAll(plugin.getClanDuelRooms().keySet());
            zoneNames.addAll(plugin.getNormalTeamRooms().keySet());

            return zoneNames.stream()
                    .filter(name -> name.toLowerCase().startsWith(args[0].toLowerCase()))
                    .collect(Collectors.toList());
        }

        if ((alias.equalsIgnoreCase("zonedelete") || alias.equalsIgnoreCase("zoneedit")) && args.length == 2) {
            return Arrays.asList("normal", "clan", "team");
        }

        return new ArrayList<>();
    }
}
