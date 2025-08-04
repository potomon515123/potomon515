package mp.kenimon;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.*;

public class ZoneWand {

    private final ZonePlugin plugin;
    private final Map<UUID, Location> firstPoints = new HashMap<>();
    private final Map<UUID, Location> secondPoints = new HashMap<>();
    private final Map<UUID, Location> barrierFirstPoints = new HashMap<>();
    private final Map<UUID, Location> barrierSecondPoints = new HashMap<>();
    private final Map<UUID, Location> teleportPoints = new HashMap<>();
    private final Map<UUID, Boolean> creatingClanZone = new HashMap<>();
    private final Map<UUID, WandSelectionMode> selectionModes = new HashMap<>();
    private final Map<UUID, String> editingZones = new HashMap<>();
    private final Map<UUID, Integer> particleTaskIds = new HashMap<>();
    private final Map<UUID, Boolean> creatingNormalTeams = new HashMap<>();
    private final Map<UUID, Integer> creatingRoomSize = new HashMap<>();

    public enum WandSelectionMode {
        MAIN_ZONE,
        BARRIER,
        TELEPORT
    }

    public ZoneWand(ZonePlugin plugin) {
        this.plugin = plugin;
    }

    private UUID getUUID() {
        // Toma el primer UUID de los mapas disponibles
        if (!firstPoints.isEmpty()) {
            return firstPoints.keySet().iterator().next();
        }
        if (!secondPoints.isEmpty()) {
            return secondPoints.keySet().iterator().next();
        }
        return null;
    }

    // Método sobrecargado para compatibilidad
    public void giveWand(Player player, boolean forClanZone) {
        giveWand(player, forClanZone, false, 2);
    }

    /**
     * Crea y entrega un hacha especial al jugador
     */
    public void giveWand(Player player, boolean forClanZone, boolean useTeams, int roomSize) {
        ItemStack wand = new ItemStack(Material.DIAMOND_AXE);
        ItemMeta meta = wand.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ChatColor.GOLD + "Hacha Creadora de Zonas");
            List<String> lore = new ArrayList<>();
            lore.add(ChatColor.AQUA + "Click Izquierdo: Seleccionar primer punto");
            lore.add(ChatColor.AQUA + "Click Derecho: Seleccionar segundo punto");

            if (forClanZone) {
                // Room de clanes (2v2 o 4v4)
                lore.add(ChatColor.RED + "Tipo: Zona de Clanes");
                if (roomSize == 4) {
                    lore.add(ChatColor.RED + "Modo: 4v4 con clanes");
                } else {
                    lore.add(ChatColor.RED + "Modo: 2v2 con clanes");
                }
            } else if (useTeams) {
                // Room normal con equipos (2v2 o 4v4)
                lore.add(ChatColor.GREEN + "Tipo: Zona Normal");
                if (roomSize == 4) {
                    lore.add(ChatColor.GREEN + "Modo: 4v4 normal");
                } else {
                    lore.add(ChatColor.GREEN + "Modo: 2v2 normal");
                }
            } else {
                // Room tradicional (1v1)
                lore.add(ChatColor.GREEN + "Tipo: Zona Normal");
                lore.add(ChatColor.GREEN + "Modo: Tradicional (1v1)");
            }

