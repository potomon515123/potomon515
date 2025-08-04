package mp.kenimon;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;

import java.util.*;

/**
 * Clase especializada para manejar rooms normales con equipos (2v2 y 4v4)
 * Separada de Zone.java para mejor organización y mantenibilidad
 */
public class NormalTeamRoom {
    private String name;
    private World world;
    private double minX, minY, minZ;
    private double maxX, maxY, maxZ;
    private Location teleportLocation;
    
    // Configuración específica de equipos
    private final RoomMode roomMode; // NORMAL_2V2 o NORMAL_4V4
    private final int playersPerTeam;
    private final int maxTotalPlayers;
    
    // Equipos: Equipo 1 vs Equipo 2
    private final Map<Integer, Set<UUID>> teamPlayers = new HashMap<>();
    private final Map<UUID, Integer> playerTeams = new HashMap<>();
    
    // Estado de la room
    private boolean barrierActive = false;
    private boolean combatStarted = false;
    private boolean countdownRunning = false;
    
    // NUEVO: Sistema para evitar reactivación inmediata de ganadores
    private long lastCombatEndTime = 0;
    private static final long COMBAT_COOLDOWN_MS = 10000; // 10 segundos
    private final Set<UUID> lastCombatWinners = new HashSet<>();
    
    // Región específica para la barrera
    private double barrierMinX, barrierMinY, barrierMinZ;
    private double barrierMaxX, barrierMaxY, barrierMaxZ;
    
    // Propiedades avanzadas
    private ZoneProperties properties = new ZoneProperties();
    
    // Referencia al plugin
    private final ZonePlugin plugin;
    
    public enum RoomMode {
        NORMAL_2V2(2, 4),
        NORMAL_4V4(4, 8);
        
        private final int playersPerTeam;
        private final int maxTotal;
        
        RoomMode(int playersPerTeam, int maxTotal) {
            this.playersPerTeam = playersPerTeam;
            this.maxTotal = maxTotal;
        }
        
        public int getPlayersPerTeam() { return playersPerTeam; }
        public int getMaxTotal() { return maxTotal; }
    }
    
    public NormalTeamRoom(String name, World world, double minX, double minY, double minZ,
                         double maxX, double maxY, double maxZ, RoomMode mode, ZonePlugin plugin) {
        this.name = name;
        this.world = world;
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
        this.roomMode = mode;
        this.playersPerTeam = mode.getPlayersPerTeam();
        this.maxTotalPlayers = mode.getMaxTotal();
        this.plugin = plugin;
        
        // Inicializar equipos
        teamPlayers.put(1, new HashSet<>());
        teamPlayers.put(2, new HashSet<>());
    }
    
    /**
     * Intenta agregar un jugador a la room, asignándolo automáticamente al equipo con menos jugadores
     */
    public boolean addPlayer(UUID playerUUID) {
        if (playerUUID == null) return false;
        
        // CRITICAL FIX: NO permitir nuevos jugadores durante combate activo
        if (combatStarted || barrierActive) {
            plugin.debugLog("teamAssignment", "COMBATE ACTIVO: No se pueden agregar nuevos jugadores a " + name);
            return false;
        }
        
        // Verificar si ya está en la room
        if (playerTeams.containsKey(playerUUID)) {
            return false;
        }
        
        // Verificar si hay espacio
        if (getTotalPlayers() >= maxTotalPlayers) {
            return false;
        }
        
        // Auto-asignar al equipo con menos jugadores
        int team1Size = teamPlayers.get(1).size();
        int team2Size = teamPlayers.get(2).size();
        
        int targetTeam;
        if (team1Size <= team2Size && team1Size < playersPerTeam) {
            targetTeam = 1;
        } else if (team2Size < playersPerTeam) {
            targetTeam = 2;
        } else {
            return false; // Ambos equipos llenos
        }
        
        // Añadir al equipo
        teamPlayers.get(targetTeam).add(playerUUID);
        playerTeams.put(playerUUID, targetTeam);
        
        // Aplicar efectos si el jugador está online
        Player player = Bukkit.getPlayer(playerUUID);
        if (player != null && player.isOnline()) {
            applyEffectsToPlayer(player);
        }
        
        // Log para debugging
        plugin.getLogger().info("Jugador " + (player != null ? player.getName() : playerUUID) + 
            " añadido al Equipo " + targetTeam + " en room " + name + 
            " (Equipo 1: " + teamPlayers.get(1).size() + "/" + playersPerTeam + 
            ", Equipo 2: " + teamPlayers.get(2).size() + "/" + playersPerTeam + ")");
        
        return true;
    }
    
