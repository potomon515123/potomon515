package mp.kenimon;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import java.util.*;
import java.util.stream.Collectors;

public class ZonePropertiesCommand implements CommandExecutor, TabCompleter {

    private final ZonePlugin plugin;

    // Lista de efectos permitidos para simplificar la búsqueda
    private final List<String> validEffects = Arrays.stream(PotionEffectType.values())
            .filter(Objects::nonNull)
            .map(effect -> effect.getName().toLowerCase())
            .collect(Collectors.toList());

    public ZonePropertiesCommand(ZonePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Este comando solo puede ser usado por jugadores.");
            return true;
        }

        Player player = (Player) sender;

        // Verificar permiso
        if (!player.hasPermission("zoneplugin.admin")) {
            Map<String, String> placeholders = new HashMap<>();
            player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                    plugin.getMessage("error.invalidPermission", placeholders)));
            return true;
        }

        // Sintaxis: /zonepropiedades <nombre> <propiedad> [valor]
        if (args.length < 2) {
            sendUsage(player);
            return true;
        }

        String zoneName = args[0];
        String property = args[1].toLowerCase();

        // Verificar si la zona existe - ACTUALIZADO: Soporta team rooms
        Zone zone = plugin.getZones().get(zoneName);
        NormalTeamRoom teamRoom = plugin.getNormalTeamRooms().get(zoneName);
        
        if (zone == null && teamRoom == null) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("zone", zoneName);
            player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                    plugin.getMessage("error.zoneNotFound", placeholders)));
            return true;
        }

        // Manejar diferentes propiedades - ACTUALIZADO: Soporta team rooms
        switch (property) {
            case "keepinventory":
                handleKeepInventory(player, zone, teamRoom, args);
                break;
            case "combatlog":
                handleCombatLog(player, zone, teamRoom, args);
                break;
            case "barrier":
                handleBarrier(player, zone, teamRoom, args);
                break;
            case "effect":
                handleEffect(player, zone, teamRoom, args);
                break;
            case "preventblocks":
                handlePreventBlocks(player, zone, teamRoom, args);
                break;
            case "info":
                showZoneInfo(player, zone, teamRoom);
                break;
            default:
                sendUsage(player);
                break;
        }

        return true;
    }

    private void sendUsage(Player player) {
        plugin.getMessageManager().sendInfo(player, "&e&l=== Configuración de Propiedades ===", null);

        String[] options = {
                "&b/zonepropiedades &f<nombre> &bkeepinventory &f<true|false> &7- Mantiene el inventario al morir",
                "&b/zonepropiedades &f<nombre> &bcombatlog &f<true|false> &7- Transfiere ítems al matar por abandono",
                "&b/zonepropiedades &f<nombre> &bbarrier &f<material> &7- Cambia el material de la barrera",
                "&b/zonepropiedades &f<nombre> &beffect add &f<efecto> [nivel] &7- Añade un efecto",
                "&b/zonepropiedades &f<nombre> &beffect remove &f<efecto> &7- Elimina un efecto",
                "&b/zonepropiedades &f<nombre> &beffect clear &7- Elimina todos los efectos",
                "&b/zonepropiedades &f<nombre> &bpreventblocks &f<true|false> &7- Impide colocar bloques",
                "&b/zonepropiedades &f<nombre> &binfo &7- Muestra información detallada"
        };

        for (String option : options) {
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', option));
        }
    }

    private void handleKeepInventory(Player player, Zone zone, NormalTeamRoom teamRoom, String[] args) {
        String roomName = zone != null ? zone.getName() : teamRoom.getName();
        ZoneProperties properties = zone != null ? zone.getProperties() : teamRoom.getProperties();
        
        if (args.length < 3) {
            player.sendMessage(ChatColor.RED + "Uso: /zonepropiedades " + roomName + " keepinventory <true|false>");
            return;
        }

        boolean value = Boolean.parseBoolean(args[2]);

        // Verificar compatibilidad con combat log
        if (value && properties.isCombatLog()) {
            player.sendMessage(ChatColor.RED + "No se puede activar keepinventory cuando combatlog está activado.");
            return;
        }

        properties.setKeepInventory(value);
        
        if (zone != null) {
            saveZoneProperties(zone);
        } else {
            saveTeamRoomProperties(teamRoom);
        }

        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("zone", roomName);
        placeholders.put("value", value ? "activado" : "desactivado");
        player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                plugin.getMessage("admin.keepInventorySet", placeholders)));
    }

    private void handleCombatLog(Player player, Zone zone, NormalTeamRoom teamRoom, String[] args) {
        String roomName = zone != null ? zone.getName() : teamRoom.getName();
        ZoneProperties properties = zone != null ? zone.getProperties() : teamRoom.getProperties();
        
        if (args.length < 3) {
            player.sendMessage(ChatColor.RED + "Uso: /zonepropiedades " + roomName + " combatlog <true|false>");
            return;
        }

        boolean value = Boolean.parseBoolean(args[2]);

        // Verificar compatibilidad con keep inventory
        if (value && properties.isKeepInventory()) {
            player.sendMessage(ChatColor.RED + "No se puede activar combatlog cuando keepinventory está activado.");
            return;
        }

        properties.setCombatLog(value);
        
        if (zone != null) {
            saveZoneProperties(zone);
        } else {
            saveTeamRoomProperties(teamRoom);
        }

        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("zone", roomName);
        placeholders.put("value", value ? "activado" : "desactivado");
        player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                plugin.getMessage("admin.combatLogSet", placeholders)));
    }

    private void handleBarrier(Player player, Zone zone, NormalTeamRoom teamRoom, String[] args) {
        String roomName = zone != null ? zone.getName() : teamRoom.getName();
        ZoneProperties properties = zone != null ? zone.getProperties() : teamRoom.getProperties();
        
        if (args.length < 3) {
            player.sendMessage(ChatColor.RED + "Uso: /zonepropiedades " + roomName + " barrier <material>");
            return;
        }

        String materialName = args[2].toUpperCase();
        Material material;

        try {
            material = Material.valueOf(materialName);
        } catch (IllegalArgumentException e) {
            player.sendMessage(ChatColor.RED + "Material inválido: " + materialName);
            return;
        }

        if (!material.isBlock()) {
            player.sendMessage(ChatColor.RED + "El material debe ser un bloque.");
            return;
        }

        properties.setBarrierMaterial(material);
        
        if (zone != null) {
            saveZoneProperties(zone);
        } else {
            saveTeamRoomProperties(teamRoom);
        }

        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("zone", roomName);
        placeholders.put("material", material.toString());
        player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                plugin.getMessage("admin.barrierMaterialSet", placeholders)));
    }

    private void handleEffect(Player player, Zone zone, NormalTeamRoom teamRoom, String[] args) {
        String roomName = zone != null ? zone.getName() : teamRoom.getName();
        ZoneProperties properties = zone != null ? zone.getProperties() : teamRoom.getProperties();
        
        if (args.length < 3) {
            player.sendMessage(ChatColor.RED + "Uso: /zonepropiedades " + roomName + " effect <add|remove|clear> [efecto] [nivel]");
            return;
        }

        String action = args[2].toLowerCase();

        if (action.equals("clear")) {
            properties.clearPotionEffects();
            
            if (zone != null) {
                saveZoneProperties(zone);
            } else {
                saveTeamRoomProperties(teamRoom);
            }

            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("zone", roomName);
            player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                    plugin.getMessage("admin.effectsCleared", placeholders)));
            return;
        }

        if (args.length < 4) {
            player.sendMessage(ChatColor.RED + "Debes especificar el nombre del efecto.");
            return;
        }

        String effectName = args[3].toUpperCase();
        PotionEffectType effectType = PotionEffectType.getByName(effectName);

        if (effectType == null) {
            player.sendMessage(ChatColor.RED + "Efecto inválido: " + effectName);
            return;
        }

        if (action.equals("remove")) {
            properties.removePotionEffect(effectType);
            
            if (zone != null) {
                saveZoneProperties(zone);
            } else {
                saveTeamRoomProperties(teamRoom);
            }

            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("zone", roomName);
            placeholders.put("effect", effectType.getName());
            player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                    plugin.getMessage("admin.effectRemoved", placeholders)));
            return;
        }

        if (action.equals("add")) {
            int level = 1;
            if (args.length >= 5) {
                try {
                    level = Integer.parseInt(args[4]);
                    if (level < 1) level = 1;
                    if (level > 10) level = 10;
                } catch (NumberFormatException e) {
                    player.sendMessage(ChatColor.RED + "Nivel inválido, usando nivel 1.");
                }
            }

            properties.addPotionEffect(new ZoneProperties.PotionEffectData(
                    effectType, level, true, true, true
            ));
            
            if (zone != null) {
                saveZoneProperties(zone);
                // Aplicar efectos a los jugadores en la zona
                for (Player p : zone.getPlayers()) {
                    properties.createPotionEffects().forEach(p::addPotionEffect);
                }
            } else {
                saveTeamRoomProperties(teamRoom);
                // Aplicar efectos a los jugadores en la team room
                for (UUID uuid : teamRoom.getAllPlayers()) {
                    Player p = Bukkit.getPlayer(uuid);
                    if (p != null && p.isOnline()) {
                        properties.createPotionEffects().forEach(p::addPotionEffect);
                    }
                }
            }

            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("zone", roomName);
            placeholders.put("effect", effectType.getName());
            placeholders.put("level", String.valueOf(level));
            player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                    plugin.getMessage("admin.effectAdded", placeholders)));
            return;
        }

        player.sendMessage(ChatColor.RED + "Acción inválida. Opciones: add, remove, clear");
    }

    private void showZoneInfo(Player player, Zone zone, NormalTeamRoom teamRoom) {
        String roomName = zone != null ? zone.getName() : teamRoom.getName();
        ZoneProperties properties = zone != null ? zone.getProperties() : teamRoom.getProperties();
        
        plugin.getMessageManager().sendInfo(player, "&e&l=== Información de Room: &b" + roomName + " &e&l===", null);

        // Información básica
        String[] basicInfo = {
                "&eConfiguración Básica:",
                "  &bKeep Inventory: " + (properties.isKeepInventory() ? "&aActivado" : "&cDesactivado"),
                "  &bCombat Log: " + (properties.isCombatLog() ? "&aActivado" : "&cDesactivado"),
                "  &bMaterial de Barrera: &f" + properties.getBarrierMaterial().toString(),
                "  &bPrevenir Bloques: " + (properties.isPreventBlockPlacement() ? "&aActivado" : "&cDesactivado")
        };

        for (String info : basicInfo) {
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', info));
        }

        // Información de efectos
        List<ZoneProperties.PotionEffectData> effects = properties.getPotionEffects();
        player.sendMessage(ChatColor.translateAlternateColorCodes('&', "&eEfectos Activos:"));

        if (effects.isEmpty()) {
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', "  &7Ninguno"));
        } else {
            for (ZoneProperties.PotionEffectData effect : effects) {
                String effectName = effect.getType().getName();
                int level = effect.getAmplifier() + 1;

                String colorCode = "&b";
                if (level >= 3) colorCode = "&d"; // Púrpura para efectos potentes
                if (effectName.contains("DAMAGE")) colorCode = "&c"; // Rojo para daño
                if (effectName.contains("REGEN") || effectName.contains("HEAL")) colorCode = "&a"; // Verde para curación

                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        "  " + colorCode + effectName + " &8» &fNivel " + level));
            }
        }

        // Información sobre tipo de room - ACTUALIZADO: Soporta team rooms
        String roomTypeMsg = "";
        
        if (zone != null) {
            String roomMode = plugin.getConfig().getString("zones." + roomName + ".roomMode", "traditional");
            if (roomMode.equals("traditional")) {
                roomTypeMsg = "&eRoom Tradicional &7(1v1)";
            } else if (roomMode.contains("2v2")) {
                roomTypeMsg = "&eRoom Normal &72v2";
            } else if (roomMode.contains("4v4")) {
                roomTypeMsg = "&eRoom Normal &74v4";
            }
        } else if (teamRoom != null) {
            NormalTeamRoom.RoomMode mode = teamRoom.getRoomMode();
            if (mode == NormalTeamRoom.RoomMode.NORMAL_2V2) {
                roomTypeMsg = "&eTeam Room &72v2 &7(4 jugadores máximo)";
            } else if (mode == NormalTeamRoom.RoomMode.NORMAL_4V4) {
                roomTypeMsg = "&eTeam Room &74v4 &7(8 jugadores máximo)";
            }
            
            // Información adicional de equipos
            Map<Integer, Integer> teamCounts = teamRoom.getTeamCounts();
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', 
                    "&eJugadores actuales: &f" + teamRoom.getTotalPlayers() + "/" + teamRoom.getMaxTotalPlayers()));
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', 
                    "&eEquipo 1: &f" + teamCounts.get(1) + "/" + teamRoom.getPlayersPerTeam()));
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', 
                    "&eEquipo 2: &f" + teamCounts.get(2) + "/" + teamRoom.getPlayersPerTeam()));
        }

        if (!roomTypeMsg.isEmpty()) {
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', "\n" + roomTypeMsg));
        }
    }

    private void saveZoneProperties(Zone zone) {
        // Guardar propiedades en la configuración
        plugin.getConfig().set("zones." + zone.getName() + ".properties", null);
        ConfigurationSection section = plugin.getConfig().createSection("zones." + zone.getName() + ".properties");
        zone.getProperties().saveToConfig(section);
        plugin.saveConfig();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();

        if (args.length == 1) {
            // Sugerir nombres de zonas - ACTUALIZADO: Incluye team rooms
            completions.addAll(plugin.getZones().keySet());
            completions.addAll(plugin.getNormalTeamRooms().keySet());
        } else if (args.length == 2) {
            // Sugerir propiedades
            completions.add("keepinventory");
            completions.add("combatlog");
            completions.add("barrier");
            completions.add("effect");
            completions.add("preventblocks");
            completions.add("info");
        } else if (args.length >= 3) {
            String property = args[1].toLowerCase();

            if (property.equals("keepinventory") || property.equals("combatlog") || property.equals("preventblocks")) {
                // Sugerir valores booleanos
                if (args.length == 3) {
                    completions.add("true");
                    completions.add("false");
                }
            } else if (property.equals("barrier")) {
                // Sugerir materiales de bloques
                if (args.length == 3) {
                    for (Material material : Material.values()) {
                        if (material.isBlock()) {
                            completions.add(material.toString());
                        }
                    }
                }
            } else if (property.equals("effect")) {
                if (args.length == 3) {
                    // Sugerir acciones
                    completions.add("add");
                    completions.add("remove");
                    completions.add("clear");
                } else if (args.length == 4) {
                    // Sugerir efectos
                    if (args[2].equalsIgnoreCase("add") || args[2].equalsIgnoreCase("remove")) {
                        completions.addAll(validEffects);
                    }
                } else if (args.length == 5 && args[2].equalsIgnoreCase("add")) {
                    // Sugerir niveles
                    for (int i = 1; i <= 10; i++) {
                        completions.add(String.valueOf(i));
                    }
                }
            }
        }

        // Filtrar las sugerencias por lo que el usuario ya ha escrito
        String currentArg = args[args.length - 1].toLowerCase();
        return completions.stream()
                .filter(s -> s.toLowerCase().startsWith(currentArg))
                .toList();
    }

    /**
     * Maneja la configuración de prevenir colocación de bloques
     */
    private void handlePreventBlocks(Player player, Zone zone, NormalTeamRoom teamRoom, String[] args) {
        String roomName = zone != null ? zone.getName() : teamRoom.getName();
        ZoneProperties properties = zone != null ? zone.getProperties() : teamRoom.getProperties();
        
        if (args.length < 3) {
            player.sendMessage(ChatColor.RED + "Uso: /zonepropiedades " + roomName + " preventblocks <true|false>");
            return;
        }

        boolean value = Boolean.parseBoolean(args[2]);
        properties.setPreventBlockPlacement(value);
        
        if (zone != null) {
            saveZoneProperties(zone);
        } else {
            saveTeamRoomProperties(teamRoom);
        }

        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("zone", roomName);
        placeholders.put("value", value ? "activado" : "desactivado");
        player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                plugin.getMessage("admin.preventBlocksSet", placeholders)));
    }
    
    /**
     * Guarda las propiedades de una team room en la configuración
     */
    private void saveTeamRoomProperties(NormalTeamRoom teamRoom) {
        // Guardar propiedades en la configuración
        plugin.getConfig().set("normalTeamRooms." + teamRoom.getName() + ".properties", null);
        ConfigurationSection section = plugin.getConfig().createSection("normalTeamRooms." + teamRoom.getName() + ".properties");
        teamRoom.getProperties().saveToConfig(section);
        plugin.saveConfig();
    }
}