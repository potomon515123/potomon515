package mp.kenimon;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.stream.Collectors;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.net.Inet4Address;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.Enumeration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.java.JavaPlugin;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

public class ZonePlugin extends JavaPlugin {

    private Map<String, Zone> zones = new HashMap<>();
    private DatabaseManager databaseManager;
    private BukkitTask barrierCheckTask;
    private Map<UUID, Zone> playerZoneMap = new HashMap<>();
    private FileConfiguration messages;
    private Licencias licenciasManager;
    private Economy economy;
    private ZoneWand zoneWand;
    private ZoneWandListener zoneWandListener;
    private BettingGUIListener bettingGUIListener;
    private MessageManager messageManager;

    // Mapa de rooms de clanes (cada key representa una room, ej. "room1", "room2", etc.)
    private Map<String, ClanDuelRoom> clanDuelRooms = new HashMap<>();
    
    // NEW: Mapa de rooms normales con equipos (2v2/4v4)
    private Map<String, NormalTeamRoom> normalTeamRooms = new HashMap<>();
    private NormalTeamRoomListener normalTeamListener;
    
    private final Map<UUID, Long> lastTeleportTime = new HashMap<>();
    private final Map<UUID, Integer> globalParticleTaskIds = new HashMap<>();
    private static final long TELEPORT_COOLDOWN_MS = 3000;
    // Mapa para almacenar los listeners de rooms de clanes (para desregistrarlos en reload)
    private Map<String, ClanDuelRoomListener> clanRoomListeners = new HashMap<>();
    private Map<UUID, Long> lastOverflowMessage = new HashMap<>();