    /**
     * Remueve un jugador de la room
     */
    public void removePlayer(UUID playerUUID) {
        if (playerUUID == null) return;
        
        Integer team = playerTeams.remove(playerUUID);
        if (team != null) {
            teamPlayers.get(team).remove(playerUUID);
            
            // Remover efectos si el jugador está online
            Player player = Bukkit.getPlayer(playerUUID);
            if (player != null && player.isOnline()) {
                removeEffectsFromPlayer(player);
            }
        }
    }
    
    /**
     * Verifica si una ubicación está dentro de la room
     */
    public boolean isInRoom(Location loc) {
        if (loc == null || loc.getWorld() == null || world == null) return false;
        if (!loc.getWorld().equals(world)) return false;
        
        double x = loc.getX(), y = loc.getY(), z = loc.getZ();
        return (x >= minX && x <= maxX) &&
               (y >= minY && y <= maxY) &&
               (z >= minZ && z <= maxZ);
    }
    
    /**
     * Verifica si la room está lista para activar la barrera
     */
    public boolean isReadyForBattle() {
        int team1Size = teamPlayers.get(1).size();
        int team2Size = teamPlayers.get(2).size();
        
        // Ambos equipos deben estar completos
        return team1Size == playersPerTeam && team2Size == playersPerTeam;
    }
    
    /**
     * Verifica si ha pasado suficiente tiempo desde el último combate
     */
    public boolean isCombatCooldownExpired() {
        return System.currentTimeMillis() - lastCombatEndTime >= COMBAT_COOLDOWN_MS;
    }
    
    /**
     * Verifica si los ganadores del combate anterior ya se fueron de la room
     * Los ganadores no pueden empezar inmediatamente otro combate sin salir primero
     */
    public boolean canStartNewCombat() {
        // Si no ha habido combate anterior, cualquier configuración válida está bien
        if (lastCombatWinners.isEmpty()) {
            return true;
        }
        
        Set<UUID> currentPlayers = getAllPlayers();
        
        // Verificar si algún ganador del último combate sigue presente
        for (UUID winner : lastCombatWinners) {
            if (currentPlayers.contains(winner)) {
                // Hay al menos un ganador del combate anterior que sigue en la room
                return false;
            }
        }
        
        // Todos los ganadores se fueron, limpiar la lista y permitir nuevo combate
        lastCombatWinners.clear();
        return true;
    }
    
    /**
     * Obtiene información de debug sobre los ganadores del último combate
     */
    public String getLastCombatDebugInfo() {
        if (lastCombatWinners.isEmpty()) {
            return "Sin ganadores del combate anterior";
        }
        
        Set<UUID> currentPlayers = getAllPlayers();
        int winnersStillPresent = 0;
        
        for (UUID winner : lastCombatWinners) {
            if (currentPlayers.contains(winner)) {
                winnersStillPresent++;
            }
        }
        
        return "Ganadores del último combate: " + lastCombatWinners.size() + ". " +
               "Ganadores que siguen en room: " + winnersStillPresent + ". " +
               "Barrera bloqueada: " + (winnersStillPresent > 0 ? "SÍ" : "NO");
    }
    
    /**
     * Marca a los jugadores actuales de un equipo como ganadores del combate
     */
    public void markTeamAsWinners(int winningTeam) {
        lastCombatWinners.clear();
        Set<UUID> teamPlayers = getTeamPlayers(winningTeam);
        lastCombatWinners.addAll(teamPlayers);
        
        plugin.debugLog("combat", "Equipo " + winningTeam + " marcado como ganador en room " + name + 
            ". Ganadores: " + lastCombatWinners.size());
    }
    
    /**
     * Obtiene el número de jugadores por equipo
     */
    public Map<Integer, Integer> getTeamCounts() {
        Map<Integer, Integer> counts = new HashMap<>();
        counts.put(1, teamPlayers.get(1).size());
        counts.put(2, teamPlayers.get(2).size());
        return counts;
    }
    
    /**
     * Obtiene todos los jugadores en la room
     */
    public Set<UUID> getAllPlayers() {
        Set<UUID> allPlayers = new HashSet<>();
        allPlayers.addAll(teamPlayers.get(1));
        allPlayers.addAll(teamPlayers.get(2));
        return allPlayers;
    }
    
