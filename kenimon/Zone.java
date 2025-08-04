package mp.kenimon;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.util.*;

public class Zone {
    private String name;
    private World world;
    private boolean combatOccurred = false;
    private double minX, minY, minZ;
    private double maxX, maxY, maxZ;
    private int allowedPlayers;
    private int cooldownTime;
    private int deathBarrierCooldown; // segundos de cuenta regresiva para romper la barrera
    private long cooldownEnd;
    private Set<UUID> playersInZone = new HashSet<>();

    // Variables para la barrera
    private boolean barrierActive = false;
    private double barrierMinX, barrierMinY, barrierMinZ;
    private double barrierMaxX, barrierMaxY, barrierMaxZ;
    private boolean damageOccurred = false;
    private Map<UUID, Long> lastCombatTime = new HashMap<>();
    private static final long COMBAT_TIMEOUT = 60000;

    // Propiedades avanzadas (nuevo)
    private ZoneProperties properties = new ZoneProperties();

    // Mapa para llevar registro de jugadores en combate (nuevo para combat log)
    private Map<UUID, UUID> playersInCombat = new HashMap<>();

    //MAPA IMPORTANTE UWU
    private Map<UUID, Integer> playerTeams = new HashMap<>();

    // Ubicación para teletransporte en caso de overflow
    private Location teleportLocation;

    private final Set<UUID> processingCombatLog = new HashSet<>();

    // Flag para evitar múltiples countdown
    private boolean countdownRunning = false;
    private ZonePlugin plugin;
    
    // NUEVO: Trackear el último jugador que se salió y causó countdown
    private UUID lastPlayerThatLeft = null;

    public Zone(String name, World world, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        this.name = name;
        this.world = world;
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
        this.cooldownEnd = 0;
        this.plugin = (ZonePlugin) Bukkit.getPluginManager().getPlugin("ZonePlugin");
    }

    public String getName() {
        return name;
    }

    public World getWorld() {
        return world;
    }

    // BUGFIX: Comprueba si una ubicación está dentro de la zona con validaciones NPE
    public boolean isInZone(Location loc) {
        // BUGFIX: Validar que la ubicación no sea null
        if (loc == null) return false;
        
        // BUGFIX: Validar que el mundo de la ubicación no sea null
        if (loc.getWorld() == null) return false;
        
        // BUGFIX: Validar que nuestro mundo no sea null
        if (world == null) return false;
        
        // Verificar si están en el mismo mundo
        if (!loc.getWorld().equals(world)) return false;
        
        try {
            double x = loc.getX(), y = loc.getY(), z = loc.getZ();
            return (x >= minX && x <= maxX) &&
                    (y >= minY && y <= maxY) &&
                    (z >= minZ && z <= maxZ);
        } catch (Exception e) {
            // BUGFIX: Capturar cualquier excepción y devolver false
            if (plugin != null) {
                plugin.getLogger().warning("Error verificando si ubicación está en zona " + name + ": " + e.getMessage());
            }
            return false;
        }
    }

    public int getAllowedPlayers() {
        return allowedPlayers;
    }

    public void setAllowedPlayers(int allowedPlayers) {
        this.allowedPlayers = allowedPlayers;
    }

    public int getCooldownTime() {
        return cooldownTime;
    }

    public void setCooldownTime(int cooldownTime) {
        this.cooldownTime = cooldownTime;
    }

    public int getDeathBarrierCooldown() {
        return deathBarrierCooldown;
    }

    public void setDeathBarrierCooldown(int deathBarrierCooldown) {
        this.deathBarrierCooldown = deathBarrierCooldown;
    }

    public boolean isOnCooldown() {
        return System.currentTimeMillis() < cooldownEnd;
    }

    public void startCooldown() {
        this.cooldownEnd = System.currentTimeMillis() + cooldownTime * 1000L;
    }

    // Métodos para gestionar jugadores en la zona
    public Set<UUID> getPlayersInZone() {
        return playersInZone;
    }