    @Override
    public void onEnable() {
        try {
            getLogger().info("Iniciando ZonePlugin...");

            // Inicializar configuración
            getLogger().info("Cargando configuración...");
            saveDefaultConfig();
            saveDefaultMessages();
            loadMessages();

            // Verificar licencia
            getLogger().info("Verificando licencia...");
            licenciasManager = new Licencias(this);
            boolean licenseValid = licenciasManager.initialize();

            if (!licenseValid) {
                getLogger().severe("======================================");
                getLogger().severe("¡LICENCIA INVÁLIDA O NO ENCONTRADA!");
                getLogger().severe("El plugin no se iniciará correctamente.");
                getLogger().severe("Por favor, edita el archivo licencia.yml");
                getLogger().severe("y añade tu clave de licencia.");
                getLogger().severe("======================================");

                // Desactivar el plugin
                getServer().getPluginManager().disablePlugin(this);
                return;
            }

            databaseManager = new DatabaseManager(this);

            messageManager = new MessageManager(this);

            // Configurar economía
            getLogger().info("Configurando economía...");
            if (!setupEconomy()) {
                getLogger().severe("Vault no se encontró o no se pudo configurar la economía. Deshabilitando plugin.");
                getServer().getPluginManager().disablePlugin(this);
                return;
            }

            bettingGUIListener = new BettingGUIListener(this);

            // BUGFIX: Validar configuración antes de cargar zonas
            getLogger().info("Validando configuración...");
            if (!validateConfig()) {
                getLogger().warning("Se encontraron problemas en la configuración. Revisa config.yml");
            }
            
            // Cargar zonas
            getLogger().info("Cargando zonas...");
            loadZones();
            
            // NEW: Cargar rooms normales con equipos (2v2/4v4)
            getLogger().info("Cargando normal team rooms...");
            loadNormalTeamRooms();

            startBarrierCheckTask();

            // BUGFIX: Añadir tarea de limpieza de memoria para evitar memory leaks
            startMemoryCleanupTask();

            getLogger().info("Verificando y limpiando barreras activas...");
            Bukkit.getScheduler().runTaskLater(this, () -> {
                // Limpiar barreras de rooms normales
                for (Zone zone : zones.values()) {
                    if (zone.isBarrierActive()) {
                        getLogger().info("Removiendo barrera activa en room: " + zone.getName());
                        zone.removeBarrier();
                    }
                }

                // Limpiar barreras de rooms de clanes
                for (ClanDuelRoom room : clanDuelRooms.values()) {
                    if (room.isBarrierActive()) {
                        getLogger().info("Removiendo barrera activa en room de clanes: " + room.getName());
                        room.removeBarrier();
                    }
                }

                getLogger().info("Limpieza de barreras completada.");
            }, 20L); // Esperar 1 segundo después de cargar el plugin para asegurar que todo esté listo

            Bukkit.getScheduler().scheduleSyncRepeatingTask(this, new Runnable() {
                @Override
                public void run() {
                    // Obtener zonas con barrera activa
                    List<Zone> activeBarrierZones = zones.values().stream()
                            .filter(Zone::isBarrierActive)
                            .collect(Collectors.toList());

                    if (activeBarrierZones.isEmpty()) return;

                    // BUGFIX: Limpiar entradas antiguas del mapa de cooldown de manera thread-safe
                    long currentTime = System.currentTimeMillis();
                    synchronized (lastTeleportTime) {
                        Iterator<Map.Entry<UUID, Long>> iterator = lastTeleportTime.entrySet().iterator();
                        while (iterator.hasNext()) {
                            Map.Entry<UUID, Long> entry = iterator.next();
                            if ((currentTime - entry.getValue()) > TELEPORT_COOLDOWN_MS * 2) {
                                iterator.remove();
                            }
                        }
                    }

                    // Verificar todos los jugadores
                    for (Player player : Bukkit.getOnlinePlayers()) {
                        // Solo verificar zonas cercanas para mejor rendimiento
                        for (Zone zone : activeBarrierZones) {
                            // Verificar rápido si está cerca
                            if (!isPlayerNearZone(player.getLocation(), zone, 15.0)) {
                                continue;
                            }

                            // Verificar y manejar teletransporte
                            handleBarrierTouch(player, zone);
                        }
                    }
                }
            }, 5L, 5L);

            // Inicializar ZoneWand
            getLogger().info("Inicializando herramientas de creación de zonas...");
            zoneWand = new ZoneWand(this);

            KrCommand krCommand = new KrCommand(this, zoneWand);
            getCommand("kr").setExecutor(krCommand);
            getCommand("kr").setTabCompleter(krCommand);

            getServer().getPluginManager().registerEvents(bettingGUIListener, this);
            getServer().getPluginManager().registerEvents(new CombatListener(this, bettingGUIListener), this);

            // Registrar eventos básicos
            getServer().getPluginManager().registerEvents(new RoomDamageListener(this), this);
            getLogger().info("Registrando eventos del plugin...");
            getServer().getPluginManager().registerEvents(new ZoneListener(this), this);
            getServer().getPluginManager().registerEvents(new BarrierListener(), this);
            getServer().getPluginManager().registerEvents(new RoomKillListener(this), this);
            getServer().getPluginManager().registerEvents(new ZoneWandListener(this, zoneWand), this);
            
            // NEW: Registrar listener para rooms normales con equipos
            normalTeamListener = new NormalTeamRoomListener(this, normalTeamRooms);
            getServer().getPluginManager().registerEvents(normalTeamListener, this);

            // Registrar comandos
            getLogger().info("Registrando comandos...");
            getCommand("zonepropiedades").setExecutor(new ZonePropertiesCommand(this));
            getCommand("zoneplugin").setExecutor(new ZoneCommand(this));
            getCommand("apostar").setExecutor(new BettingGUI(this));
            getCommand("zoneconvert").setExecutor(new RoomConversionCommand(this));
            getCommand("zonetp").setExecutor(new RoomCommandsManager(this));
            getCommand("zonerename").setExecutor(new RoomCommandsManager(this));
            getCommand("zonetp").setTabCompleter(new RoomCommandsManager(this));
            getCommand("zonerename").setTabCompleter(new RoomCommandsManager(this));

            // Verificar que los comandos del wand existan en plugin.yml
            if (getCommand("zonewand") == null || getCommand("zonecreate") == null) {
                getLogger().severe("¡Los comandos zonewand y/o zonecreate no están registrados en plugin.yml!");
                getLogger().severe("Por favor, añade estos comandos al archivo plugin.yml");
            } else {
                ZoneCreateCommand zoneCreateCmd = new ZoneCreateCommand(this, zoneWand);
                getCommand("zonewand").setExecutor(zoneCreateCmd);
                getCommand("zonecreate").setExecutor(zoneCreateCmd);
                getCommand("zonedelete").setExecutor(zoneCreateCmd);
                getCommand("zonemode").setExecutor(zoneCreateCmd);
                getCommand("zoneedit").setExecutor(zoneCreateCmd);
                getCommand("zonesave").setExecutor(zoneCreateCmd);
                getCommand("zonecancel").setExecutor(zoneCreateCmd);
        
            }

            // Cargar las rooms de clanes
            getLogger().info("Cargando rooms de clanes...");
            clanDuelRooms = cargarClanDuelRoomsDesdeConfig();
            for (Map.Entry<String, ClanDuelRoom> entry : clanDuelRooms.entrySet()) {
                ClanDuelRoomListener listener = new ClanDuelRoomListener(this, entry.getValue());
                clanRoomListeners.put(entry.getKey(), listener);
                getServer().getPluginManager().registerEvents(listener, this);
            }

            // Inicializar RoomKillsManager
            getLogger().info("Inicializando sistema de kills...");
            RoomKillsManager.init(this);

            // Inicializar RoomStatsManager
            getLogger().info("Inicializando sistema de estadísticas extendidas...");
            RoomStatsManager.init(this);

            // Registrar PlaceholderAPI expansion
            getLogger().info("Registrando expansión de PlaceholderAPI...");
            try {
                new ZonePluginPlaceholderExpansion(this).register();
            } catch (Exception e) {
                getLogger().warning("Error al registrar expansión de PlaceholderAPI: " + e.getMessage());
                // No desactivar por este error
            }

            // Inicializar RoomBetsManager
            getLogger().info("Inicializando sistema de apuestas...");
            RoomBetsManager.setPluginInstance(this);

            getLogger().info("ZonePlugin activado correctamente");

        } catch (Exception e) {
            getLogger().severe("Error crítico durante la inicialización del plugin:");
            e.printStackTrace();
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        try {
            getLogger().info("Desactivando ZonePlugin...");

            // Cancelar tareas programadas
            if (barrierCheckTask != null) {
                barrierCheckTask.cancel();
                barrierCheckTask = null;
            }

            // Cancelar todas las tareas asociadas con este plugin
            Bukkit.getScheduler().cancelTasks(this);

            BarrierDetectionCache.clearCache();

            // Limpiar barreras activas
            getLogger().info("Limpiando barreras activas...");
            for (Zone zone : zones.values()) {
                if (zone.isBarrierActive()) {
                    zone.removeBarrier();
                }
            }
            for (ClanDuelRoom room : clanDuelRooms.values()) {
                if (room.isBarrierActive()) {
                    room.removeBarrier();
                }
            }

            // Cerrar la conexión a la base de datos
            if (databaseManager != null) {
                databaseManager.closePool();
            }

            // Cancelar todas las tareas de partículas pendientes
            for (int taskId : globalParticleTaskIds.values()) {
                Bukkit.getScheduler().cancelTask(taskId);
            }
            globalParticleTaskIds.clear();

            // BUGFIX: Limpiar recursos en memoria y prevenir memory leaks
            zones.clear();
            playerZoneMap.clear();
            clanDuelRooms.clear();
            clanRoomListeners.clear();
            
            // Limpiar mapas de cooldowns y prevenir memory leaks
            lastTeleportTime.clear();
            lastOverflowMessage.clear();

            getLogger().info("ZonePlugin desactivado correctamente.");
        } catch (Exception e) {
            getLogger().severe("Error al desactivar ZonePlugin:");
            e.printStackTrace();
        }
    }

    /**
     * Verifica si un jugador está cerca de una zona con un margen extra para evitar puntos ciegos
     */
    private boolean isPlayerNearZone(Location playerLoc, Zone zone, double distance) {
        if (!playerLoc.getWorld().equals(zone.getWorld())) return false;

        double[] barrierCoords = zone.getBarrierCoordinates();
        if (barrierCoords == null) return false;

        double minX = barrierCoords[0];
        double minY = barrierCoords[1];
        double minZ = barrierCoords[2];
        double maxX = barrierCoords[3];
        double maxY = barrierCoords[4];
        double maxZ = barrierCoords[5];

        // Agregar margen para detectar jugadores que están cerca pero no exactamente en la barrera
        double margin = distance;

        double px = playerLoc.getX();
        double py = playerLoc.getY();
        double pz = playerLoc.getZ();

        // Verificar si el jugador está dentro del área extendida
        return px >= minX - margin && px <= maxX + margin &&
                py >= minY - margin && py <= maxY + margin &&
                pz >= minZ - margin && pz <= maxZ + margin;
    }

    // Método getter para acceder a BettingGUIListener
    public BettingGUIListener getBettingGUIListener() {
        return bettingGUIListener;
    }
    
    // NEW: Getter para acceder a NormalTeamRooms
    public Map<String, NormalTeamRoom> getNormalTeamRooms() {
        return normalTeamRooms;
    }
    
    // NEW: Métodos para configuración de team rooms
    public int getTeamRoomCooldownTime() {
        return getConfig().getInt("normalTeamRooms.cooldownTime", 5);
    }
    
    public int getTeamRoomDeathBarrierCooldown() {
        return getConfig().getInt("normalTeamRooms.deathBarrierCooldown", 10);
    }
    
    public boolean isTeamRoomFriendlyFireEnabled() {
        return getConfig().getBoolean("normalTeamRooms.friendlyFireEnabled", false);
    }
    
    public boolean isTeamRoomAutoBalanceEnabled() {
        return getConfig().getBoolean("normalTeamRooms.autoBalanceTeams", true);
    }
    
    // NEW: Métodos para modo debug
    public boolean isDebugEnabled() {
        return getConfig().getBoolean("debug.enabled", false);
    }
    
    public void debugLog(String component, String message) {
        if (!isDebugEnabled()) return;
        
        boolean componentEnabled = getConfig().getBoolean("debug.components." + component, true);
        if (componentEnabled) {
            getLogger().info("[DEBUG-" + component.toUpperCase() + "] " + message);
        }
    }

    public void loadZones() {
        zones.clear();
        FileConfiguration config = getConfig();
        ConfigurationSection zonesSection = config.getConfigurationSection("zones");
        if (zonesSection == null) {
            getLogger().warning("No se han definido zonas en el config.yml");
            return;
        }
        for (String zoneName : zonesSection.getKeys(false)) {
            ConfigurationSection zoneSection = zonesSection.getConfigurationSection(zoneName);
            if (zoneSection == null) continue;
            String worldName = zoneSection.getString("world");
            World world = getServer().getWorld(worldName);
            if (world == null) {
                getLogger().warning("El mundo " + worldName + " para la zona " + zoneName + " no existe.");
                continue;
            }
            ConfigurationSection point1 = zoneSection.getConfigurationSection("point1");
            ConfigurationSection point2 = zoneSection.getConfigurationSection("point2");
            if (point1 == null || point2 == null) {
                getLogger().warning("La zona " + zoneName + " no tiene definidas correctamente 'point1' y 'point2'.");
                continue;
            }
            double x1 = point1.getDouble("x");
            double y1 = point1.getDouble("y");
            double z1 = point1.getDouble("z");
            double x2 = point2.getDouble("x");
            double y2 = point2.getDouble("y");
            double z2 = point2.getDouble("z");
            double minX = Math.min(x1, x2);
            double minY = Math.min(y1, y2);
            double minZ = Math.min(z1, z2);
            double maxX = Math.max(x1, x2);
            double maxY = Math.max(y1, y2);
            double maxZ = Math.max(z1, z2);

            Zone zone = new Zone(zoneName, world, minX, minY, minZ, maxX, maxY, maxZ);
            zone.setAllowedPlayers(config.getInt("allowedPlayers", 2));
            zone.setCooldownTime(config.getInt("cooldownTime", 30));
            int deathBarrierCooldown = zoneSection.getInt("deathBarrierCooldown", config.getInt("deathBarrierCooldown", 10));
            zone.setDeathBarrierCooldown(deathBarrierCooldown);

            ConfigurationSection barrierSection = zoneSection.getConfigurationSection("barrier");
            if (barrierSection != null) {
                ConfigurationSection bpoint1 = barrierSection.getConfigurationSection("point1");
                ConfigurationSection bpoint2 = barrierSection.getConfigurationSection("point2");
                if (bpoint1 != null && bpoint2 != null) {
                    double bx1 = bpoint1.getDouble("x");
                    double by1 = bpoint1.getDouble("y");
                    double bz1 = bpoint1.getDouble("z");
                    double bx2 = bpoint2.getDouble("x");
                    double by2 = bpoint2.getDouble("y");
                    double bz2 = bpoint2.getDouble("z");
                    zone.setBarrierArea(bx1, by1, bz1, bx2, by2, bz2);
                }
            }
            ConfigurationSection tpSection = zoneSection.getConfigurationSection("teleport");
            if (tpSection != null) {
                double tx = tpSection.getDouble("x");
                double ty = tpSection.getDouble("y");
                double tz = tpSection.getDouble("z");
                zone.setTeleportLocation(new Location(world, tx, ty, tz));
            }

            ConfigurationSection propsSection = zoneSection.getConfigurationSection("properties");
            if (propsSection != null) {
                ZoneProperties properties = ZoneProperties.fromConfig(propsSection);
                zone.setProperties(properties);
            } else {
                // BUGFIX: Si no hay propiedades avanzadas, usar material por defecto
                // Ya no leer barrierMaterial del nivel root - solo de properties
                zone.setBarrierMaterial(Material.GLASS);
            }

            // Only load traditional rooms in Zone (2v2/4v4 handled separately)
            String roomMode = zoneSection.getString("roomMode", "traditional");
            if (roomMode.equals("traditional")) {
                zones.put(zoneName, zone);
                getLogger().info("Zona tradicional cargada: " + zoneName);
            } else {
                // 2v2/4v4 rooms will be loaded in loadNormalTeamRooms()
                getLogger().info("Zona " + zoneName + " (" + roomMode + ") será cargada como NormalTeamRoom");
            }
        }
    }
    
    /**
     * Carga rooms normales con equipos (2v2/4v4) desde la configuración
     */
    public void loadNormalTeamRooms() {
        normalTeamRooms.clear();
        FileConfiguration config = getConfig();
        ConfigurationSection zonesSection = config.getConfigurationSection("zones");
        if (zonesSection == null) {
            getLogger().warning("No se han definido zonas en el config.yml");
            return;
        }
        
        for (String zoneName : zonesSection.getKeys(false)) {
            ConfigurationSection zoneSection = zonesSection.getConfigurationSection(zoneName);
            if (zoneSection == null) continue;
            
            // Solo cargar rooms 2v2/4v4
            String roomMode = zoneSection.getString("roomMode", "traditional");
            if (!roomMode.equals("normal_2v2") && !roomMode.equals("normal_4v4")) {
                continue; // Skip traditional rooms
            }
            
            String worldName = zoneSection.getString("world");
            World world = getServer().getWorld(worldName);
            if (world == null) {
                getLogger().warning("El mundo " + worldName + " para la team room " + zoneName + " no existe.");
                continue;
            }
            
            ConfigurationSection point1 = zoneSection.getConfigurationSection("point1");
            ConfigurationSection point2 = zoneSection.getConfigurationSection("point2");
            if (point1 == null || point2 == null) {
                getLogger().warning("La team room " + zoneName + " no tiene definidas correctamente 'point1' y 'point2'.");
                continue;
            }
            
            double x1 = point1.getDouble("x");
            double y1 = point1.getDouble("y");
            double z1 = point1.getDouble("z");
            double x2 = point2.getDouble("x");
            double y2 = point2.getDouble("y");
            double z2 = point2.getDouble("z");
            double minX = Math.min(x1, x2);
            double minY = Math.min(y1, y2);
            double minZ = Math.min(z1, z2);
            double maxX = Math.max(x1, x2);
            double maxY = Math.max(y1, y2);
            double maxZ = Math.max(z1, z2);
            
            // Determine room mode
            NormalTeamRoom.RoomMode mode = roomMode.equals("normal_4v4") ? 
                NormalTeamRoom.RoomMode.NORMAL_4V4 : NormalTeamRoom.RoomMode.NORMAL_2V2;
            
            NormalTeamRoom teamRoom = new NormalTeamRoom(zoneName, world, minX, minY, minZ, maxX, maxY, maxZ, mode, this);
            
            // Configure barrier area if available
            ConfigurationSection barrierSection = zoneSection.getConfigurationSection("barrier");
            if (barrierSection != null) {
                ConfigurationSection bpoint1 = barrierSection.getConfigurationSection("point1");
                ConfigurationSection bpoint2 = barrierSection.getConfigurationSection("point2");
                if (bpoint1 != null && bpoint2 != null) {
                    double bx1 = bpoint1.getDouble("x");
                    double by1 = bpoint1.getDouble("y");
                    double bz1 = bpoint1.getDouble("z");
                    double bx2 = bpoint2.getDouble("x");
                    double by2 = bpoint2.getDouble("y");
                    double bz2 = bpoint2.getDouble("z");
                    teamRoom.setBarrierArea(bx1, by1, bz1, bx2, by2, bz2);
                }
            }
            
            // Set teleport location if available
            ConfigurationSection tpSection = zoneSection.getConfigurationSection("teleport");
            if (tpSection != null) {
                double tx = tpSection.getDouble("x");
                double ty = tpSection.getDouble("y");
                double tz = tpSection.getDouble("z");
                teamRoom.setTeleportLocation(new Location(world, tx, ty, tz));
            }
            
            // Configure properties if available
            ConfigurationSection propsSection = zoneSection.getConfigurationSection("properties");
            if (propsSection != null) {
                ZoneProperties properties = ZoneProperties.fromConfig(propsSection);
                teamRoom.setProperties(properties);
            } else {
                // Default barrier material
                teamRoom.getProperties().setBarrierMaterial(Material.GLASS);
            }
            
            normalTeamRooms.put(zoneName, teamRoom);
            getLogger().info("Team room cargada: " + zoneName + " (" + roomMode + ")");
        }
    }

    /**
     * Carga múltiples rooms de clanes desde la sección "clanDuelRooms" del config.yml.
     */
    public Map<String, ClanDuelRoom> cargarClanDuelRoomsDesdeConfig() {
        Map<String, ClanDuelRoom> rooms = new HashMap<>();
        FileConfiguration config = getConfig();
        ConfigurationSection roomsSection = config.getConfigurationSection("clanDuelRooms");
        if (roomsSection == null) {
            getLogger().warning("No se han definido rooms de clanes en el config.yml");
            return rooms;
        }
        for (String roomKey : roomsSection.getKeys(false)) {
            ConfigurationSection section = roomsSection.getConfigurationSection(roomKey);
            if (section == null) continue;
            String worldName = section.getString("world", "world");
            World world = getServer().getWorld(worldName);
            if (world == null) {
                getLogger().warning("El mundo " + worldName + " para room " + roomKey + " no existe.");
                continue;
            }
            // Zona general de la room
            ConfigurationSection point1 = section.getConfigurationSection("point1");
            ConfigurationSection point2 = section.getConfigurationSection("point2");
            if (point1 == null || point2 == null) {
                getLogger().warning("La room " + roomKey + " no tiene definidas correctamente 'point1' y 'point2'.");
                continue;
            }
            double x1 = point1.getDouble("x");
            double y1 = point1.getDouble("y");
            double z1 = point1.getDouble("z");
            double x2 = point2.getDouble("x");
            double y2 = point2.getDouble("y");
            double z2 = point2.getDouble("z");
            double minX = Math.min(x1, x2);
            double minY = Math.min(y1, y2);
            double minZ = Math.min(z1, z2);
            double maxX = Math.max(x1, x2);
            double maxY = Math.max(y1, y2);
            double maxZ = Math.max(z1, z2);
            ClanDuelRoom room = new ClanDuelRoom(roomKey, world, minX, minY, minZ, maxX, maxY, maxZ);

            // Teletransporte para overflow
            ConfigurationSection tpSection = section.getConfigurationSection("teleport");
            if (tpSection != null) {
                double tx = tpSection.getDouble("x", 0);
                double ty = tpSection.getDouble("y", 64);
                double tz = tpSection.getDouble("z", 0);
                room.setTeleportLocation(new Location(world, tx, ty, tz));
            }
            // Región de la barrera
            ConfigurationSection barrierSec = section.getConfigurationSection("barrier");
            if (barrierSec != null) {
                ConfigurationSection bpt1 = barrierSec.getConfigurationSection("point1");
                ConfigurationSection bpt2 = barrierSec.getConfigurationSection("point2");
                if (bpt1 != null && bpt2 != null) {
                    double bx1 = bpt1.getDouble("x");
                    double by1 = bpt1.getDouble("y");
                    double bz1 = bpt1.getDouble("z");
                    double bx2 = bpt2.getDouble("x");
                    double by2 = bpt2.getDouble("y");
                    double bz2 = bpt2.getDouble("z");
                    room.setBarrierArea(bx1, by1, bz1, bx2, by2, bz2);
                }
            }
            // BUGFIX: Material de la barrera - solo usar el de properties, no del nivel root
            // El barrierMaterial se manejará en las propiedades de la room
            room.setBarrierMaterial(Material.GLASS); // Por defecto

            // Configurar el número máximo de jugadores por clan (2v2 o 4v4)
            int maxPlayersPerClan = section.getInt("maxPlayersPerClan", 2); // Por defecto 2v2
            room.setMaxPlayersPerClan(maxPlayersPerClan);

            rooms.put(roomKey, room);
            getLogger().info("Room de clanes cargada: " + roomKey);
        }
        return rooms;
    }

    public Map<String, Zone> getZones() {
        return zones;
    }

    public Map<UUID, Zone> getPlayerZoneMap() {
        return playerZoneMap;
    }

    public Map<String, ClanDuelRoom> getClanDuelRooms() {
        return clanDuelRooms;
    }

    public Map<String, ClanDuelRoomListener> getClanRoomListeners() {
        return clanRoomListeners;
    }

    public NormalTeamRoomListener getNormalTeamRoomListener() {
        return normalTeamListener;
    }

    public FileConfiguration getMessages() {
        return messages;
    }


    /**
     * Obtiene un mensaje del archivo de configuración y reemplaza placeholders.
     */
    public String getMessage(String key, Map<String, String> placeholders) {
        // Buscar el mensaje en messages.yml
        String message = null;
        String prefix = messages.getString("prefix", "&x&4&1&A&B&F&F&lR&x&3&9&A&6&F&D&lO&x&3&2&A&2&F&A&lO&x&2&A&9&D&F&8&lM&x&2&F&A&3&F&F&lS&x&2&F&A&3&F&F&l &7» ");

        // BUGFIX: Solo mostrar debug si es para mensajes específicos, no para placeholders
        boolean shouldDebug = isDebugEnabled() && !key.startsWith("placeholder.");

        if (shouldDebug) {
            debugLog("message-system", "Prefix cargado: '" + prefix + "'");
        }

        // Lista de posibles ubicaciones del mensaje
        String[] possiblePaths = {
                "messages." + key,
                key,
                "bettingSystem." + key,
                "bets." + key,
                "bettingRoom." + key,
                "placeholder." + key,
                "barrier." + key,
                "admin." + key,
                "error." + key,
                "command." + key,
                "teamRoom." + key  // NUEVO: Añadido para mensajes de team rooms
        };

        // Buscar en messages.yml primero
        for (String path : possiblePaths) {
            message = messages.getString(path);
            if (message != null) break;
        }

        // Si no se encuentra, usar un mensaje predeterminado
        if (message == null) {
            message = getDefaultMessage(key);
            // BUGFIX: Solo avisar para mensajes importantes, no placeholders
            if (shouldDebug) {
                debugLog("message-system", "Mensaje no encontrado para clave '" + key + "', usando predeterminado: '" + message + "'");
            }
        }

        // Crear un nuevo mapa que incluya el prefijo
        Map<String, String> allPlaceholders = new HashMap<>();
        allPlaceholders.put("prefix", prefix);

        // Añadir los placeholders proporcionados por el usuario
        if (placeholders != null) {
            allPlaceholders.putAll(placeholders);
        }

        // BUGFIX: Solo debug para mensajes reales, no placeholders
        if (shouldDebug) {
            debugLog("message-system", "Procesando mensaje '" + key + "': " + message);
            debugLog("message-system", "Placeholders disponibles: " + allPlaceholders);
        }

        // Reemplazar todos los placeholders
        for (Map.Entry<String, String> entry : allPlaceholders.entrySet()) {
            message = message.replace("{" + entry.getKey() + "}", entry.getValue());
            message = message.replace("%" + entry.getKey() + "%", entry.getValue());
        }

        // BUGFIX: Solo debug para mensajes reales
        if (shouldDebug) {
            debugLog("message-system", "Mensaje final: " + message);
        }

        // Traducir códigos de color
        return ChatColor.translateAlternateColorCodes('&', message);
    }

    /**
     * Proporciona un mensaje predeterminado para las claves más comunes.
     */
    private String getDefaultMessage(String key) {
        switch (key) {
            // Mensajes generales de zonas
            case "enterZone":
                return "&aHas entrado a la room {room}.";
            case "exitZone":
                return "&eHas salido de la room {room}.";
            case "zoneCooldown":
                return "&cLa room {room} está en cooldown.";
            case "zoneFull":
                return "&cLa room {room} ya tiene el máximo de jugadores.";
            case "zoneOverflow":
                return "&cRoom llena, has sido teletransportado.";
            case "playerDeath":
                return "&cHas muerto en la room {room}.";

            // Mensajes de barrera
            case "barrierRemoved":
                return "&aLa barrera ha sido removida.";
            case "barrierActivated":
                return "&aLa barrera ha sido activada.";
            case "touchingBarrierTeleport":
                return "&eHas tocado la barrera y has sido teletransportado fuera de la room {room}.";

            // Mensajes de apuestas
            case "betRegistered":
                return "&aApuesta registrada.";
            case "betCancelled":
                return "&cApuesta cancelada.";
            case "betWon":
                return "&a¡Tu apuesta ha ganado!";
            case "betLost":
                return "&cHas perdido tu apuesta.";

            // NEW: Mensajes de team rooms
            case "friendlyFireBlocked":
                return "{prefix} &c¡No puedes atacar a tu compañero de equipo {teammate} del {team}!";
            case "teamRoomCountdown":
                return "{prefix} &e⏰ La barrera se abrirá en &c{time} &esegundos.";
            case "teamRoomWinner":
                return "{prefix} &a🏆 ¡{team} ha ganado la batalla en {room}!";
            case "normalRoomEnter":
                return "{prefix} &aTe has unido al equipo {team} en la room {room}.";
            case "normalRoomExit":
                return "{prefix} &eHas salido de la room {room}.";
            case "normalRoomFull":
                return "{prefix} &cLa room {room} está llena.";
            case "normalRoomReady":
                return "{prefix} &a¡La room está completa! El combate comenzará.";
            case "pvpBlockedUntilFull":
                return "{prefix} &cNo puedes atacar hasta que la room esté completa ({current}/{required}).";

            // Si no está en esta lista, usar un mensaje genérico
            default:
                return "{prefix} &7[" + key + "]";
        }
    }

    public String getMessage(String key) {
        return getMessage(key, null);
    }

    private void saveDefaultMessages() {
        File messagesFile = new File(getDataFolder(), "messages.yml");
        if (!messagesFile.exists()) {
            saveResource("messages.yml", false);
        }
    }

    // En ZonePlugin.java, modifica el método loadMessages()
    public void loadMessages() {
        File messagesFile = new File(getDataFolder(), "messages.yml");
        if (!messagesFile.exists()) {
            saveResource("messages.yml", false);
        }
        messages = YamlConfiguration.loadConfiguration(messagesFile);

        // Log para verificar que se están cargando correctamente
        getLogger().info("Mensajes cargados: " + messages.getKeys(false).size());
    }

    /**
     * Recarga la configuración completa (incluyendo rooms de clanes) y actualiza los listeners.
     */
    public void reloadPluginConfig() {
        reloadConfig();
        loadMessages();
        loadZones();
        // NEW: Reload NormalTeamRooms after configuration changes
        loadNormalTeamRooms();
        
        // Desregistrar listeners de rooms antiguos
        for (ClanDuelRoomListener listener : clanRoomListeners.values()) {
            org.bukkit.event.HandlerList.unregisterAll(listener);
        }
        clanDuelRooms = cargarClanDuelRoomsDesdeConfig();
        clanRoomListeners.clear();
        for (Map.Entry<String, ClanDuelRoom> entry : clanDuelRooms.entrySet()) {
            ClanDuelRoomListener listener = new ClanDuelRoomListener(this, entry.getValue());
            clanRoomListeners.put(entry.getKey(), listener);
            getServer().getPluginManager().registerEvents(listener, this);
        }
    }

    private boolean setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) {
            return false;
        }
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) {
            return false;
        }
        economy = rsp.getProvider();
        return economy != null;
    }

    public Economy getEconomy() {
        return economy;
    }

    public void startBarrierCheckTask() {
        if (barrierCheckTask != null) {
            barrierCheckTask.cancel();
        }

        barrierCheckTask = new BukkitRunnable() {
            @Override
            public void run() {
                for (Map.Entry<UUID, Zone> entry : playerZoneMap.entrySet()) {
                    UUID uuid = entry.getKey();
                    Zone zone = entry.getValue();

                    Player player = Bukkit.getPlayer(uuid);
                    if (player != null && player.isOnline() && zone != null && zone.isBarrierActive()) {
                        checkPlayerTouchingBarrier(player, zone);
                    }
                }
            }
        }.runTaskTimer(this, 10L, getConfig().getInt("barrierAntiGlitch.checkInterval", 10));
    }

    /**
     * Verifica si un jugador está tocando la barrera de una zona y lo teleporta si es necesario
     */
    private void checkPlayerTouchingBarrier(Player player, Zone zone) {
        // NUEVO: Verificar si el anti-bug está habilitado
        if (!getConfig().getBoolean("barrierAntiGlitch.enabled", true)) {
            return;
        }
        
        if (player == null || !player.isOnline() || !zone.isBarrierActive()) return;

        // IMPORTANTE: Si el jugador está dentro de la zona, NO debe ser teleportado al tocar la barrera
        if (zone.isInZone(player.getLocation())) {
            return;
        }

        Location playerLoc = player.getLocation();
        boolean isTouchingBarrier = false;
        Material barrierMaterial = zone.getBarrierMaterial();

        // Verificar un área más grande alrededor del jugador para detectar contacto con la barrera
        for (double x = -0.4; x <= 0.4; x += 0.4) {
            for (double y = 0; y <= 1.8; y += 0.6) { // Desde los pies a la cabeza
                for (double z = -0.4; z <= 0.4; z += 0.4) {
                    Location checkLoc = playerLoc.clone().add(x, y, z);
                    if (checkLoc.getBlock().getType() == barrierMaterial) {
                        isTouchingBarrier = true;
                        break;
                    }
                }
                if (isTouchingBarrier) break;
            }
            if (isTouchingBarrier) break;
        }

        if (isTouchingBarrier) {
            Location tpLoc = zone.getTeleportLocation();
            if (tpLoc != null) {
                // Teleportar inmediatamente sin verificar cooldown
                player.teleport(tpLoc);
                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        getMessage("touchingBarrierTeleport", Collections.singletonMap("room", zone.getName()))));

                // Para depuración, añade esto:
                getLogger().info("Teletransportando a " + player.getName() + " fuera de la barrera en " + zone.getName());
            }
        }
    }

    private void checkBarrierCollisions() {
        for (Map.Entry<UUID, Zone> entry : playerZoneMap.entrySet()) {
            UUID playerUUID = entry.getKey();
            Zone zone = entry.getValue();
            Player player = Bukkit.getPlayer(playerUUID);

            if (player == null || !player.isOnline() || !zone.isBarrierActive()) continue;

            // Obtener coordenadas de la barrera
            double[] barrierCoords = zone.getBarrierCoordinates();
            if (barrierCoords == null) continue;

            double minX = barrierCoords[0];
            double minY = barrierCoords[1];
            double minZ = barrierCoords[2];
            double maxX = barrierCoords[3];
            double maxY = barrierCoords[4];
            double maxZ = barrierCoords[5];

            // Obtener la ubicación del jugador
            Location playerLoc = player.getLocation();
            double px = playerLoc.getX();
            double py = playerLoc.getY();
            double pz = playerLoc.getZ();

            // Comprobar si el jugador está CERCA de la barrera (no solo tocándola)
            // Usar un margen pequeño para detectar cercanía
            double margin = 0.5; // medio bloque

            boolean nearBarrier = false;

            // Comprobar cercanía a las caras de la barrera
            if ((Math.abs(px - minX) < margin || Math.abs(px - maxX) < margin) &&
                    py >= minY - margin && py <= maxY + margin &&
                    pz >= minZ - margin && pz <= maxZ + margin) {
                nearBarrier = true;
            } else if ((Math.abs(pz - minZ) < margin || Math.abs(pz - maxZ) < margin) &&
                    px >= minX - margin && px <= maxX + margin &&
                    py >= minY - margin && py <= maxY + margin) {
                nearBarrier = true;
            } else if ((Math.abs(py - minY) < margin || Math.abs(py - maxY) < margin) &&
                    px >= minX - margin && px <= maxX + margin &&
                    pz >= minZ - margin && pz <= maxZ + margin) {
                nearBarrier = true;
            }

            // Alternativa: verificar si está en cualquiera de los bloques de la barrera
            if (!nearBarrier) {
                // Verificar todos los bloques que forman la barrera
                for (int x = (int) Math.floor(minX); x <= (int) Math.floor(maxX); x++) {
                    for (int y = (int) Math.floor(minY); y <= (int) Math.floor(maxY); y++) {
                        for (int z = (int) Math.floor(minZ); z <= (int) Math.floor(maxZ); z++) {
                            // Solo verificar los bloques del perímetro
                            if (x == (int) Math.floor(minX) || x == (int) Math.floor(maxX) ||
                                    y == (int) Math.floor(minY) || y == (int) Math.floor(maxY) ||
                                    z == (int) Math.floor(minZ) || z == (int) Math.floor(maxZ)) {

                                Block block = player.getWorld().getBlockAt(x, y, z);
                                if (block.getType() == zone.getBarrierMaterial()) {
                                    // Verificar distancia entre el jugador y este bloque
                                    double distance = playerLoc.distance(block.getLocation().add(0.5, 0.5, 0.5));
                                    if (distance < 1.5) {  // Si está a menos de 1.5 bloques
                                        nearBarrier = true;
                                        break;
                                    }
                                }
                            }
                        }
                        if (nearBarrier) break;
                    }
                    if (nearBarrier) break;
                }
            }

            // Si está cerca de la barrera, teleportarlo
            if (nearBarrier) {
                Location tpLoc = zone.getTeleportLocation();
                if (tpLoc != null) {
                    player.teleport(tpLoc);
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("room", zone.getName());
                    player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            getMessage("touchingBarrierTeleport", placeholders)));
                    getLogger().info("Teletransportando a " + player.getName() + " fuera de la barrera en " + zone.getName());
                }
            }
        }
    }

    /**
     * Verifica si un jugador está tocando la barrera específica de una zona DESDE FUERA
     * Versión optimizada que solo detecta cristales dentro de las coordenadas de la barrera.
     *
     * @param player El jugador a verificar
     * @param zone   La zona cuya barrera se verifica
     * @return true si el jugador está tocando la barrera, false en caso contrario
     */
    private boolean isPlayerTouchingZoneBarrier(Player player, Zone zone) {
        if (!zone.isBarrierActive()) return false;

        // Ignorar jugadores que son miembros de la zona
        UUID playerUUID = player.getUniqueId();
        if (zone.getPlayersInZone().contains(playerUUID)) {
            return false;
        }

        // Obtener coordenadas de la barrera
        double[] barrierCoords = zone.getBarrierCoordinates();
        if (barrierCoords == null) return false;

        double minX = barrierCoords[0];
        double minY = barrierCoords[1];
        double minZ = barrierCoords[2];
        double maxX = barrierCoords[3];
        double maxY = barrierCoords[4];
        double maxZ = barrierCoords[5];

        Location playerLoc = player.getLocation();
        double px = playerLoc.getX();
        double py = playerLoc.getY();
        double pz = playerLoc.getZ();

        // Verificar si el jugador está DENTRO del perímetro de la barrera
        // En este caso, consideramos que está tocando la barrera si está dentro
        // o muy cerca de la misma
        double insideMargin = 0.1; // Margen pequeño para detectar si está dentro

        // 1. Verificar si está completamente dentro de la barrera
        boolean isInside = px >= minX + insideMargin && px <= maxX - insideMargin &&
                py >= minY + insideMargin && py <= maxY - insideMargin &&
                pz >= minZ + insideMargin && pz <= maxZ - insideMargin;

        if (isInside) {
            return true; // Está dentro de la barrera
        }

        // 2. Verificar si está tocando alguna cara de la barrera con un margen
        double touchMargin = 0.3; // Margen más grande para detección de toque

        // Verificar cara X mínima
        boolean touchingXMin = Math.abs(px - minX) <= touchMargin &&
                py >= minY - touchMargin && py <= maxY + touchMargin &&
                pz >= minZ - touchMargin && pz <= maxZ + touchMargin;

        // Verificar cara X máxima
        boolean touchingXMax = Math.abs(px - maxX) <= touchMargin &&
                py >= minY - touchMargin && py <= maxY + touchMargin &&
                pz >= minZ - touchMargin && pz <= maxZ + touchMargin;

        // Verificar cara Z mínima
        boolean touchingZMin = Math.abs(pz - minZ) <= touchMargin &&
                px >= minX - touchMargin && px <= maxX + touchMargin &&
                py >= minY - touchMargin && py <= maxY + touchMargin;

        // Verificar cara Z máxima
        boolean touchingZMax = Math.abs(pz - maxZ) <= touchMargin &&
                px >= minX - touchMargin && px <= maxX + touchMargin &&
                py >= minY - touchMargin && py <= maxY + touchMargin;

        // Verificar cara Y mínima
        boolean touchingYMin = Math.abs(py - minY) <= touchMargin &&
                px >= minX - touchMargin && px <= maxX + touchMargin &&
                pz >= minZ - touchMargin && pz <= maxZ + touchMargin;

        // Verificar cara Y máxima
        boolean touchingYMax = Math.abs(py - maxY) <= touchMargin &&
                px >= minX - touchMargin && px <= maxX + touchMargin &&
                pz >= minZ - touchMargin && pz <= maxZ + touchMargin;

        // Si está tocando cualquiera de las caras, consideramos que está tocando la barrera
        boolean isTouchingBarrier = touchingXMin || touchingXMax ||
                touchingZMin || touchingZMax ||
                touchingYMin || touchingYMax;

        // Verificación adicional: comprobar si algún bloque de barrera está cerca del jugador
        if (!isTouchingBarrier) {
            World world = player.getWorld();
            Material barrierMaterial = zone.getBarrierMaterial();

            // Verificar un área alrededor del jugador para detectar bloques de barrera
            for (double xOffset = -0.5; xOffset <= 0.5; xOffset += 0.25) {
                for (double yOffset = 0; yOffset <= 2; yOffset += 0.5) {
                    for (double zOffset = -0.5; zOffset <= 0.5; zOffset += 0.25) {
                        Location checkLoc = playerLoc.clone().add(xOffset, yOffset, zOffset);

                        // Solo verificar si esta ubicación está cerca del perímetro
                        if (isLocationNearBarrierArea(checkLoc, minX, minY, minZ, maxX, maxY, maxZ)) {
                            Block block = world.getBlockAt(checkLoc);
                            if (block.getType() == barrierMaterial) {
                                return true; // Está tocando un bloque de barrera
                            }
                        }
                    }
                }
            }
        }

        return isTouchingBarrier;
    }

    // Método auxiliar para determinar si una ubicación está cerca del área de la barrera
    private boolean isLocationNearBarrierArea(Location loc, double minX, double minY, double minZ,
                                              double maxX, double maxY, double maxZ) {
        double x = loc.getX();
        double y = loc.getY();
        double z = loc.getZ();

        // Margen para considerar "cerca"
        double margin = 0.5;

        // Verificar si está cerca de alguna cara
        return (x >= minX - margin && x <= maxX + margin &&
                y >= minY - margin && y <= maxY + margin &&
                z >= minZ - margin && z <= maxZ + margin);
    }

    // Agregar este método de limpieza del mapa de cooldown
    private void cleanupTeleportCooldowns() {
        long currentTime = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, Long>> iterator = lastTeleportTime.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Long> entry = iterator.next();
            // Limpiar entradas más antiguas que el doble del tiempo de cooldown
            if (currentTime - entry.getValue() > TELEPORT_COOLDOWN_MS * 2) {
                iterator.remove();
            }
        }
    }

    /**
     * Verifica si una ubicación está en el perímetro del área de la barrera
     */
    private boolean isLocationOnBarrierPerimeter(Location loc, double minX, double minY, double minZ,
                                                 double maxX, double maxY, double maxZ) {
        double x = loc.getX();
        double y = loc.getY();
        double z = loc.getZ();

        // Margen de error
        double margin = 0.2;

        // Verificar si está en alguna de las caras exteriores

        // Cara X (mínima o máxima)
        if ((Math.abs(x - minX) <= margin || Math.abs(x - maxX) <= margin) &&
                y >= minY - margin && y <= maxY + margin &&
                z >= minZ - margin && z <= maxZ + margin) {
            return true;
        }

        // Cara Z (mínima o máxima)
        if ((Math.abs(z - minZ) <= margin || Math.abs(z - maxZ) <= margin) &&
                x >= minX - margin && x <= maxX + margin &&
                y >= minY - margin && y <= maxY + margin) {
            return true;
        }

        // Cara Y (mínima o máxima)
        if ((Math.abs(y - minY) <= margin || Math.abs(y - maxY) <= margin) &&
                x >= minX - margin && x <= maxX + margin &&
                z >= minZ - margin && z <= maxZ + margin) {
            return true;
        }

        return false;
    }

    // Agregar esta clase para mantener un registro de las verificaciones de barrera
    public static class BarrierDetectionCache {
        // Mapas para almacenar resultados de verificación y reducir cálculos
        private static final Map<UUID, Long> lastBarrierCheck = new HashMap<>();
        private static final Map<UUID, Map<String, Boolean>> cachedResults = new HashMap<>();
        private static final long CACHE_DURATION_MS = 1000L;  // 1 segundo de caché

        public static boolean shouldCheck(UUID playerUUID, String zoneId) {
            long currentTime = System.currentTimeMillis();
            Long lastCheck = lastBarrierCheck.get(playerUUID);

            if (lastCheck == null || (currentTime - lastCheck) >= CACHE_DURATION_MS) {
                lastBarrierCheck.put(playerUUID, currentTime);
                return true;
            }
            return false;
        }

        public static void cacheResult(UUID playerUUID, String zoneId, boolean result) {
            // Obtener o crear el mapa para este jugador
            Map<String, Boolean> playerCache = cachedResults.computeIfAbsent(playerUUID, k -> new HashMap<>());
            playerCache.put(zoneId, result);
        }

        public static Boolean getCachedResult(UUID playerUUID, String zoneId) {
            Map<String, Boolean> playerCache = cachedResults.get(playerUUID);
            if (playerCache != null) {
                return playerCache.get(zoneId);
            }
            return null;
        }

        public static void clearForPlayer(UUID playerUUID) {
            lastBarrierCheck.remove(playerUUID);
            cachedResults.remove(playerUUID);
        }

        public static void clearCache() {
            lastBarrierCheck.clear();
            cachedResults.clear();
        }

        /**
         * BUGFIX: Limpia entradas expiradas del caché automáticamente
         */
        public static void cleanupExpiredEntries() {
            long currentTime = System.currentTimeMillis();
            
            // Limpiar entradas expiradas del mapa de verificaciones
            lastBarrierCheck.entrySet().removeIf(entry -> 
                (currentTime - entry.getValue()) > CACHE_DURATION_MS * 3);
            
            // Limpiar resultados cacheados de jugadores desconectados
            cachedResults.entrySet().removeIf(entry -> {
                Player player = Bukkit.getPlayer(entry.getKey());
                return player == null || !player.isOnline();
            });
        }
    }
    public void clearBarrierCacheForPlayer(UUID playerUUID) {
        BarrierDetectionCache.clearForPlayer(playerUUID);
    }

    public void clearAllBarrierCache() {
        BarrierDetectionCache.clearCache();
    }
    /**
     * Verifica y maneja el toque de barrera, con control de cooldown para evitar teleports múltiples
     */
    private void handleBarrierTouch(Player player, Zone zone) {
        UUID uuid = player.getUniqueId();
        long currentTime = System.currentTimeMillis();

        // Verificar cooldown para evitar múltiples teleports
        Long lastTp = lastTeleportTime.get(uuid);
        if (lastTp != null && (currentTime - lastTp) < TELEPORT_COOLDOWN_MS) {
            // Aún en cooldown, no teleportar
            return;
        }

        // Verificar si el jugador ya es parte de la zona, en ese caso no teleportar
        if (zone.getPlayersInZone().contains(uuid)) {
            return;
        }

        // Verificar si está tocando la barrera
        if (isPlayerTouchingZoneBarrier(player, zone)) {
            // Obtener ubicación de teleporte
            Location tpLoc = zone.getTeleportLocation();
            if (tpLoc != null) {
                // Registrar este teleport
                lastTeleportTime.put(uuid, currentTime);

                // Preservar la dirección de mirada
                Location newLoc = tpLoc.clone();
                newLoc.setPitch(player.getLocation().getPitch());
                newLoc.setYaw(player.getLocation().getYaw());

                // Log para depuración
                getLogger().info("Teletransportando a " + player.getName() +
                        " desde " + formatLocation(player.getLocation()) +
                        " a " + formatLocation(newLoc) +
                        " por estar en contacto con la barrera de " + zone.getName());

                // Teleportar
                player.teleport(newLoc);

                // Mensaje
                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("room", zone.getName());
                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        getMessage("touchingBarrierTeleport", placeholders)));
            }
        }
    }

    // Método auxiliar para formatear ubicaciones en el log
    private String formatLocation(Location loc) {
        return loc.getWorld().getName() + "(" +
                Math.round(loc.getX() * 10) / 10.0 + ", " +
                Math.round(loc.getY() * 10) / 10.0 + ", " +
                Math.round(loc.getZ() * 10) / 10.0 + ")";
    }

    public Map<UUID, Long> getLastTeleportTime() {
        return lastTeleportTime;
    }

    // Método getter para acceder al sistema de licencias
    public Licencias getLicenciasManager() {
        return licenciasManager;
    }

    /**
     * Verifica si la IP del servidor es la autorizada
     * @return true si la IP es válida, false si no
     */
    private boolean checkServerIP() {
        try {
            // IP autorizada
            String authorizedIP = "23.230.3.68";

            // Intentar obtener la IP externa primero
            String serverIP = getExternalIP();

            // Si no se pudo obtener la IP externa, intentar con la IP local
            if (serverIP == null || serverIP.isEmpty()) {
                InetAddress localHost = InetAddress.getLocalHost();
                serverIP = localHost.getHostAddress();
            }

            // Si aún no se pudo obtener o es una IP local (127.0.0.1), intentar otra forma
            if (serverIP == null || serverIP.isEmpty() || serverIP.startsWith("127.")) {
                serverIP = getAlternativeIP();
            }

            getLogger().info("IP del servidor detectada: " + serverIP);

            // Permitir localhost y la IP autorizada
            return "127.0.0.1".equals(serverIP) ||
                    "localhost".equals(serverIP) ||
                    authorizedIP.equals(serverIP);

        } catch (Exception e) {
            getLogger().severe("Error al verificar IP del servidor: " + e.getMessage());
            e.printStackTrace();
            // En caso de error, denegar por seguridad
            return false;
        }
    }

    /**
     * Intenta obtener la IP externa del servidor mediante servicios web
     */
    private String getExternalIP() {
        try {
            URL url = new URL("https://checkip.amazonaws.com");
            try (BufferedReader br = new BufferedReader(new InputStreamReader(url.openStream()))) {
                return br.readLine().trim();
            }
        } catch (Exception e) {
            // Intentar con otro servicio si el primero falla
            try {
                URL url = new URL("http://icanhazip.com");
                try (BufferedReader br = new BufferedReader(new InputStreamReader(url.openStream()))) {
                    return br.readLine().trim();
                }
            } catch (Exception ex) {
                return null;
            }
        }
    }

    /**
     * Método alternativo para obtener IP del servidor mediante interfaces de red
     */
    private String getAlternativeIP() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface iface = interfaces.nextElement();
                // Filtrar interfaces virtuales y desactivadas
                if (iface.isLoopback() || !iface.isUp()) continue;

                Enumeration<InetAddress> addresses = iface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress addr = addresses.nextElement();
                    if (addr instanceof Inet4Address) {
                        String ip = addr.getHostAddress();
                        if (!ip.startsWith("127.")) {
                            return ip;
                        }
                    }
                }
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Verifica si un jugador está en combate usando plugins compatibles
     */
    public boolean isPlayerInCombat(Player player) {
        // Verificar DeluxeCombat primero
        if (Bukkit.getPluginManager().isPluginEnabled("DeluxeCombat")) {
            try {
                // Usando reflection para evitar dependencia directa
                org.bukkit.plugin.Plugin deluxeCombat = Bukkit.getPluginManager().getPlugin("DeluxeCombat");
                Class<?> mainClass = deluxeCombat.getClass();
                Method isInCombatMethod = mainClass.getMethod("isInCombat", Player.class);
                return (boolean) isInCombatMethod.invoke(deluxeCombat, player);
            } catch (Exception e) {
                getLogger().warning("Error al verificar combate con DeluxeCombat: " + e.getMessage());
            }
        }

        // Verificar PvPManager
        if (Bukkit.getPluginManager().isPluginEnabled("PvPManager")) {
            try {
                // Usando reflection para evitar dependencia directa
                org.bukkit.plugin.Plugin pvpManager = Bukkit.getPluginManager().getPlugin("PvPManager");
                Class<?> pvpClass = Class.forName("me.NoChance.PvPManager.PvPlayer");
                Method getMethod = pvpClass.getMethod("get", Player.class);
                Object pvpPlayer = getMethod.invoke(null, player);
                Method isInCombatMethod = pvpClass.getMethod("isInCombat");
                return (boolean) isInCombatMethod.invoke(pvpPlayer);
            } catch (Exception e) {
                getLogger().warning("Error al verificar combate con PvPManager: " + e.getMessage());
            }
        }

        // Si no hay plugins compatibles, usar la detección interna
        Zone zone = getPlayerZoneMap().get(player.getUniqueId());
        if (zone != null) {
            return zone.isPlayerInCombat(player.getUniqueId());
        }

        return false;
    }

    private boolean isDeluxeCombatEnabled() {
        return getServer().getPluginManager().isPluginEnabled("DeluxeCombat");
    }

    private boolean isPvPManagerEnabled() {
        return getServer().getPluginManager().isPluginEnabled("PvPManager");
    }

    public Map<UUID, Long> getLastOverflowMessage() {
        return lastOverflowMessage;
    }

    /**
     * Devuelve el mapa de IDs de tareas de partículas
     * @return Mapa que asocia UUIDs de jugadores con IDs de tareas
     */
    public Map<UUID, Integer> getParticleTaskIds() {
        return globalParticleTaskIds;
    }

    public DatabaseManager getDatabaseManager() {
        return databaseManager;
    }

    public MessageManager getMessageManager() {
        return messageManager;
    }

    /**
     * BUGFIX: Valida la configuración del plugin para detectar errores comunes
     */
    private boolean validateConfig() {
        boolean isValid = true;
        
        try {
            // Validar configuración de apuestas
            if (getConfig().getBoolean("betting.enabled", true)) {
                int compensationAmount = getConfig().getInt("betting.compensationAmount", 1000);
                if (compensationAmount < 0) {
                    getLogger().warning("betting.compensationAmount no puede ser negativo, usando 1000");
                    getConfig().set("betting.compensationAmount", 1000);
                    isValid = false;
                }
                
                int maxBetTime = getConfig().getInt("betting.timeouts.maxBetTime", 300);
                if (maxBetTime < 60) {
                    getLogger().warning("betting.timeouts.maxBetTime muy bajo, usando 300");
                    getConfig().set("betting.timeouts.maxBetTime", 300);
                    isValid = false;
                }
            }
            
            // Validar configuración de combate
            int combatTagDuration = getConfig().getInt("combat.combatTagDuration", 15);
            if (combatTagDuration < 5 || combatTagDuration > 120) {
                getLogger().warning("combat.combatTagDuration debe estar entre 5 y 120 segundos, usando 15");
                getConfig().set("combat.combatTagDuration", 15);
                isValid = false;
            }
            
            // Validar configuración de cooldowns
            int cooldownTime = getConfig().getInt("cooldownTime", 10);
            if (cooldownTime < 0) {
                getLogger().warning("cooldownTime no puede ser negativo, usando 10");
                getConfig().set("cooldownTime", 10);
                isValid = false;
            }
            
            int deathBarrierCooldown = getConfig().getInt("deathBarrierCooldown", 10);
            if (deathBarrierCooldown < 5) {
                getLogger().warning("deathBarrierCooldown muy bajo, usando 10");
                getConfig().set("deathBarrierCooldown", 10);
                isValid = false;
            }
            
            // Validar zonas existentes
            if (getConfig().getConfigurationSection("zones") != null) {
                for (String zoneName : getConfig().getConfigurationSection("zones").getKeys(false)) {
                    String path = "zones." + zoneName;
                    
                    // Validar que tenga mundo
                    if (!getConfig().contains(path + ".world")) {
                        getLogger().warning("Zona " + zoneName + " no tiene mundo configurado");
                        isValid = false;
                    }
                    
                    // Validar allowedPlayers
                    int allowedPlayers = getConfig().getInt(path + ".allowedPlayers", 2);
                    if (allowedPlayers < 1 || allowedPlayers > 20) {
                        getLogger().warning("Zona " + zoneName + " tiene allowedPlayers inválido: " + allowedPlayers);
                        getConfig().set(path + ".allowedPlayers", 2);
                        isValid = false;
                    }
                    
                    // Validar roomMode
                    String roomMode = getConfig().getString(path + ".roomMode", "traditional");
                    if (!roomMode.equals("traditional") && !roomMode.equals("normal_2v2") && !roomMode.equals("normal_4v4")) {
                        getLogger().warning("Zona " + zoneName + " tiene roomMode inválido: " + roomMode);
                        getConfig().set(path + ".roomMode", "traditional");
                        isValid = false;
                    }
                }
            }
            
            // Guardar configuración si hubo cambios
            if (!isValid) {
                saveConfig();
                getLogger().info("Configuración corregida y guardada");
            }
            
        } catch (Exception e) {
            getLogger().severe("Error validando configuración: " + e.getMessage());
            return false;
        }
        
        return true;
    }

    /**
     * BUGFIX: Inicia una tarea programada para limpiar automáticamente los mapas
     * y evitar memory leaks
     */
    private void startMemoryCleanupTask() {
        // Ejecutar cada 5 minutos (6000 ticks)
        Bukkit.getScheduler().scheduleSyncRepeatingTask(this, new Runnable() {
            @Override
            public void run() {
                try {
                    long currentTime = System.currentTimeMillis();
                    
                    // BUGFIX: Limpiar teleport cooldowns de manera thread-safe
                    synchronized (lastTeleportTime) {
                        lastTeleportTime.entrySet().removeIf(entry -> 
                            (currentTime - entry.getValue()) > 300000);
                    }
                    
                    // BUGFIX: Limpiar overflow messages de manera thread-safe
                    synchronized (lastOverflowMessage) {
                        lastOverflowMessage.entrySet().removeIf(entry -> 
                            (currentTime - entry.getValue()) > 120000);
                    }
                    
                    // BUGFIX: Verificar y cancelar tareas de partículas de manera thread-safe
                    synchronized (globalParticleTaskIds) {
                        globalParticleTaskIds.entrySet().removeIf(entry -> {
                            Player player = Bukkit.getPlayer(entry.getKey());
                            if (player == null || !player.isOnline()) {
                                try {
                                    Bukkit.getScheduler().cancelTask(entry.getValue());
                                    return true;
                                } catch (Exception e) {
                                    // Si la tarea ya no existe, igual la removemos
                                    return true;
                                }
                            }
                            return false;
                        });
                    }
                    
                    // Limpiar caché de detección de barreras
                    BarrierDetectionCache.cleanupExpiredEntries();
                    
                    getLogger().info("Limpieza de memoria completada - Entradas removidas: " +
                        "lastTeleportTime, lastOverflowMessage, globalParticleTaskIds obsoletos");
                        
                } catch (Exception e) {
                    getLogger().warning("Error durante limpieza automática de memoria: " + e.getMessage());
                    e.printStackTrace();
                }
            }
        }, 6000L, 6000L); // 5 minutos inicial, repetir cada 5 minutos
    }
}