    /**
     * Obtiene los jugadores de un equipo específico
     */
    public Set<UUID> getTeamPlayers(int team) {
        return new HashSet<>(teamPlayers.getOrDefault(team, new HashSet<>()));
    }
    
    /**
     * Obtiene el equipo de un jugador
     */
    public int getPlayerTeam(UUID playerUUID) {
        return playerTeams.getOrDefault(playerUUID, 0);
    }
    
    /**
     * Obtiene el número total de jugadores en la room
     */
    public int getTotalPlayers() {
        return teamPlayers.get(1).size() + teamPlayers.get(2).size();
    }
    
    /**
     * Construye la barrera
     */
    public void buildBarrier() {
        if (barrierMinX == 0 && barrierMaxX == 0) {
            plugin.getLogger().warning("Barrera no configurada para room " + name);
            return;
        }
        
        World world = getWorld();
        Material barrierMaterial = properties.getBarrierMaterial();
        
        int bx1 = (int) Math.floor(barrierMinX);
        int by1 = (int) Math.floor(barrierMinY);
        int bz1 = (int) Math.floor(barrierMinZ);
        int bx2 = (int) Math.ceil(barrierMaxX);
        int by2 = (int) Math.ceil(barrierMaxY);
        int bz2 = (int) Math.ceil(barrierMaxZ);
        
        for (int x = bx1; x <= bx2; x++) {
            for (int y = by1; y <= by2; y++) {
                for (int z = bz1; z <= bz2; z++) {
                    if (x == bx1 || x == bx2 || y == by1 || y == by2 || z == bz1 || z == bz2) {
                        world.getBlockAt(x, y, z).setType(barrierMaterial);
                    }
                }
            }
        }
        
        barrierActive = true;
        combatStarted = true; // IMPORTANTE: Marcar combate como iniciado
        
        Location center = new Location(world, (bx1 + bx2) / 2.0, (by1 + by2) / 2.0, (bz1 + bz2) / 2.0);
        world.playSound(center, Sound.BLOCK_GLASS_PLACE, 1.0f, 1.0f);
        
        plugin.debugLog("barriers", "Barrera activada en room " + name + " (" + roomMode + ") - Participantes: " + getAllPlayers().size());
    }
    
    /**
     * Remueve la barrera
     */
    public void removeBarrier() {
        if (!barrierActive) return;
        
        World world = getWorld();
        Material barrierMaterial = properties.getBarrierMaterial();
        
        int bx1 = (int) Math.floor(barrierMinX);
        int by1 = (int) Math.floor(barrierMinY);
        int bz1 = (int) Math.floor(barrierMinZ);
        int bx2 = (int) Math.ceil(barrierMaxX);
        int by2 = (int) Math.ceil(barrierMaxY);
        int bz2 = (int) Math.ceil(barrierMaxZ);
        
        for (int x = bx1; x <= bx2; x++) {
            for (int y = by1; y <= by2; y++) {
                for (int z = bz1; z <= bz2; z++) {
                    if (x == bx1 || x == bx2 || y == by1 || y == by2 || z == bz1 || z == bz2) {
                        if (world.getBlockAt(x, y, z).getType() == barrierMaterial) {
                            world.getBlockAt(x, y, z).setType(Material.AIR);
                        }
                    }
                }
            }
        }
        
        barrierActive = false;
        combatStarted = false; // IMPORTANTE: Reset del estado de combate
        countdownRunning = false;
        
        // NUEVO: Establecer tiempo de fin de combate para cooldown
        lastCombatEndTime = System.currentTimeMillis();
        
        Location center = new Location(world, (bx1 + bx2) / 2.0, (by1 + by2) / 2.0, (bz1 + bz2) / 2.0);
        world.playSound(center, Sound.BLOCK_GLASS_BREAK, 1.0f, 1.0f);
    }
    
    /**
     * Establece el área de la barrera
     */
    public void setBarrierArea(double bx1, double by1, double bz1, double bx2, double by2, double bz2) {
        barrierMinX = Math.min(bx1, bx2);
        barrierMinY = Math.min(by1, by2);
        barrierMinZ = Math.min(bz1, bz2);
        barrierMaxX = Math.max(bx1, bx2);
        barrierMaxY = Math.max(by1, by2);
        barrierMaxZ = Math.max(bz1, bz2);
    }

    /**
     * Aplica los efectos de poción a un jugador
     */
    private void applyEffectsToPlayer(Player player) {
        if (player == null || !player.isOnline()) return;

        removeEffectsFromPlayer(player);

        // BUGFIX: Verificar que properties no sea null
        if (properties == null) {
            properties = new ZoneProperties();
        }

        List<PotionEffect> effects = properties.createPotionEffects();
        for (PotionEffect effect : effects) {
            player.addPotionEffect(effect);
        }
    }