            lore.add(ChatColor.YELLOW + "Modo Selección: Zona Principal");
            meta.setLore(lore);
            wand.setItemMeta(meta);
        }

        player.getInventory().addItem(wand);
        creatingClanZone.put(player.getUniqueId(), forClanZone);
        creatingNormalTeams.put(player.getUniqueId(), useTeams);
        creatingRoomSize.put(player.getUniqueId(), roomSize);
        selectionModes.put(player.getUniqueId(), WandSelectionMode.MAIN_ZONE);

        Map<String, String> placeholders = MessageManager.placeholders();

        // Determinar correctamente el tipo y tamaño para el mensaje
        String roomType;
        if (forClanZone) {
            roomType = "clan " + roomSize + "v" + roomSize;
        } else if (useTeams) {
            roomType = "normal " + roomSize + "v" + roomSize;
        } else {
            roomType = "tradicional (1v1)";
        }

        placeholders.put("type", roomType);

        // Mantener los 2 mensajes como quiere el usuario
        plugin.getMessageManager().sendSuccess(player, "Has recibido el hacha para crear una room &b{type}", placeholders);
        plugin.getMessageManager().sendInfo(player, "Selecciona primero el &ePUNTO 1 &fcon &eclick izquierdo", null);

        startParticleEffect(player);
    }

    /**
     * Cambia el modo de selección del wand
     */
    public void setSelectionMode(Player player, WandSelectionMode mode) {
        UUID uuid = player.getUniqueId();
        selectionModes.put(uuid, mode);

        // Actualizar el lore del hacha
        ItemStack mainHand = player.getInventory().getItemInMainHand();
        if (isZoneWand(mainHand)) {
            ItemMeta meta = mainHand.getItemMeta();
            if (meta != null) {
                boolean isClan = creatingClanZone.getOrDefault(uuid, false);
                String type = isClan ? ChatColor.RED + "Tipo: Zona de Clanes" : ChatColor.GREEN + "Tipo: Zona Normal";
                String modeStr;

                switch (mode) {
                    case MAIN_ZONE:
                        modeStr = ChatColor.YELLOW + "Modo: Selección de Zona Principal";
                        break;
                    case BARRIER:
                        modeStr = ChatColor.YELLOW + "Modo: Selección de Barrera";
                        break;
                    case TELEPORT:
                        modeStr = ChatColor.YELLOW + "Modo: Selección de Punto de Teletransporte";
                        break;
                    default:
                        modeStr = ChatColor.YELLOW + "Modo: Desconocido";
                }

                meta.setLore(Arrays.asList(
                        ChatColor.AQUA + "Click Izquierdo: Seleccionar primer punto",
                        ChatColor.AQUA + "Click Derecho: Seleccionar segundo punto",
                        type,
                        modeStr,
                        editingZones.containsKey(uuid) ? ChatColor.GOLD + "Editando: " + editingZones.get(uuid) : ""
                ));
                mainHand.setItemMeta(meta);
            }
        }

        String modeName = "";
        switch (mode) {
            case MAIN_ZONE: modeName = "zona principal"; break;
            case BARRIER: modeName = "barrera"; break;
            case TELEPORT: modeName = "punto de teletransporte"; break;
        }

        Map<String, String> placeholders = MessageManager.placeholders();
        placeholders.put("mode", modeName);
        plugin.getMessageManager().sendSuccess(player, "Modo cambiado a: &f{mode}", placeholders);

        // Instrucciones específicas según el modo seleccionado
        switch (mode) {
            case MAIN_ZONE:
                plugin.getMessageManager().sendInfo(player, "Selecciona el &ePUNTO 1 &fcon &eclick izquierdo &fy el &ePUNTO 2 &fcon &eclick derecho", null);
                break;
            case BARRIER:
                plugin.getMessageManager().sendInfo(player, "Selecciona los puntos para la barrera que separará a los jugadores", null);
                break;
            case TELEPORT:
                plugin.getMessageManager().sendInfo(player, "Selecciona el punto donde los jugadores serán teletransportados al salir", null);
                break;
        }
    }

    /**
     * Inicia el modo de edición para una zona existente
     */
    public void startEditing(Player player, String zoneName, boolean isClanZone) {
        UUID uuid = player.getUniqueId();
        Map<String, String> placeholders = MessageManager.placeholders();
        placeholders.put("zone", zoneName);
        
        // BUGFIX: Auto-detectar tipo de room si existe en diferentes secciones
        String sectionPath = null;
        String roomType = null;
        
        if (isClanZone && plugin.getConfig().contains("clanDuelRooms." + zoneName)) {
            sectionPath = "clanDuelRooms";
            roomType = "clan";
        } else if (!isClanZone && plugin.getConfig().contains("zones." + zoneName)) {
            sectionPath = "zones";
            roomType = "normal";
        } else if (!isClanZone && plugin.getConfig().contains("normalTeamRooms." + zoneName)) {
            // NEW: Soporte para team rooms
            sectionPath = "normalTeamRooms";
            roomType = "team";
        } else {
            // Última verificación: buscar en todas las secciones
            if (plugin.getConfig().contains("clanDuelRooms." + zoneName)) {
                sectionPath = "clanDuelRooms";
                roomType = "clan";
            } else if (plugin.getConfig().contains("zones." + zoneName)) {
                sectionPath = "zones";
                roomType = "normal";
            } else if (plugin.getConfig().contains("normalTeamRooms." + zoneName)) {
                sectionPath = "normalTeamRooms";
                roomType = "team";
            }
        }
        
        if (sectionPath == null) {
            plugin.getMessageManager().sendError(player, "No existe ninguna zona con el nombre: &f{zone}", placeholders);
            return;
        }
        
        placeholders.put("type", roomType);

        // Marcar que está en modo edición
        editingZones.put(uuid, zoneName);
        creatingClanZone.put(uuid, isClanZone);

        // Cargar puntos existentes de la config
        ConfigurationSection section = plugin.getConfig().getConfigurationSection(sectionPath + "." + zoneName);
        if (section != null) {
            World world = Bukkit.getWorld(section.getString("world", "world"));
            if (world != null) {
                // Cargar puntos de zona principal
                if (section.contains("point1") && section.contains("point2")) {
                    ConfigurationSection p1 = section.getConfigurationSection("point1");
                    ConfigurationSection p2 = section.getConfigurationSection("point2");
                    if (p1 != null && p2 != null) {
                        Location loc1 = new Location(world, p1.getDouble("x"), p1.getDouble("y"), p1.getDouble("z"));
                        Location loc2 = new Location(world, p2.getDouble("x"), p2.getDouble("y"), p2.getDouble("z"));
                        firstPoints.put(uuid, loc1);
                        secondPoints.put(uuid, loc2);
                        plugin.getMessageManager().sendInfo(player, "Puntos principales cargados de la zona existente", null);
                    }
                }

                // Cargar puntos de barrera
                if (section.contains("barrier")) {
                    ConfigurationSection barrier = section.getConfigurationSection("barrier");
                    if (barrier != null && barrier.contains("point1") && barrier.contains("point2")) {
                        ConfigurationSection bp1 = barrier.getConfigurationSection("point1");
                        ConfigurationSection bp2 = barrier.getConfigurationSection("point2");
                        if (bp1 != null && bp2 != null) {
                            Location locB1 = new Location(world, bp1.getDouble("x"), bp1.getDouble("y"), bp1.getDouble("z"));
                            Location locB2 = new Location(world, bp2.getDouble("x"), bp2.getDouble("y"), bp2.getDouble("z"));
                            barrierFirstPoints.put(uuid, locB1);
                            barrierSecondPoints.put(uuid, locB2);
                            plugin.getMessageManager().sendInfo(player, "Puntos de barrera cargados de la zona existente", null);
                        }
                    }
                }

                // Cargar punto de teleporte
                if (section.contains("teleport")) {
                    ConfigurationSection tp = section.getConfigurationSection("teleport");
                    if (tp != null) {
                        Location locTP = new Location(world, tp.getDouble("x"), tp.getDouble("y"), tp.getDouble("z"));
                        teleportPoints.put(uuid, locTP);
                        plugin.getMessageManager().sendInfo(player, "Punto de teleporte cargado de la zona existente", null);
                    }
                }
            }
        }

        // Dar el hacha y establecer modo inicial
        ItemStack wand = new ItemStack(Material.DIAMOND_AXE);
        ItemMeta meta = wand.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ChatColor.GOLD + "Hacha Creadora de Zonas");
            meta.setLore(Arrays.asList(
                    ChatColor.AQUA + "Click Izquierdo: Seleccionar primer punto",
                    ChatColor.AQUA + "Click Derecho: Seleccionar segundo punto",
                    isClanZone ? ChatColor.RED + "Tipo: Zona de Clanes" : ChatColor.GREEN + "Tipo: Zona Normal",
                    ChatColor.YELLOW + "Modo: Selección de Zona Principal",
                    ChatColor.GOLD + "Editando: " + zoneName
            ));
            wand.setItemMeta(meta);
        }

        player.getInventory().addItem(wand);
        selectionModes.put(uuid, WandSelectionMode.MAIN_ZONE);

        plugin.getMessageManager().sendSuccess(player, "Has entrado en modo edición para la zona: &b{zone} &a({type})", placeholders);
        plugin.getMessageManager().sendInfo(player, "Usa &b/zonemode main &fpara editar la zona principal", null);
        plugin.getMessageManager().sendInfo(player, "Usa &b/zonemode barrier &fpara editar la barrera", null);
        plugin.getMessageManager().sendInfo(player, "Usa &b/zonemode teleport &fpara editar el punto de teletransporte", null);
        plugin.getMessageManager().sendInfo(player, "Usa &b/zonesave &fpara guardar los cambios", null);

        startParticleEffect(player);
    }

    /**
     * Guarda los cambios en una zona que se está editando
     */
    public boolean saveEditedZone(Player player) {
        UUID uuid = player.getUniqueId();
        Map<String, String> placeholders = MessageManager.placeholders();

        if (!editingZones.containsKey(uuid)) {
            plugin.getMessageManager().sendError(player, "No estás en modo edición. Usa &b/zoneedit &fprimero", null);
            return false;
        }

        String zoneName = editingZones.get(uuid);
        placeholders.put("zone", zoneName);
        boolean isClanZone = creatingClanZone.getOrDefault(uuid, false);
        String sectionPath = isClanZone ? "clanDuelRooms" : "zones";

        // Verificar si la zona existe
        if (!plugin.getConfig().contains(sectionPath + "." + zoneName)) {
            plugin.getMessageManager().sendError(player, "La zona que estabas editando ya no existe", null);
            editingZones.remove(uuid);
            return false;
        }

        World world = null;

        // Actualizar puntos principales si están disponibles
        if (firstPoints.containsKey(uuid) && secondPoints.containsKey(uuid)) {
            Location loc1 = firstPoints.get(uuid);
            Location loc2 = secondPoints.get(uuid);
            world = loc1.getWorld();

            plugin.getConfig().set(sectionPath + "." + zoneName + ".world", world.getName());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".point1.x", loc1.getX());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".point1.y", loc1.getY());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".point1.z", loc1.getZ());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".point2.x", loc2.getX());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".point2.y", loc2.getY());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".point2.z", loc2.getZ());
        } else {
            // Si no hay puntos principales, usar el mundo actual
            ConfigurationSection section = plugin.getConfig().getConfigurationSection(sectionPath + "." + zoneName);
            if (section != null) {
                world = Bukkit.getWorld(section.getString("world", "world"));
            }

            if (world == null) {
                world = player.getWorld();
            }
        }

        // Actualizar puntos de barrera si están disponibles
        if (barrierFirstPoints.containsKey(uuid) && barrierSecondPoints.containsKey(uuid)) {
            Location loc1 = barrierFirstPoints.get(uuid);
            Location loc2 = barrierSecondPoints.get(uuid);

            plugin.getConfig().set(sectionPath + "." + zoneName + ".barrier.point1.x", loc1.getX());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".barrier.point1.y", loc1.getY());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".barrier.point1.z", loc1.getZ());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".barrier.point2.x", loc2.getX());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".barrier.point2.y", loc2.getY());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".barrier.point2.z", loc2.getZ());
        }

        // Actualizar punto de teleporte si está disponible
        if (teleportPoints.containsKey(uuid)) {
            Location loc = teleportPoints.get(uuid);

            plugin.getConfig().set(sectionPath + "." + zoneName + ".teleport.x", loc.getX());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".teleport.y", loc.getY());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".teleport.z", loc.getZ());
        }

        // Guardar configuración
        plugin.saveConfig();
        plugin.getMessageManager().sendSuccess(player, "Cambios guardados para la zona: &b{zone}", placeholders);

        // Limpiar datos
        cancelParticleEffect(uuid);
        editingZones.remove(uuid);
        firstPoints.remove(uuid);
        secondPoints.remove(uuid);
        barrierFirstPoints.remove(uuid);
        barrierSecondPoints.remove(uuid);
        teleportPoints.remove(uuid);
        creatingClanZone.remove(uuid);
        selectionModes.remove(uuid);

        // Recargar configuración
        plugin.reloadPluginConfig();
        return true;
    }

    /**
     * Establece un punto según el modo de selección actual
     */
    public void setPoint(Player player, Location location, boolean isFirstPoint) {
        UUID uuid = player.getUniqueId();
        WandSelectionMode mode = selectionModes.getOrDefault(uuid, WandSelectionMode.MAIN_ZONE);

        Map<String, String> placeholders = MessageManager.placeholders();
        placeholders.put("x", String.valueOf(location.getBlockX()));
        placeholders.put("y", String.valueOf(location.getBlockY()));
        placeholders.put("z", String.valueOf(location.getBlockZ()));
        placeholders.put("world", location.getWorld().getName());

        switch (mode) {
            case MAIN_ZONE:
                if (isFirstPoint) {
                    firstPoints.put(uuid, location.clone());
                    plugin.getMessageManager().sendSuccess(player, "Primer punto seleccionado en: &f{x}, {y}, {z}", placeholders);
                    plugin.getMessageManager().sendInfo(player, "Ahora selecciona el &eSEGUNDO PUNTO &fcon &eclick derecho", null);
                } else {
                    secondPoints.put(uuid, location.clone());
                    plugin.getMessageManager().sendSuccess(player, "Segundo punto seleccionado en: &f{x}, {y}, {z}", placeholders);
                    plugin.getMessageManager().sendInfo(player, "Puedes continuar con la configuración de &ebarrera &fusando &b/zonemode barrier", null);
                }
                break;

            case BARRIER:
                if (isFirstPoint) {
                    barrierFirstPoints.put(uuid, location.clone());
                    plugin.getMessageManager().sendSuccess(player, "Primer punto de barrera seleccionado en: &f{x}, {y}, {z}", placeholders);
                    plugin.getMessageManager().sendInfo(player, "Ahora selecciona el &eSEGUNDO PUNTO DE BARRERA &fcon &eclick derecho", null);
                } else {
                    barrierSecondPoints.put(uuid, location.clone());
                    plugin.getMessageManager().sendSuccess(player, "Segundo punto de barrera seleccionado en: &f{x}, {y}, {z}", placeholders);
                    plugin.getMessageManager().sendInfo(player, "La barrera ha sido configurada. Puedes continuar con el &epunto de teletransporte &fusando &b/zonemode teleport", null);
                }
                break;

            case TELEPORT:
                teleportPoints.put(uuid, location.clone());
                plugin.getMessageManager().sendSuccess(player, "Punto de teletransporte seleccionado en: &f{x}, {y}, {z}", placeholders);
                plugin.getMessageManager().sendInfo(player, "Los jugadores serán teletransportados a este punto cuando no puedan entrar a la sala", null);
                plugin.getMessageManager().sendInfo(player, "¡Configuración completa! Usa &b/zonecreate <nombre> &fo &b/zonesave &fpara guardar los cambios", null);
                break;
        }
    }

    /**
     * Crea una nueva zona con los puntos seleccionados
     */
    public boolean createZone(Player player, String zoneName) {
        UUID uuid = player.getUniqueId();
        Map<String, String> placeholders = MessageManager.placeholders();
        placeholders.put("name", zoneName);

        if (!firstPoints.containsKey(uuid) || !secondPoints.containsKey(uuid)) {
            plugin.getMessageManager().sendError(player, "Necesitas seleccionar dos puntos principales antes de crear una zona", null);
            return false;
        }

        Location point1 = firstPoints.get(uuid);
        Location point2 = secondPoints.get(uuid);

        if (!point1.getWorld().equals(point2.getWorld())) {
            plugin.getMessageManager().sendError(player, "Los dos puntos principales deben estar en el mismo mundo", null);
            return false;
        }

        boolean isClanZone = creatingClanZone.getOrDefault(uuid, false);
        boolean useTeams = creatingNormalTeams.getOrDefault(uuid, false);
        int roomSize = creatingRoomSize.getOrDefault(uuid, 2);

        // Añadir información sobre el tipo de zona
        placeholders.put("type", isClanZone ? "Clan" : (useTeams ? "Equipos" : "Tradicional"));
        placeholders.put("size", roomSize + "v" + roomSize);

        // Datos opcionales de barrera
        Location barrierPoint1 = barrierFirstPoints.get(uuid);
        Location barrierPoint2 = barrierSecondPoints.get(uuid);

        // Datos opcionales de teleporte
        Location teleportPoint = teleportPoints.get(uuid);

        // Guardar en config.yml
        if (saveZoneToConfig(zoneName, player.getWorld().getName(),
                point1.getX(), point1.getY(), point1.getZ(),
                point2.getX(), point2.getY(), point2.getZ(),
                isClanZone, barrierPoint1, barrierPoint2, teleportPoint)) {

            plugin.getMessageManager().sendSuccess(player, "Zona &b{name} &acreada exitosamente", placeholders);
            plugin.getMessageManager().sendInfo(player, "Tipo: &f{type} {size}", placeholders);

            if (barrierPoint1 != null && barrierPoint2 != null) {
                plugin.getMessageManager().sendInfo(player, "Barrera configurada correctamente", null);
            } else {
                plugin.getMessageManager().sendWarning(player, "La barrera no fue configurada. Puedes añadirla luego editando la zona", null);
            }

            if (teleportPoint != null) {
                plugin.getMessageManager().sendInfo(player, "Punto de teletransporte configurado correctamente", null);
            } else {
                plugin.getMessageManager().sendWarning(player, "El punto de teletransporte no fue configurado. Puedes añadirlo luego", null);
            }

            // Limpiar datos de selección
            cancelParticleEffect(uuid);
            firstPoints.remove(uuid);
            secondPoints.remove(uuid);
            barrierFirstPoints.remove(uuid);
            barrierSecondPoints.remove(uuid);
            teleportPoints.remove(uuid);
            creatingClanZone.remove(uuid);
            selectionModes.remove(uuid);

            // Recargar configuración para aplicar cambios
            plugin.reloadPluginConfig();
            return true;
        } else {
            plugin.getMessageManager().sendError(player, "Error al crear la zona. El nombre ya existe o hubo un problema al guardar", null);
            return false;
        }
    }

    /**
     * Elimina una zona existente
     */
    public boolean deleteZone(Player player, String zoneName, boolean isClanZone) {
        Map<String, String> placeholders = MessageManager.placeholders();
        placeholders.put("zone", zoneName);
        
        // BUGFIX: Auto-detectar tipo de room si existe en diferentes secciones
        String sectionPath = null;
        String roomType = null;
        
        if (isClanZone && plugin.getConfig().contains("clanDuelRooms." + zoneName)) {
            sectionPath = "clanDuelRooms";
            roomType = "clan";
        } else if (!isClanZone && plugin.getConfig().contains("zones." + zoneName)) {
            sectionPath = "zones";
            roomType = "normal";
        } else if (!isClanZone && plugin.getConfig().contains("normalTeamRooms." + zoneName)) {
            // NEW: Soporte para team rooms
            sectionPath = "normalTeamRooms";
            roomType = "team";
        } else {
            // Última verificación: buscar en todas las secciones
            if (plugin.getConfig().contains("clanDuelRooms." + zoneName)) {
                sectionPath = "clanDuelRooms";
                roomType = "clan";
            } else if (plugin.getConfig().contains("zones." + zoneName)) {
                sectionPath = "zones";
                roomType = "normal";
            } else if (plugin.getConfig().contains("normalTeamRooms." + zoneName)) {
                sectionPath = "normalTeamRooms";
                roomType = "team";
            }
        }
        
        if (sectionPath == null) {
            plugin.getMessageManager().sendError(player, "No existe ninguna zona con el nombre: &f{zone}", placeholders);
            return false;
        }
        
        placeholders.put("type", roomType);

        // Eliminar la zona
        plugin.getConfig().set(sectionPath + "." + zoneName, null);

        // Guardar configuración
        plugin.saveConfig();
        plugin.getMessageManager().sendSuccess(player, "Zona &b{zone} &a({type}) eliminada correctamente", placeholders);

        // Recargar configuración para aplicar cambios
        plugin.reloadPluginConfig();
        return true;
    }

    /**
     * Cancela la edición o creación de una zona
     */
    public void cancelZoneCreation(Player player) {
        UUID uuid = player.getUniqueId();

        // Limpiar datos de selección
        cancelParticleEffect(uuid);
        firstPoints.remove(uuid);
        secondPoints.remove(uuid);
        barrierFirstPoints.remove(uuid);
        barrierSecondPoints.remove(uuid);
        teleportPoints.remove(uuid);
        creatingClanZone.remove(uuid);
        selectionModes.remove(uuid);
        editingZones.remove(uuid);

        plugin.getMessageManager().sendInfo(player, "Has cancelado la creación/edición de la zona", null);
    }

    /**
     * Guarda la zona en el archivo config.yml
     */
    private boolean saveZoneToConfig(String zoneName, String worldName,
                                     double x1, double y1, double z1,
                                     double x2, double y2, double z2,
                                     boolean isClanZone, Location barrierPoint1, Location barrierPoint2, Location teleportPoint) {
        UUID playerUUID = getPlayerUUID();
        boolean useTeams = creatingNormalTeams.getOrDefault(playerUUID, false);
        int roomSize = creatingRoomSize.getOrDefault(playerUUID, 2);

        String sectionPath = isClanZone ? "clanDuelRooms" : "zones";

        // Verificar si el nombre ya existe
        if (plugin.getConfig().contains(sectionPath + "." + zoneName)) {
            return false;
        }

        // Guardar datos de la zona
        plugin.getConfig().set(sectionPath + "." + zoneName + ".world", worldName);
        plugin.getConfig().set(sectionPath + "." + zoneName + ".point1.x", x1);
        plugin.getConfig().set(sectionPath + "." + zoneName + ".point1.y", y1);
        plugin.getConfig().set(sectionPath + "." + zoneName + ".point1.z", z1);
        plugin.getConfig().set(sectionPath + "." + zoneName + ".point2.x", x2);
        plugin.getConfig().set(sectionPath + "." + zoneName + ".point2.y", y2);
        plugin.getConfig().set(sectionPath + "." + zoneName + ".point2.z", z2);

        // Guardar datos de barrera
        if (barrierPoint1 != null && barrierPoint2 != null) {
            plugin.getConfig().set(sectionPath + "." + zoneName + ".barrier.point1.x", barrierPoint1.getX());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".barrier.point1.y", barrierPoint1.getY());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".barrier.point1.z", barrierPoint1.getZ());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".barrier.point2.x", barrierPoint2.getX());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".barrier.point2.y", barrierPoint2.getY());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".barrier.point2.z", barrierPoint2.getZ());
        }

        // Guardar datos de teleporte
        if (teleportPoint != null) {
            plugin.getConfig().set(sectionPath + "." + zoneName + ".teleport.x", teleportPoint.getX());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".teleport.y", teleportPoint.getY());
            plugin.getConfig().set(sectionPath + "." + zoneName + ".teleport.z", teleportPoint.getZ());
        }

        // Configuración específica según el tipo de sala
        if (isClanZone) {
            // Room de clanes (2v2 o 4v4)
            // Eliminado barrierMaterial del nivel root - solo lo pondremos en properties
            plugin.getConfig().set(sectionPath + "." + zoneName + ".requireClans", true);

            if (roomSize == 4) {
                // Room 4v4 de clanes (8 jugadores total)
                plugin.getConfig().set(sectionPath + "." + zoneName + ".maxPlayersPerClan", 4);
                plugin.getConfig().set(sectionPath + "." + zoneName + ".roomMode", "clan_4v4");
                // AÑADIR: Total de jugadores = 8
                plugin.getConfig().set(sectionPath + "." + zoneName + ".allowedPlayers", 8);
            } else {
                // Room 2v2 de clanes (4 jugadores total)
                plugin.getConfig().set(sectionPath + "." + zoneName + ".maxPlayersPerClan", 2);
                plugin.getConfig().set(sectionPath + "." + zoneName + ".roomMode", "clan_2v2");
                // AÑADIR: Total de jugadores = 4
                plugin.getConfig().set(sectionPath + "." + zoneName + ".allowedPlayers", 4);
            }
        } else if (useTeams) {
            // Room normal con equipos (sin clanes)
            // Eliminado barrierMaterial del nivel root - solo lo pondremos en properties
            plugin.getConfig().set(sectionPath + "." + zoneName + ".useTeams", true);
            plugin.getConfig().set(sectionPath + "." + zoneName + ".requireClans", false);

            if (roomSize == 4) {
                // Room 4v4 normal (8 jugadores total) - Will be loaded as NormalTeamRoom
                plugin.getConfig().set(sectionPath + "." + zoneName + ".playersPerTeam", 4);
                plugin.getConfig().set(sectionPath + "." + zoneName + ".allowedPlayers", 8);
                plugin.getConfig().set(sectionPath + "." + zoneName + ".roomMode", "normal_4v4");
            } else {
                // Room 2v2 normal (4 jugadores total) - Will be loaded as NormalTeamRoom
                plugin.getConfig().set(sectionPath + "." + zoneName + ".playersPerTeam", 2);
                plugin.getConfig().set(sectionPath + "." + zoneName + ".allowedPlayers", 4);
                plugin.getConfig().set(sectionPath + "." + zoneName + ".roomMode", "normal_2v2");
            }
        } else {
            // Room tradicional (1v1)
            // Eliminado barrierMaterial del nivel root - solo lo pondremos en properties
            plugin.getConfig().set(sectionPath + "." + zoneName + ".useTeams", false);
            plugin.getConfig().set(sectionPath + "." + zoneName + ".requireClans", false);
            plugin.getConfig().set(sectionPath + "." + zoneName + ".allowedPlayers", 2);
            plugin.getConfig().set(sectionPath + "." + zoneName + ".roomMode", "traditional");
        }

        // Configuración de propiedades por defecto
        plugin.getConfig().createSection(sectionPath + "." + zoneName + ".properties");
        plugin.getConfig().set(sectionPath + "." + zoneName + ".properties.keepInventory", false);
        plugin.getConfig().set(sectionPath + "." + zoneName + ".properties.combatLog", false);

        // Configurar el material de barrera SOLO en properties
        if (isClanZone) {
            plugin.getConfig().set(sectionPath + "." + zoneName + ".properties.barrierMaterial", "RED_STAINED_GLASS");
        } else {
            plugin.getConfig().set(sectionPath + "." + zoneName + ".properties.barrierMaterial", "GLASS");
        }

        // Guardar configuración
        plugin.saveConfig();
        return true;
    }

    private UUID getPlayerUUID() {
        // Toma el primer UUID de los mapas disponibles
        if (!firstPoints.isEmpty()) {
            return firstPoints.keySet().iterator().next();
        }
        if (!secondPoints.isEmpty()) {
            return secondPoints.keySet().iterator().next();
        }
        return null;
    }

    /**
     * Formatea una ubicación para mostrarla de forma legible
     */
    private String formatLocation(Location location) {
        return location.getWorld().getName() + " (" +
                (int)location.getX() + ", " +
                (int)location.getY() + ", " +
                (int)location.getZ() + ")";
    }

    /**
     * Comprueba si el objeto es un hacha creadora de zonas
     */
    public boolean isZoneWand(ItemStack item) {
        if (item == null || item.getType() != Material.DIAMOND_AXE) {
            return false;
        }

        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.hasDisplayName() &&
                meta.getDisplayName().equals(ChatColor.GOLD + "Hacha Creadora de Zonas");
    }

    /**
     * Inicia el efecto de partículas para mostrar las áreas seleccionadas
     */
    private void startParticleEffect(Player player) {
        UUID uuid = player.getUniqueId();

        // Cancelar tarea existente si la hay
        cancelParticleEffect(uuid);

        // Crear nueva tarea con referencia débil al jugador
        int taskId = new BukkitRunnable() {
            final UUID playerUUID = uuid;
            int emptyCheckCounter = 0;

            @Override
            public void run() {
                Player p = Bukkit.getPlayer(playerUUID);

                // Verificar si el jugador sigue válido
                if (p == null || !p.isOnline()) {
                    cancel();
                    particleTaskIds.remove(playerUUID);
                    plugin.getLogger().fine("Cancelando tarea de partículas para jugador desconectado: " + playerUUID);
                    return;
                }

                // Verificar si aún tiene el hacha en mano
                boolean hasWand = false;
                for (ItemStack item : p.getInventory().getContents()) {
                    if (item != null && isZoneWand(item)) {
                        hasWand = true;
                        break;
                    }
                }

                if (!hasWand) {
                    // Incrementar contador de verificación para evitar cancelaciones prematuras
                    emptyCheckCounter++;
                    if (emptyCheckCounter >= 5) { // Esperar 5 ticks para confirmar
                        cancel();
                        particleTaskIds.remove(playerUUID);
                        plugin.getLogger().fine("Cancelando tarea de partículas, no se encontró el hacha: " + playerUUID);
                        return;
                    }
                } else {
                    emptyCheckCounter = 0; // Reiniciar contador si se encuentra el hacha
                }

                // Mostrar partículas para zona principal (VERDE)
                if (firstPoints.containsKey(playerUUID) && secondPoints.containsKey(playerUUID)) {
                    showBoxParticles(p, firstPoints.get(playerUUID), secondPoints.get(playerUUID), Particle.VILLAGER_HAPPY);
                }

                // Mostrar partículas para barrera (ROJO)
                if (barrierFirstPoints.containsKey(playerUUID) && barrierSecondPoints.containsKey(playerUUID)) {
                    showBoxParticles(p, barrierFirstPoints.get(playerUUID), barrierSecondPoints.get(playerUUID), Particle.REDSTONE, Color.RED);
                }

                // Mostrar partículas para punto de teleporte (CELESTE/AGUA)
                if (teleportPoints.containsKey(playerUUID)) {
                    Location tp = teleportPoints.get(playerUUID);
                    for (int i = 0; i < 10; i++) {
                        p.spawnParticle(Particle.REDSTONE, tp.clone().add(0, 1, 0), 1,
                                new Particle.DustOptions(Color.AQUA, 1));
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 20L).getTaskId();

        // Guardar referencia del task tanto en esta clase como en el plugin principal
        particleTaskIds.put(uuid, taskId);
        plugin.getParticleTaskIds().put(uuid, taskId);
    }

    /**
     * Cancela el efecto de partículas
     */
    private void cancelParticleEffect(UUID uuid) {
        if (particleTaskIds.containsKey(uuid)) {
            Bukkit.getScheduler().cancelTask(particleTaskIds.get(uuid));
            particleTaskIds.remove(uuid);
        }
    }

    /**
     * Muestra partículas formando un cubo entre dos puntos
     */
    private void showBoxParticles(Player player, Location point1, Location point2, Particle particle) {
        // Para partículas normales
        showBoxParticles(player, point1, point2, particle, null);
    }

    /**
     * Muestra partículas formando un cubo entre dos puntos, con color para REDSTONE
     */
    private void showBoxParticles(Player player, Location point1, Location point2, Particle particle, Color color) {
        double minX = Math.min(point1.getX(), point2.getX());
        double minY = Math.min(point1.getY(), point2.getY());
        double minZ = Math.min(point1.getZ(), point2.getZ());
        double maxX = Math.max(point1.getX(), point2.getX());
        double maxY = Math.max(point1.getY(), point2.getY());
        double maxZ = Math.max(point1.getZ(), point2.getZ());

        // Dibuja las aristas del cubo
        showLineParticles(player, new Vector(minX, minY, minZ), new Vector(maxX, minY, minZ), particle, color);
        showLineParticles(player, new Vector(minX, minY, minZ), new Vector(minX, maxY, minZ), particle, color);
        showLineParticles(player, new Vector(minX, minY, minZ), new Vector(minX, minY, maxZ), particle, color);
        showLineParticles(player, new Vector(maxX, maxY, maxZ), new Vector(minX, maxY, maxZ), particle, color);
        showLineParticles(player, new Vector(maxX, maxY, maxZ), new Vector(maxX, minY, maxZ), particle, color);
        showLineParticles(player, new Vector(maxX, maxY, maxZ), new Vector(maxX, maxY, minZ), particle, color);
        showLineParticles(player, new Vector(maxX, minY, minZ), new Vector(maxX, maxY, minZ), particle, color);
        showLineParticles(player, new Vector(maxX, minY, minZ), new Vector(maxX, minY, maxZ), particle, color);
        showLineParticles(player, new Vector(minX, maxY, minZ), new Vector(maxX, maxY, minZ), particle, color);
        showLineParticles(player, new Vector(minX, maxY, minZ), new Vector(minX, maxY, maxZ), particle, color);
        showLineParticles(player, new Vector(minX, minY, maxZ), new Vector(maxX, minY, maxZ), particle, color);
        showLineParticles(player, new Vector(minX, minY, maxZ), new Vector(minX, maxY, maxZ), particle, color);
    }

    /**
     * Muestra partículas formando una línea entre dos puntos
     */
    private void showLineParticles(Player player, Vector from, Vector to, Particle particle, Color color) {
        World world = player.getWorld();
        Vector vector = to.clone().subtract(from);
        double length = vector.length();
        vector.normalize();

        // Densidad de partículas
        double space = 0.5;

        for (double i = 0; i < length; i += space) {
            Vector pos = from.clone().add(vector.clone().multiply(i));
            Location loc = new Location(world, pos.getX(), pos.getY(), pos.getZ());

            if (particle == Particle.REDSTONE && color != null) {
                player.spawnParticle(particle, loc, 1, new Particle.DustOptions(color, 1));
            } else {
                player.spawnParticle(particle, loc, 1, 0, 0, 0, 0);
            }
        }
    }

    /**
     * Método para cancelar todas las tareas de partículas
     * Debe llamarse desde onDisable del plugin
     */
    public void cancelAllParticleTasks() {
        for (UUID uuid : new HashSet<>(particleTaskIds.keySet())) {
            cancelParticleEffect(uuid);
        }
    }
}