    public boolean addPlayer(UUID uuid) {
        // BUGFIX: Validar que el UUID no sea null
        if (uuid == null) return false;
        
        // BUGFIX: Validar que playersInZone no sea null
        if (playersInZone == null) {
            playersInZone = new HashSet<>();
        }
        
        if (playersInZone.size() >= allowedPlayers) return false;
        
        boolean result;
        try {
            // BUGFIX: Sincronizar para evitar ConcurrentModificationException
            synchronized (playersInZone) {
                result = playersInZone.add(uuid);
            }
        } catch (Exception e) {
            if (plugin != null) {
                plugin.getLogger().warning("Error añadiendo jugador a zona " + name + ": " + e.getMessage());
            }
            return false;
        }

        // Teams logic moved to NormalTeamRoom for 2v2/4v4 rooms

        // Aplicar efectos si el jugador está online
        if (result) {
            try {
                Player player = Bukkit.getPlayer(uuid);
                if (player != null && player.isOnline()) {
                    applyEffectsToPlayer(player);
                }
            } catch (Exception e) {
                // BUGFIX: No fallar si hay problemas aplicando efectos
                if (plugin != null) {
                    plugin.getLogger().warning("Error aplicando efectos a jugador en zona " + name + ": " + e.getMessage());
                }
            }
        }

        return result;
    }

    // assignPlayerToBalancedTeam method moved to NormalTeamRoom for 2v2/4v4 rooms

    public void removePlayer(UUID uuid) {
        // BUGFIX: Validar UUID y sincronizar para evitar ConcurrentModificationException
        if (uuid == null) return;
        
        synchronized (playersInZone) {
            playersInZone.remove(uuid);
        }
        
        if (playerTeams != null) {
            synchronized (playerTeams) {
                playerTeams.remove(uuid); // Eliminar del equipo
            }
        }

        // Eliminar efectos si el jugador está online
        try {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                removeEffectsFromPlayer(player);
            }
        } catch (Exception e) {
            if (plugin != null) {
                plugin.getLogger().warning("Error removiendo efectos de jugador en zona " + name + ": " + e.getMessage());
            }
        }

        // Si tenía combate activo y combat log está activado, matarlo
        if (properties.isCombatLog() && isPlayerInCombat(uuid) && !processingCombatLog.contains(uuid)) {
            handleCombatLogLeave(uuid);
        }

