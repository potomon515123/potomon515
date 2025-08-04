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

public class KrCommand implements CommandExecutor, TabCompleter {

    private final ZonePlugin plugin;
    private final ZoneWand zoneWand;
    private final ZonePropertiesCommand zonePropertiesCommand;

    public KrCommand(ZonePlugin plugin, ZoneWand zoneWand) {
        this.plugin = plugin;
        this.zoneWand = zoneWand;
        this.zonePropertiesCommand = new ZonePropertiesCommand(plugin);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sendHelp(sender);
            return true;
        }

        String subCommand = args[0].toLowerCase();
        String[] subArgs = Arrays.copyOfRange(args, 1, args.length);

        switch (subCommand) {
            case "wand":
                return handleWandCommand(sender, subArgs);
            case "create":
                return handleCreateCommand(sender, subArgs);
            case "delete":
                return handleDeleteCommand(sender, subArgs);
            case "mode":
                return handleModeCommand(sender, subArgs);
            case "edit":
                return handleEditCommand(sender, subArgs);
            case "save":
                return handleSaveCommand(sender);
            case "cancel":
                return handleCancelCommand(sender);
            case "prop":
            case "properties":
                return handlePropertiesCommand(sender, subArgs);
            case "reload":
                return handleReloadCommand(sender);
            case "rename":
                return handleRenameCommand(sender, subArgs);
            case "convert":
                return handleConvertCommand(sender, subArgs);
            case "tp":
                return handleTeleportCommand(sender, subArgs);
            case "help":
            default:
                sendHelp(sender);
                return true;
        }
    }

    private boolean handleWandCommand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Este comando solo puede ser usado por jugadores.");
            return true;
        }

        Player player = (Player) sender;
        if (!player.hasPermission("zoneplugin.create")) {
            player.sendMessage(ChatColor.RED + "No tienes permiso para usar este comando.");
            return true;
        }

        // Valores por defecto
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

        // BUGFIX: Eliminar mensaje duplicado - ZoneWand.giveWand() ya envía el mensaje
        // El usuario solo quiere los mensajes manejados por el MessageManager del ZoneWand
        zoneWand.giveWand(player, forClanZone, useTeams, roomSize);

        return true;
    }

    private boolean handleCreateCommand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Este comando solo puede ser usado por jugadores.");
            return true;
        }

        Player player = (Player) sender;
        if (!player.hasPermission("zoneplugin.create")) {
            player.sendMessage(ChatColor.RED + "No tienes permiso para usar este comando.");
            return true;
        }

        if (args.length < 1) {
            player.sendMessage(ChatColor.RED + "Uso: /kr create <nombre>");
            return true;
        }

        zoneWand.createZone(player, args[0]);
        return true;
    }

    private boolean handleDeleteCommand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Este comando solo puede ser usado por jugadores.");
            return true;
        }

        Player player = (Player) sender;
        if (!player.hasPermission("zoneplugin.create")) {
            player.sendMessage(ChatColor.RED + "No tienes permiso para usar este comando.");
            return true;
        }

        if (args.length < 1) {
            player.sendMessage(ChatColor.RED + "Uso: /kr delete <nombre> [normal|clan|team]");
            return true;
        }

        boolean isClanZone = args.length > 1 && args[1].equalsIgnoreCase("clan");
        zoneWand.deleteZone(player, args[0], isClanZone);
        return true;
    }

    private boolean handleModeCommand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Este comando solo puede ser usado por jugadores.");
            return true;
        }

        Player player = (Player) sender;
        if (!player.hasPermission("zoneplugin.create")) {
            player.sendMessage(ChatColor.RED + "No tienes permiso para usar este comando.");
            return true;
        }

        if (args.length < 1) {
            player.sendMessage(ChatColor.RED + "Uso: /kr mode <main|barrier|teleport>");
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

    private boolean handleEditCommand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Este comando solo puede ser usado por jugadores.");
            return true;
        }

        Player player = (Player) sender;
        if (!player.hasPermission("zoneplugin.create")) {
            player.sendMessage(ChatColor.RED + "No tienes permiso para usar este comando.");
            return true;
        }

        if (args.length < 1) {
            player.sendMessage(ChatColor.RED + "Uso: /kr edit <nombre> [normal|clan|team]");
            return true;
        }

        boolean isClanZone = args.length > 1 && args[1].equalsIgnoreCase("clan");
        zoneWand.startEditing(player, args[0], isClanZone);
        return true;
    }

    private boolean handleSaveCommand(CommandSender sender) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Este comando solo puede ser usado por jugadores.");
            return true;
        }

        Player player = (Player) sender;
        if (!player.hasPermission("zoneplugin.create")) {
            player.sendMessage(ChatColor.RED + "No tienes permiso para usar este comando.");
            return true;
        }

        zoneWand.saveEditedZone(player);
        return true;
    }

    private boolean handleCancelCommand(CommandSender sender) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Este comando solo puede ser usado por jugadores.");
            return true;
        }

        Player player = (Player) sender;
        if (!player.hasPermission("zoneplugin.create")) {
            player.sendMessage(ChatColor.RED + "No tienes permiso para usar este comando.");
            return true;
        }

        zoneWand.cancelZoneCreation(player);
        return true;
    }

    private boolean handlePropertiesCommand(CommandSender sender, String[] args) {
        return zonePropertiesCommand.onCommand(sender, null, "zonepropiedades", args);
    }

    private boolean handleReloadCommand(CommandSender sender) {
        if (!sender.hasPermission("zoneplugin.admin")) {
            sender.sendMessage(ChatColor.RED + "No tienes permiso para usar este comando.");
            return true;
        }

        plugin.reloadPluginConfig();
        sender.sendMessage(ChatColor.GREEN + "Configuración recargada correctamente.");
        return true;
    }

    private void sendHelp(CommandSender sender) {
        if (!(sender instanceof Player)) {
            sender.sendMessage("Este comando solo puede ser utilizado por jugadores.");
            return;
        }

        Player player = (Player) sender;

        // Cabecera con diseño mejorado
        player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                "&8&l&m⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯&r &x&4&1&A&B&F&F&lK&x&3&9&A&6&F&D&le&x&3&2&A&2&F&An&x&2&A&9&D&F&8i&x&2&F&A&3&F&FR&x&2&F&A&3&F&Fo&x&2&F&A&3&F&Fo&x&2&F&A&3&F&Fm&x&2&F&A&3&F&Fs &8&l&m⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯"));

        // Comandos de creación
        player.sendMessage(ChatColor.translateAlternateColorCodes('&', "&d&l✦ &d&lCreación de Rooms"));
        String[] creationCommands = {
                "&b/kr wand [clan|normal] [2v2|4v4] &7- Obtiene herramienta para crear zonas",
                "&b/kr create &f<nombre> &7- Crea zona con la selección actual",
                "&b/kr delete &f<nombre> [normal|clan] &7- Elimina una zona existente",
        };

        for (String cmd : creationCommands) {
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', "  " + cmd));
        }

        // Comandos de edición
        player.sendMessage(ChatColor.translateAlternateColorCodes('&', "\n&a&l✦ &a&lEdición de Rooms"));
        String[] editCommands = {
                "&b/kr mode &f<main|barrier|teleport> &7- Cambia modo de selección",
                "&b/kr edit &f<nombre> [normal|clan] &7- Edita zona existente",
                "&b/kr save &7- Guarda los cambios",
                "&b/kr cancel &7- Cancela la creación/edición"
        };

        for (String cmd : editCommands) {
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', "  " + cmd));
        }

        // Comandos de configuración
        player.sendMessage(ChatColor.translateAlternateColorCodes('&', "\n&e&l✦ &e&lConfiguración de Rooms"));
        String[] configCommands = {
                "&b/kr prop &f<nombre> <propiedad> [valor] &7- Configura propiedades",
                "&b/kr rename &f<actual> <nuevo> [tipo] &7- Renombra una room",
                "&b/kr convert &f<nombre> <tipo> [tamaño] &7- Convierte tipo de room",
                "&b/kr tp &f<nombre> &7- Teleportarse a una room",
                "&b/kr reload &7- Recarga la configuración"
        };

        for (String cmd : configCommands) {
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', "  " + cmd));
        }

        // Comando de apuestas
        player.sendMessage(ChatColor.translateAlternateColorCodes('&', "\n&6&l✦ &6&lApuestas"));
        player.sendMessage(ChatColor.translateAlternateColorCodes('&', "  &b/apostar &7- Abre el panel de apuestas"));

        // Pie de página
        player.sendMessage(ChatColor.translateAlternateColorCodes('&', "&8&l&m⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯"));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();

        if (args.length == 1) {
            completions.add("wand");
            completions.add("create");
            completions.add("delete");
            completions.add("mode");
            completions.add("edit");
            completions.add("save");
            completions.add("cancel");
            completions.add("prop");
            completions.add("properties");
            completions.add("reload");
            completions.add("rename");
            completions.add("convert");
            completions.add("tp");
            completions.add("help");
        } else if (args.length >= 2) {
            String subCommand = args[0].toLowerCase();
            switch (subCommand) {
                case "wand":
                    if (args.length == 2) {
                        completions.add("clan");
                        completions.add("normal");
                    } else if (args.length == 3) {
                        // Solo mostrar opciones de tamaño si el primer arg es clan o normal
                        if (args[1].equalsIgnoreCase("clan") || args[1].equalsIgnoreCase("normal")) {
                            completions.add("2v2");
                            completions.add("4v4");
                        }
                    }
                    break;
                case "create":
                    // No autocompletamos nombres de zonas nuevas
                    break;
                case "delete":
                case "edit":
                    if (args.length == 2) {
                        // BUGFIX: Añadir nombres de TODAS las rooms (incluyendo team rooms)
                        completions.addAll(plugin.getZones().keySet());
                        completions.addAll(plugin.getClanDuelRooms().keySet());
                        completions.addAll(plugin.getNormalTeamRooms().keySet());
                    } else if (args.length == 3) {
                        completions.add("normal");
                        completions.add("clan");
                        completions.add("team");
                    }
                    break;
                case "rename":
                case "convert":
                    if (args.length == 2) {
                        // Nombres de rooms existentes para renombrar/convertir
                        completions.addAll(plugin.getZones().keySet());
                        completions.addAll(plugin.getClanDuelRooms().keySet());
                        completions.addAll(plugin.getNormalTeamRooms().keySet());
                    } else if (args.length == 3) {
                        if (subCommand.equals("convert")) {
                            completions.add("normal");
                            completions.add("clan");
                        }
                        // Para rename no necesitamos sugerencias para el nuevo nombre
                    } else if (args.length == 4 && subCommand.equals("convert")) {
                        completions.add("1v1");
                        completions.add("2v2");
                        completions.add("4v4");
                    }
                    break;
                case "tp":
                    if (args.length == 2) {
                        // Nombres de rooms para teleportarse
                        completions.addAll(plugin.getZones().keySet());
                        completions.addAll(plugin.getClanDuelRooms().keySet());
                        completions.addAll(plugin.getNormalTeamRooms().keySet());
                    }
                    break;
                case "mode":
                    if (args.length == 2) {
                        completions.add("main");
                        completions.add("barrier");
                        completions.add("teleport");
                    }
                    break;
                case "prop":
                case "properties":
                    // Usar el autocompletado del comando de propiedades
                    String[] propArgs = Arrays.copyOfRange(args, 1, args.length);
                    return zonePropertiesCommand.onTabComplete(sender, null, "zonepropiedades", propArgs);
            }
        }

        // Filtrar por lo que el usuario ha escrito
        String lastArg = args[args.length - 1].toLowerCase();
        return completions.stream()
                .filter(s -> s.toLowerCase().startsWith(lastArg))
                .collect(Collectors.toList());
    }
    
    // NEW: Comandos faltantes agregados al /kr
    
    private boolean handleRenameCommand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Este comando solo puede ser usado por jugadores.");
            return true;
        }

        Player player = (Player) sender;
        if (!player.hasPermission("zoneplugin.admin")) {
            player.sendMessage(ChatColor.RED + "No tienes permiso para usar este comando.");
            return true;
        }

        if (args.length < 2) {
            player.sendMessage(ChatColor.RED + "Uso: /kr rename <nombre_actual> <nuevo_nombre> [normal|clan|team]");
            return true;
        }

        // Usar RoomCommandsManager para el rename
        RoomCommandsManager roomManager = new RoomCommandsManager(plugin);
        return roomManager.onCommand(sender, null, "zonerename", args);
    }
    
    private boolean handleConvertCommand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Este comando solo puede ser usado por jugadores.");
            return true;
        }

        Player player = (Player) sender;
        if (!player.hasPermission("zoneplugin.admin")) {
            player.sendMessage(ChatColor.RED + "No tienes permiso para usar este comando.");
            return true;
        }

        if (args.length < 2) {
            player.sendMessage(ChatColor.RED + "Uso: /kr convert <nombre> <tipo_destino> [tamaño]");
            return true;
        }

        // Usar RoomConversionCommand para la conversión
        RoomConversionCommand convertManager = new RoomConversionCommand(plugin);
        return convertManager.onCommand(sender, null, "zoneconvert", args);
    }
    
    private boolean handleTeleportCommand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Este comando solo puede ser usado por jugadores.");
            return true;
        }

        Player player = (Player) sender;
        if (!player.hasPermission("zoneplugin.teleport")) {
            player.sendMessage(ChatColor.RED + "No tienes permiso para usar este comando.");
            return true;
        }

        if (args.length < 1) {
            player.sendMessage(ChatColor.RED + "Uso: /kr tp <nombre_room>");
            return true;
        }

        // Usar RoomCommandsManager para el teleporte
        RoomCommandsManager roomManager = new RoomCommandsManager(plugin);
        return roomManager.onCommand(sender, null, "zonetp", args);
    }
}