    /**
     * Verifica si el keep inventory está activado para esta zona
     */
    public boolean isKeepInventoryEnabled() {
        return properties != null && properties.isKeepInventory();
    }

    /**
     * Verifica si el combat log está activado para esta zona
     */
    public boolean isCombatLogEnabled() {
        return properties != null && properties.isCombatLog();
    }

    /**
     * Verifica si está bloqueada la colocación de bloques
     */
    public boolean isBlockPlacementPrevented() {
        return properties != null && properties.isPreventBlockPlacement();
    }
    
    /**
     * Remueve efectos de poción de un jugador
     */
    private void removeEffectsFromPlayer(Player player) {
        if (player == null || !player.isOnline()) return;
        
        for (ZoneProperties.PotionEffectData effectData : properties.getPotionEffects()) {
            player.removePotionEffect(effectData.getType());
        }
    }
    
    /**
     * Determina el equipo ganador basado en jugadores sobrevivientes
     */
    public int determineWinner() {
        int team1Alive = teamPlayers.get(1).size();
        int team2Alive = teamPlayers.get(2).size();
        
        if (team1Alive > 0 && team2Alive == 0) {
            return 1;
        } else if (team2Alive > 0 && team1Alive == 0) {
            return 2;
        } else if (team1Alive > team2Alive) {
            return 1;
        } else if (team2Alive > team1Alive) {
            return 2;
        }
        
        return 1; // Fallback
    }
    
    /**
     * Verifica si solo queda un equipo con jugadores vivos
     */
    public boolean onlyOneTeamRemains() {
        int team1Alive = teamPlayers.get(1).size();
        int team2Alive = teamPlayers.get(2).size();
        
        return (team1Alive > 0 && team2Alive == 0) || (team2Alive > 0 && team1Alive == 0);
    }
    
    // Getters y Setters
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public World getWorld() { return world; }
    public RoomMode getRoomMode() { return roomMode; }
    public int getPlayersPerTeam() { return playersPerTeam; }
    public int getMaxTotalPlayers() { return maxTotalPlayers; }
    public boolean isBarrierActive() { return barrierActive; }
    public boolean isCombatStarted() { return combatStarted; }
    public boolean isCountdownRunning() { return countdownRunning; }
    public void setCountdownRunning(boolean running) { this.countdownRunning = running; }
    public Location getTeleportLocation() { return teleportLocation; }
    public void setTeleportLocation(Location location) { this.teleportLocation = location; }
    public ZoneProperties getProperties() { return properties; }
    public void setProperties(ZoneProperties properties) { this.properties = properties; }
    
    public double[] getBarrierCoordinates() {
        if (barrierMinX == 0 && barrierMaxX == 0) return null;
        return new double[] {
            barrierMinX, barrierMinY, barrierMinZ,
            barrierMaxX, barrierMaxY, barrierMaxZ
        };
    }
    
    /**
     * Verifica si debe iniciar countdown (solo queda un equipo vivo)
     * @return true si solo queda un equipo con jugadores vivos
     */
    public boolean shouldStartCountdown() {
        try {
            Map<Integer, Integer> teamCounts = getTeamCounts();
            int team1Alive = teamCounts.getOrDefault(1, 0);
            int team2Alive = teamCounts.getOrDefault(2, 0);
            
            // Solo debe iniciar countdown si:
            // 1. Un equipo está completamente eliminado (0 jugadores)
            // 2. Y el otro equipo tiene al menos 1 jugador
            boolean onlyOneTeamAlive = (team1Alive > 0 && team2Alive == 0) || (team2Alive > 0 && team1Alive == 0);
            
            if (onlyOneTeamAlive) {
                int winningTeam = (team1Alive > 0) ? 1 : 2;
                int aliveInWinningTeam = (team1Alive > 0) ? team1Alive : team2Alive;
                        plugin.debugLog("roomEvents", "COUNTDOWN INICIADO: Solo queda el Equipo " + winningTeam + 
            " con " + aliveInWinningTeam + " jugador(es) en team room " + name);
            }
            
            return onlyOneTeamAlive;
        } catch (Exception e) {
            plugin.getLogger().warning("Error verificando equipos sobrevivientes en team room " + name + ": " + e.getMessage());
            return false; // No iniciar countdown si hay error
        }
    }
}