        // Eliminar del registro de combate si no está siendo procesado
        if (!processingCombatLog.contains(uuid)) {
            playersInCombat.remove(uuid);
        }
    }

    /**
     * BUGFIX: Devuelve un conjunto de jugadores (Player) que están en la zona con validaciones NPE.
     */
    public Set<Player> getPlayers() {
        Set<Player> result = new HashSet<>();
        
        // BUGFIX: Validar que playersInZone no sea null
        if (playersInZone == null) {
            return result; // Devolver conjunto vacío en lugar de null
        }
        
        try {
            // BUGFIX: Crear copia para evitar ConcurrentModificationException
            Set<UUID> playersCopy;
            synchronized (playersInZone) {
                playersCopy = new HashSet<>(playersInZone);
            }
            
            for (UUID id : playersCopy) {
                if (id != null) { // BUGFIX: Validar que el UUID no sea null
                    Player p = Bukkit.getPlayer(id);
                    if (p != null && p.isOnline()) {
                        result.add(p);
                    }
                }
            }
        } catch (Exception e) {
            // BUGFIX: Capturar cualquier excepción y log sin romper el flujo
            if (plugin != null) {
                plugin.getLogger().warning("Error obteniendo jugadores de la zona " + name + ": " + e.getMessage());
            }
        }
        
        return result;
    }

    private boolean deathOccurred = false;

    public void setDeathOccurred(boolean occurred) {
        this.deathOccurred = occurred;
    }

    public boolean hasDeathOccurred() {
        return deathOccurred;
    }

    // Opcionalmente, un método para resetearlo:
    public void resetDeathOccurred() {
        this.deathOccurred = false;
    }

    public int getCooldownEnd() {
        return (int) cooldownEnd;
    }

    public boolean isCountdownRunning() {
        return countdownRunning;
    }

    public void setCountdownRunning(boolean running) {
        this.countdownRunning = running;
    }
    
    // NUEVO: Métodos para trackear el último jugador que se salió
    public UUID getLastPlayerThatLeft() {
        return lastPlayerThatLeft;
    }
    
    public void setLastPlayerThatLeft(UUID playerUUID) {
        this.lastPlayerThatLeft = playerUUID;
    }
    
    public void clearLastPlayerThatLeft() {
        this.lastPlayerThatLeft = null;
    }

    // Métodos para configurar la región de la barrera

    /**
     * Establece el área de la barrera usando 6 valores.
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
     * Establece el área de la barrera usando dos Location.
     */
    public void setBarrierArea(Location point1, Location point2) {
        setBarrierArea(point1.getX(), point1.getY(), point1.getZ(), point2.getX(), point2.getY(), point2.getZ());
    }

    public Material getBarrierMaterial() {
        return properties.getBarrierMaterial();
    }

    /**
     * Permite cambiar el material de la barrera.
     */
    public void setBarrierMaterial(Material material) {
        if (material != null && material.isBlock()) {
            properties.setBarrierMaterial(material);
        }
    }

    public Location getTeleportLocation() {
        return teleportLocation;
    }

    public void setTeleportLocation(Location teleportLocation) {
        this.teleportLocation = teleportLocation;
    }

    /**
     * Construye la barrera usando el material definido (configurable) en la región establecida.
     */
    public void buildBarrier() {
        World world = getWorld();
        Material barrierMaterial = getBarrierMaterial();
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
        Location center = new Location(world, (barrierMinX + barrierMaxX) / 2, (barrierMinY + barrierMaxY) / 2, (barrierMinZ + barrierMaxZ) / 2);
        world.playSound(center, Sound.BLOCK_GLASS_PLACE, 1.0f, 1.0f);

        // NUEVO: Si el combat log está activado, registrar combate entre todos los jugadores
        if (plugin != null && properties.isCombatLog() && playersInZone.size() >= 2) {
            initiateCombatLogForAllPlayers();
        } else if (plugin == null) {
            // Si el plugin es nulo, simplemente lo logeamos sin lanzar un error
            Bukkit.getLogger().warning("[Zone] Error: plugin reference is null in buildBarrier method");
        }
    }

    /**
     * Inicia el combat log entre todos los jugadores en la room automáticamente
     */
    private void initiateCombatLogForAllPlayers() {
        if (playersInZone.size() < 2) return;

        // Convertir Set<UUID> a List<UUID> para acceder por índice
        List<UUID> players = new ArrayList<>(playersInZone);

        // En una room normal generalmente hay 2 jugadores, pero podría haber más
        // Registrar cada jugador en combate con todos los demás
        for (int i = 0; i < players.size(); i++) {
            UUID player1 = players.get(i);
            for (int j = i + 1; j < players.size(); j++) {
                UUID player2 = players.get(j);

                // Registrar combate entre estos dos jugadores
                playersInCombat.put(player1, player2);
                playersInCombat.put(player2, player1);

                // Notificar a los jugadores que el combat log está activo
                notifyCombatLogActivated(player1, player2);
            }
        }

        // Establecer combatOccurred a true para indicar que el combate ha comenzado
        combatOccurred = true;
    }

    /**
     * Notifica a los jugadores que el combat log está activo
     */
    private void notifyCombatLogActivated(UUID player1UUID, UUID player2UUID) {
        Player player1 = Bukkit.getPlayer(player1UUID);
        Player player2 = Bukkit.getPlayer(player2UUID);

        if (player1 != null && player1.isOnline()) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("opponent", player2 != null ? player2.getName() : "otro jugador");
            player1.sendMessage(ChatColor.translateAlternateColorCodes('&',
                    plugin.getMessage("combatLogActivated", placeholders)));
        }

        if (player2 != null && player2.isOnline()) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("opponent", player1 != null ? player1.getName() : "otro jugador");
            player2.sendMessage(ChatColor.translateAlternateColorCodes('&',
                    plugin.getMessage("combatLogActivated", placeholders)));
        }
    } 
    
    /**
     * Remueve la barrera y reproduce sonido; se evita reproducir sonido múltiples veces.
     */
    public void removeBarrier() {
        if (!barrierActive) return;

        World world = getWorld();
        Material barrierMaterial = getBarrierMaterial();
        int bx1 = (int) Math.floor(barrierMinX);
        int by1 = (int) Math.floor(barrierMinY);
        int bz1 = (int) Math.floor(barrierMinZ);
        int bx2 = (int) Math.ceil(barrierMaxX);
        int by2 = (int) Math.ceil(barrierMaxY);
        int bz2 = (int) Math.ceil(barrierMaxZ);

        // Eliminar bloques de barrera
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
        countdownRunning = false; // Asegurarse de que el estado del contador se reinicie

        Location center = new Location(world, (bx1 + bx2) / 2, (by1 + by2) / 2, (bz1 + bz2) / 2);
        world.playSound(center, Sound.BLOCK_GLASS_BREAK, 1.0f, 1.0f);
    }

    public boolean isBarrierActive() {
        return barrierActive;
    }

    /**
     * Registra daño entre jugadores en esta zona.
     */
    public void registerCombatDamage(UUID attacker, UUID victim) {
        damageOccurred = true;
        long currentTime = System.currentTimeMillis();
        lastCombatTime.put(attacker, currentTime);
        lastCombatTime.put(victim, currentTime);

        // Registrar combate entre jugadores para combat log
        if (properties.isCombatLog()) {
            playersInCombat.put(attacker, victim);
            playersInCombat.put(victim, attacker);
        }
    }

    /**
     * Verifica si un jugador ha estado en combate recientemente.
     */
    public boolean hasRecentCombat(UUID playerUUID) {
        Long lastCombat = lastCombatTime.get(playerUUID);
        if (lastCombat == null) return false;
        return System.currentTimeMillis() - lastCombat < COMBAT_TIMEOUT;
    }

    /**
     * Verifica si ha ocurrido daño entre jugadores en esta zona.
     */
    public boolean hasDamageOccurred() {
        return damageOccurred;
    }

    /**
     * Resetea el estado de daño ocurrido.
     */
    public void resetDamageOccurred() {
        damageOccurred = false;
    }

    /**
     * Retorna las coordenadas de la barrera como un array:
     * [minX, minY, minZ, maxX, maxY, maxZ]
     */
    public double[] getBarrierCoordinates() {
        // Si no hay barrera configurada, devolver null
        if (barrierMinX == 0 && barrierMinY == 0 && barrierMinZ == 0 &&
                barrierMaxX == 0 && barrierMaxY == 0 && barrierMaxZ == 0) {
            return null;
        }

        return new double[] {
                barrierMinX, barrierMinY, barrierMinZ,
                barrierMaxX, barrierMaxY, barrierMaxZ
        };
    }

    /**
     * Verifica si una ubicación está dentro de la zona principal (no solo dentro de la barrera)
     * La zona principal es ligeramente más pequeña que la barrera completa
     */
    public boolean isInMainZone(Location loc) {
        // Si no hay coordenadas de zona establecidas, no está en la zona
        if (minX == 0 && minY == 0 && minZ == 0 && maxX == 0 && maxY == 0 && maxZ == 0) {
            return false;
        }

        // Añadir un pequeño margen interno para la zona principal (más pequeña que la barrera)
        double margin = 1.0; // 1 bloque de margen

        double x = loc.getX();
        double y = loc.getY();
        double z = loc.getZ();

        // Verificar si está dentro de la zona principal (con margen)
        return x > (minX + margin) && x < (maxX - margin) &&
                y > (minY + margin) && y < (maxY - margin) &&
                z > (minZ + margin) && z < (maxZ - margin);
    }

    public boolean hasCombatOccurred() {
        return combatOccurred;
    }

    public void setCombatOccurred(boolean combatOccurred) {
        this.combatOccurred = combatOccurred;
    }

    public double getMinX() {
        return minX;
    }

    public double getMinY() {
        return minY;
    }

    public double getMinZ() {
        return minZ;
    }

    public double getMaxX() {
        return maxX;
    }

    public double getMaxY() {
        return maxY;
    }

    public double getMaxZ() {
        return maxZ;
    }

    // Métodos para manejar ZoneProperties

    public ZoneProperties getProperties() {
        return properties;
    }

    public void setProperties(ZoneProperties properties) {
        if (properties != null) {
            this.properties = properties;

            // Aplicar los nuevos efectos a todos los jugadores en la zona
            for (UUID uuid : playersInZone) {
                Player player = Bukkit.getPlayer(uuid);
                if (player != null && player.isOnline()) {
                    removeEffectsFromPlayer(player);
                    applyEffectsToPlayer(player);
                }
            }
        }
    }

    /**
     * Aplica los efectos de poción configurados a un jugador
     */
    private void applyEffectsToPlayer(Player player) {
        if (player == null || !player.isOnline()) return;

        // Remover efectos existentes primero
        removeEffectsFromPlayer(player);

        // Aplicar nuevos efectos
        List<PotionEffect> effects = properties.createPotionEffects();
        for (PotionEffect effect : effects) {
            player.addPotionEffect(effect);
        }
    }

    /**
     * Elimina los efectos de poción de un jugador
     */
    private void removeEffectsFromPlayer(Player player) {
        if (player == null || !player.isOnline()) return;

        // Eliminar todos los efectos configurados
        for (ZoneProperties.PotionEffectData effectData : properties.getPotionEffects()) {
            player.removePotionEffect(effectData.getType());
        }
    }

    /**
     * Verifica si un jugador está en combate (para combat log)
     */
    public boolean isPlayerInCombat(UUID playerUUID) {
        return playersInCombat.containsKey(playerUUID);
    }

    /**
     * Elimina el estado de combate de un jugador
     */
    public void removePlayerFromCombat(UUID playerUUID) {
        UUID opponent = playersInCombat.remove(playerUUID);
        if (opponent != null) {
            playersInCombat.remove(opponent);
        }
    }

    /**
     * Obtiene el oponente de un jugador en combate
     */
    public UUID getPlayerCombatOpponent(UUID playerUUID) {
        return playersInCombat.get(playerUUID);
    }

    /**
     * Maneja cuando un jugador sale durante combate con combat log activado
     */
    private void handleCombatLogLeave(UUID playerUUID) {
        // Evitar bucle infinito
        if (processingCombatLog.contains(playerUUID)) {
            return;
        }

        processingCombatLog.add(playerUUID);
        try {
            UUID opponentUUID = getPlayerCombatOpponent(playerUUID);
            if (opponentUUID == null) return;

            Player player = Bukkit.getPlayer(playerUUID);
            Player opponent = Bukkit.getPlayer(opponentUUID);
            
            if (player != null && player.isOnline() && opponent != null && opponent.isOnline()) {
                // BUGFIX: En lugar de matar, transferir ítems directamente al oponente
                Bukkit.getScheduler().runTask(plugin, () -> {
                    // Transferir inventario completo
                    for (ItemStack item : player.getInventory().getContents()) {
                        if (item != null && item.getType() != Material.AIR) {
                            Map<Integer, ItemStack> leftover = opponent.getInventory().addItem(item);
                            // Si no cabe todo en el inventario, tirarlo al suelo
                            for (ItemStack leftoverItem : leftover.values()) {
                                opponent.getWorld().dropItemNaturally(opponent.getLocation(), leftoverItem);
                            }
                        }
                    }
                    
                    // Transferir armadura también
                    for (ItemStack item : player.getInventory().getArmorContents()) {
                        if (item != null && item.getType() != Material.AIR) {
                            Map<Integer, ItemStack> leftover = opponent.getInventory().addItem(item);
                            for (ItemStack leftoverItem : leftover.values()) {
                                opponent.getWorld().dropItemNaturally(opponent.getLocation(), leftoverItem);
                            }
                        }
                    }
                    
                    // Limpiar inventario del jugador que se fue
                    player.getInventory().clear();
                    
                    // Notificar transferencia
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("player", player.getName());
                    opponent.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            plugin.getMessage("receivedItemsFromCombatLeave", placeholders)));
                            
                    placeholders.put("opponent", opponent.getName());
                    player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            plugin.getMessage("combatLogDefeat", placeholders)));
                            
                    // Ahora sí, matarlo después de transferir
                    player.setHealth(0);
                });
            }

            // Eliminar el estado de combate
            removePlayerFromCombat(playerUUID);
        } finally {
            // Siempre eliminar del conjunto de procesamiento
            processingCombatLog.remove(playerUUID);
        }
    }

    /**
     * Verifica si el keep inventory está activado para esta zona
     */
    public boolean isKeepInventoryEnabled() {
        return properties.isKeepInventory();
    }

    public void setName(String name) {
        this.name = name;
    }

    /**
     * Añade un jugador a un equipo específico
     * @param uuid UUID del jugador
     * @param team Número de equipo (1 o 2)
     * @return true si se agregó correctamente, false si el equipo está lleno
     */
    public boolean addPlayerToTeam(UUID uuid, int team) {
        if (team != 1 && team != 2) return false;

        // For traditional rooms, default team size limit (2v2/4v4 logic moved to NormalTeamRoom)
        int maxPerTeam = 2; // Default for traditional teams

        int teamCount = 0;
        for (Map.Entry<UUID, Integer> entry : playerTeams.entrySet()) {
            if (entry.getValue() == team) {
                teamCount++;
            }
        }

        if (teamCount >= maxPerTeam) return false;

        // Agregar al jugador y asignar equipo
        if (!playersInZone.contains(uuid)) {
            if (playersInZone.size() >= allowedPlayers) return false;
            playersInZone.add(uuid);
        }

        playerTeams.put(uuid, team);

        // Aplicar efectos al jugador si está online
        Player player = Bukkit.getPlayer(uuid);
        if (player != null && player.isOnline()) {
            applyEffectsToPlayer(player);
        }

        return true;
    }

    /**
     * Obtiene el equipo de un jugador
     * @return número de equipo (1 o 2) o 0 si no está en ningún equipo
     */
    public int getPlayerTeam(UUID uuid) {
        return playerTeams.getOrDefault(uuid, 0);
    }

    /**
     * Verifica la cantidad de jugadores en cada equipo
     * @return Mapa con la cantidad de jugadores por equipo
     */
    public Map<Integer, Integer> getTeamCounts() {
        Map<Integer, Integer> counts = new HashMap<>();

        for (Integer team : playerTeams.values()) {
            counts.put(team, counts.getOrDefault(team, 0) + 1);
        }

        return counts;
    }
}