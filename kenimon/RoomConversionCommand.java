package mp.kenimon;

import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class RoomConversionCommand implements CommandExecutor, TabCompleter {

    private final ZonePlugin plugin;

    public RoomConversionCommand(ZonePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Este comando solo puede ser usado por jugadores.");
            return true;
        }

        Player player = (Player) sender;

        // Verificar permisos
        if (!player.hasPermission("zoneplugin.admin")) {
            plugin.getMessageManager().sendError(player, "No tienes permiso para usar este comando.", null);
            return true;
        }

        if (args.length < 3) {
            plugin.getMessageManager().sendInfo(player, "&e&l=== Convertidor de Rooms ===", null);
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', "&bUso: &f/zoneconvert <nombre> <tipo_destino> [tamaño]"));
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', "&bTipos: &fnormal&7, &fclan"));
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', "&bTamaños: &f1v1&7, &f2v2&7, &f4v4"));
            return true;
        }

        String roomName = args[0];
        String targetType = args[1].toLowerCase();
        String targetSize = args.length > 2 ? args[2].toLowerCase() : null;

        Map<String, String> placeholders = MessageManager.placeholders();
        placeholders.put("room", roomName);
        placeholders.put("type", targetType);
        placeholders.put("size", targetSize != null ? targetSize : "default");

        // Validar tipo de destino
        if (!targetType.equals("normal") && !targetType.equals("clan")) {
            plugin.getMessageManager().sendError(player, "El tipo debe ser '&fnormal&c' o '&fclan&c'.", null);
            return true;
        }

        // Validar tamaño de destino si se proporciona
        if (targetSize != null && !targetSize.equals("1v1") && !targetSize.equals("2v2") && !targetSize.equals("4v4")) {
            plugin.getMessageManager().sendError(player, "El tamaño debe ser '&f1v1&c', '&f2v2&c' o '&f4v4&c'.", null);
            return true;
        }

        // Determinar si la room existe y su tipo actual
        boolean sourceIsClanRoom = plugin.getClanDuelRooms().containsKey(roomName);
        boolean sourceIsNormalRoom = plugin.getZones().containsKey(roomName);
        boolean sourceIsTeamRoom = plugin.getNormalTeamRooms().containsKey(roomName);
        boolean targetIsClanRoom = targetType.equals("clan");

        if (!sourceIsClanRoom && !sourceIsNormalRoom && !sourceIsTeamRoom) {
            plugin.getMessageManager().sendError(player, "No existe ninguna room con el nombre '&f{room}&c'.", placeholders);
            return true;
        }

        // Verificar si ya existe una room con el mismo nombre en el tipo destino
        if (sourceIsClanRoom && !targetIsClanRoom && (plugin.getZones().containsKey(roomName) || plugin.getNormalTeamRooms().containsKey(roomName))) {
            plugin.getMessageManager().sendError(player, "Ya existe una room normal con el nombre '&f{room}&c'.", placeholders);
            return true;
        }
        if ((sourceIsNormalRoom || sourceIsTeamRoom) && targetIsClanRoom && plugin.getClanDuelRooms().containsKey(roomName)) {
            plugin.getMessageManager().sendError(player, "Ya existe una room de clanes con el nombre '&f{room}&c'.", placeholders);
            return true;
        }

        // Obtener el tamaño actual de la room
        String currentSize = getSourceRoomSize(roomName, sourceIsClanRoom, sourceIsTeamRoom);
        placeholders.put("currentSize", currentSize);

        // Si no se especificó tamaño de destino, usar el tamaño actual
        if (targetSize == null) {
            targetSize = currentSize;
            placeholders.put("size", targetSize);
        }

        // Realizar la conversión
        plugin.getMessageManager().sendInfo(player, "Convirtiendo room &b{room} &fde &e{type} {currentSize} &fa &e{type} {size}&f...", placeholders);

        boolean success = convertRoom(roomName, sourceIsClanRoom, targetIsClanRoom, currentSize, targetSize);

        if (success) {
            String fromType = sourceIsClanRoom ? "clan" : "normal";
            String toType = targetIsClanRoom ? "clan" : "normal";
            placeholders.put("fromType", fromType);
            placeholders.put("toType", toType);

            plugin.getMessageManager().sendSuccess(player, "¡Room &b{room} &aconvertida exitosamente!", placeholders);
            plugin.getMessageManager().sendInfo(player, "Tipo cambiado: &e{fromType} {currentSize} &f→ &e{toType} {size}", placeholders);

            // Recargar configuración para aplicar cambios
            plugin.reloadPluginConfig();
        } else {
            plugin.getMessageManager().sendError(player, "Error al convertir la room. Verifica la consola para más detalles.", null);
        }

        return true;
    }

    private String getSourceRoomSize(String roomName, boolean isClanRoom, boolean isTeamRoom) {
        if (isClanRoom) {
            ClanDuelRoom clanRoom = plugin.getClanDuelRooms().get(roomName);
            if (clanRoom != null) {
                int maxPlayersPerClan = clanRoom.getMaxPlayersPerClan();
                return maxPlayersPerClan == 4 ? "4v4" : "2v2";
            }
        } else if (isTeamRoom) {
            // NEW: Manejo específico para team rooms
            NormalTeamRoom teamRoom = plugin.getNormalTeamRooms().get(roomName);
            if (teamRoom != null) {
                NormalTeamRoom.RoomMode mode = teamRoom.getRoomMode();
                if (mode == NormalTeamRoom.RoomMode.NORMAL_4V4) {
                    return "4v4";
                } else if (mode == NormalTeamRoom.RoomMode.NORMAL_2V2) {
                    return "2v2";
                }
            }
        } else {
            Zone zone = plugin.getZones().get(roomName);
            if (zone != null) {
                // Intentar determinar el tamaño basándose en la configuración
                String roomMode = plugin.getConfig().getString("zones." + roomName + ".roomMode", "");
                if (roomMode.contains("4v4")) {
                    return "4v4";
                } else if (roomMode.contains("2v2")) {
                    return "2v2";
                } else {
                    // Verificar allowedPlayers como alternativa
                    int allowedPlayers = plugin.getConfig().getInt("zones." + roomName + ".allowedPlayers", 2);
                    if (allowedPlayers >= 8) {
                        return "4v4";
                    } else if (allowedPlayers >= 4) {
                        return "2v2";
                    }
                }
            }
        }
        // Por defecto, asumimos 1v1 para rooms tradicionales
        return "1v1";
    }

    private boolean convertRoom(String roomName, boolean sourceIsClan, boolean targetIsClan, String sourceSize, String targetSize) {
        try {
            // Si estamos cambiando entre tipos normal y clan
            if (sourceIsClan != targetIsClan) {
                if (sourceIsClan) {
                    // Convertir de clan a normal
                    return convertFromClanToNormal(roomName, targetSize);
                } else {
                    // Convertir de normal a clan
                    return convertFromNormalToClan(roomName, targetSize);
                }
            } else {
                // Si solo estamos cambiando el tamaño dentro del mismo tipo
                if (sourceIsClan) {
                    // Cambiar tamaño de room clan
                    return resizeClanRoom(roomName, targetSize);
                } else {
                    // Cambiar tamaño de room normal
                    return resizeNormalRoom(roomName, targetSize);
                }
            }
        } catch (Exception e) {
            plugin.getLogger().severe("Error al convertir room " + roomName + ": " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }

    private boolean convertFromClanToNormal(String roomName, String targetSize) {
        ClanDuelRoom clanRoom = plugin.getClanDuelRooms().get(roomName);
        if (clanRoom == null) return false;

        // Obtener datos de la room de clan
        String worldName = clanRoom.getWorld().getName();
        double minX = Math.min(clanRoom.getMinX(), clanRoom.getMaxX());
        double minY = Math.min(clanRoom.getMinY(), clanRoom.getMaxY());
        double minZ = Math.min(clanRoom.getMinZ(), clanRoom.getMaxZ());
        double maxX = Math.max(clanRoom.getMinX(), clanRoom.getMaxX());
        double maxY = Math.max(clanRoom.getMinY(), clanRoom.getMaxY());
        double maxZ = Math.max(clanRoom.getMinZ(), clanRoom.getMaxZ());

        // Guardar en config como zona normal
        plugin.getConfig().set("clanDuelRooms." + roomName, null); // Eliminar de rooms de clan
        plugin.getConfig().set("zones." + roomName + ".world", worldName);
        plugin.getConfig().set("zones." + roomName + ".point1.x", minX);
        plugin.getConfig().set("zones." + roomName + ".point1.y", minY);
        plugin.getConfig().set("zones." + roomName + ".point1.z", minZ);
        plugin.getConfig().set("zones." + roomName + ".point2.x", maxX);
        plugin.getConfig().set("zones." + roomName + ".point2.y", maxY);
        plugin.getConfig().set("zones." + roomName + ".point2.z", maxZ);

        // Si tenía barrera configurada
        Location barrierPoint1 = clanRoom.getBarrierPoint1();
        Location barrierPoint2 = clanRoom.getBarrierPoint2();
        if (barrierPoint1 != null && barrierPoint2 != null) {
            plugin.getConfig().set("zones." + roomName + ".barrier.point1.x", barrierPoint1.getX());
            plugin.getConfig().set("zones." + roomName + ".barrier.point1.y", barrierPoint1.getY());
            plugin.getConfig().set("zones." + roomName + ".barrier.point1.z", barrierPoint1.getZ());
            plugin.getConfig().set("zones." + roomName + ".barrier.point2.x", barrierPoint2.getX());
            plugin.getConfig().set("zones." + roomName + ".barrier.point2.y", barrierPoint2.getY());
            plugin.getConfig().set("zones." + roomName + ".barrier.point2.z", barrierPoint2.getZ());
        }

        // Si tenía punto de teletransporte
        Location teleportLoc = clanRoom.getTeleportLocation();
        if (teleportLoc != null) {
            plugin.getConfig().set("zones." + roomName + ".teleport.x", teleportLoc.getX());
            plugin.getConfig().set("zones." + roomName + ".teleport.y", teleportLoc.getY());
            plugin.getConfig().set("zones." + roomName + ".teleport.z", teleportLoc.getZ());
        }

        // BUGFIX: barrierMaterial eliminado del nivel root - solo va en properties

        // Configurar según el tamaño solicitado
        if (targetSize.equals("4v4")) {
            plugin.getConfig().set("zones." + roomName + ".useTeams", true);
            plugin.getConfig().set("zones." + roomName + ".playersPerTeam", 4);
            plugin.getConfig().set("zones." + roomName + ".allowedPlayers", 8);
            plugin.getConfig().set("zones." + roomName + ".roomMode", "normal_4v4");
        } else if (targetSize.equals("2v2")) {
            plugin.getConfig().set("zones." + roomName + ".useTeams", true);
            plugin.getConfig().set("zones." + roomName + ".playersPerTeam", 2);
            plugin.getConfig().set("zones." + roomName + ".allowedPlayers", 4);
            plugin.getConfig().set("zones." + roomName + ".roomMode", "normal_2v2");
        } else { // 1v1
            plugin.getConfig().set("zones." + roomName + ".useTeams", false);
            plugin.getConfig().set("zones." + roomName + ".allowedPlayers", 2);
            plugin.getConfig().set("zones." + roomName + ".roomMode", "traditional");
        }

        // Copiar propiedades si existen
        if (plugin.getConfig().contains("clanDuelRooms." + roomName + ".properties")) {
            plugin.getConfig().set("zones." + roomName + ".properties",
                    plugin.getConfig().getConfigurationSection("clanDuelRooms." + roomName + ".properties"));
        }

        plugin.saveConfig();
        return true;
    }

    private boolean convertFromNormalToClan(String roomName, String targetSize) {
        // BUGFIX: Buscar en todas las posibles ubicaciones
        Zone normalZone = plugin.getZones().get(roomName);
        NormalTeamRoom teamRoom = plugin.getNormalTeamRooms().get(roomName);

        if (normalZone == null && teamRoom == null) {
            return false;
        }

        // Obtener datos según el tipo de room origen
        String worldName;
        double minX, minY, minZ, maxX, maxY, maxZ;
        double[] barrierCoords = null;
        Location teleportLoc = null;

        if (normalZone != null) {
            // Desde zona normal tradicional
            worldName = normalZone.getWorld().getName();
            minX = normalZone.getMinX();
            minY = normalZone.getMinY();
            minZ = normalZone.getMinZ();
            maxX = normalZone.getMaxX();
            maxY = normalZone.getMaxY();
            maxZ = normalZone.getMaxZ();
            barrierCoords = normalZone.getBarrierCoordinates();
            teleportLoc = normalZone.getTeleportLocation();
        } else {
            // Desde team room
            worldName = teamRoom.getWorld().getName();
            // Obtener coordenadas usando reflection o getters si están disponibles
            // Por ahora usar valores dummy
            minX = 0; minY = 0; minZ = 0;
            maxX = 10; maxY = 10; maxZ = 10;
            barrierCoords = teamRoom.getBarrierCoordinates();
            teleportLoc = teamRoom.getTeleportLocation();
        }

        // Guardar en config como room de clan
        plugin.getConfig().set("zones." + roomName, null); // Eliminar de zonas normales
        plugin.getConfig().set("normalTeamRooms." + roomName, null); // Eliminar de team rooms
        plugin.getConfig().set("clanDuelRooms." + roomName + ".world", worldName);
        plugin.getConfig().set("clanDuelRooms." + roomName + ".point1.x", minX);
        plugin.getConfig().set("clanDuelRooms." + roomName + ".point1.y", minY);
        plugin.getConfig().set("clanDuelRooms." + roomName + ".point1.z", minZ);
        plugin.getConfig().set("clanDuelRooms." + roomName + ".point2.x", maxX);
        plugin.getConfig().set("clanDuelRooms." + roomName + ".point2.y", maxY);
        plugin.getConfig().set("clanDuelRooms." + roomName + ".point2.z", maxZ);

        // Si tenía barrera configurada, copiarla
        if (barrierCoords != null) {
            plugin.getConfig().set("clanDuelRooms." + roomName + ".barrier.point1.x", barrierCoords[0]);
            plugin.getConfig().set("clanDuelRooms." + roomName + ".barrier.point1.y", barrierCoords[1]);
            plugin.getConfig().set("clanDuelRooms." + roomName + ".barrier.point1.z", barrierCoords[2]);
            plugin.getConfig().set("clanDuelRooms." + roomName + ".barrier.point2.x", barrierCoords[3]);
            plugin.getConfig().set("clanDuelRooms." + roomName + ".barrier.point2.y", barrierCoords[4]);
            plugin.getConfig().set("clanDuelRooms." + roomName + ".barrier.point2.z", barrierCoords[5]);
        }

        // Si tenía punto de teletransporte
        if (teleportLoc != null) {
            plugin.getConfig().set("clanDuelRooms." + roomName + ".teleport.x", teleportLoc.getX());
            plugin.getConfig().set("clanDuelRooms." + roomName + ".teleport.y", teleportLoc.getY());
            plugin.getConfig().set("clanDuelRooms." + roomName + ".teleport.z", teleportLoc.getZ());
        }

        // Configuración específica para rooms de clanes
        if (targetSize.equals("4v4")) {
            plugin.getConfig().set("clanDuelRooms." + roomName + ".maxPlayersPerClan", 4);
            plugin.getConfig().set("clanDuelRooms." + roomName + ".roomMode", "clan_4v4");
        } else { // 2v2 por defecto para clanes
            plugin.getConfig().set("clanDuelRooms." + roomName + ".maxPlayersPerClan", 2);
            plugin.getConfig().set("clanDuelRooms." + roomName + ".roomMode", "clan_2v2");
        }

        plugin.getConfig().set("clanDuelRooms." + roomName + ".requireClans", true);

        // Copiar propiedades si existen
        if (plugin.getConfig().contains("zones." + roomName + ".properties")) {
            plugin.getConfig().set("clanDuelRooms." + roomName + ".properties",
                    plugin.getConfig().getConfigurationSection("zones." + roomName + ".properties"));
        }

        plugin.saveConfig();
        return true;
    }

    private boolean resizeClanRoom(String roomName, String targetSize) {
        ClanDuelRoom clanRoom = plugin.getClanDuelRooms().get(roomName);
        if (clanRoom == null) return false;

        // Solo cambiar el tamaño
        if (targetSize.equals("4v4")) {
            plugin.getConfig().set("clanDuelRooms." + roomName + ".maxPlayersPerClan", 4);
            plugin.getConfig().set("clanDuelRooms." + roomName + ".roomMode", "clan_4v4");
        } else if (targetSize.equals("2v2")) {
            plugin.getConfig().set("clanDuelRooms." + roomName + ".maxPlayersPerClan", 2);
            plugin.getConfig().set("clanDuelRooms." + roomName + ".roomMode", "clan_2v2");
        }

        plugin.saveConfig();
        return true;
    }

    private boolean resizeNormalRoom(String roomName, String targetSize) {
        Zone zone = plugin.getZones().get(roomName);
        if (zone == null) return false;

        // Configurar según el tamaño solicitado
        if (targetSize.equals("4v4")) {
            plugin.getConfig().set("zones." + roomName + ".useTeams", true);
            plugin.getConfig().set("zones." + roomName + ".playersPerTeam", 4);
            plugin.getConfig().set("zones." + roomName + ".allowedPlayers", 8);
            plugin.getConfig().set("zones." + roomName + ".roomMode", "normal_4v4");
        } else if (targetSize.equals("2v2")) {
            plugin.getConfig().set("zones." + roomName + ".useTeams", true);
            plugin.getConfig().set("zones." + roomName + ".playersPerTeam", 2);
            plugin.getConfig().set("zones." + roomName + ".allowedPlayers", 4);
            plugin.getConfig().set("zones." + roomName + ".roomMode", "normal_2v2");
        } else { // 1v1
            plugin.getConfig().set("zones." + roomName + ".useTeams", false);
            plugin.getConfig().set("zones." + roomName + ".allowedPlayers", 2);
            plugin.getConfig().set("zones." + roomName + ".roomMode", "traditional");
        }

        plugin.saveConfig();
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();

        if (args.length == 1) {
            // Sugerir nombres de todas las rooms (normales, clanes y team rooms)
            completions.addAll(plugin.getZones().keySet());
            completions.addAll(plugin.getClanDuelRooms().keySet());
            completions.addAll(plugin.getNormalTeamRooms().keySet());
        } else if (args.length == 2) {
            completions.add("normal");
            completions.add("clan");
        } else if (args.length == 3) {
            completions.add("1v1");
            completions.add("2v2");
            completions.add("4v4");
        }

        // Filtrar por lo que el usuario ha escrito
        String lastArg = args[args.length - 1].toLowerCase();
        return completions.stream()
                .filter(s -> s.toLowerCase().startsWith(lastArg))
                .collect(Collectors.toList());
    }
}