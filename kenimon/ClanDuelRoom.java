package mp.kenimon;

import java.util.*;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;

import me.ulrich.clans.Clans;
import me.ulrich.clans.api.PlayerAPIManager;

public class ClanDuelRoom {
    private String name;
    private World world;
    private double minX, minY, minZ;
    private double maxX, maxY, maxZ;
    private Location teleportLocation; // Para overflow
    private int maxPlayersPerClan; // Configurar 2v2 o 4v4
    private int maxPlayersPerTeam; // Para soporte de 4v4 sin clanes
    private boolean requireClans = true; // Para indicar si la room requiere clanes o no

    // Región específica para la barrera definida en el config.yml
    private Location barrierPoint1;
    private Location barrierPoint2;
    // Material configurable para la barrera (por defecto GLASS)
    private Material barrierMaterial = Material.GLASS;
    // Bandera para controlar si la barrera está activa
    private boolean barrierActive = false;

    // Mapa que relaciona el nombre del clan con los jugadores (UUID) en la room.
    private Map<String, Set<UUID>> clanPlayers = new HashMap<>();

    // Para rooms sin clanes, simplemente usamos equipos numerados
    private Map<Integer, Set<UUID>> teamPlayers = new HashMap<>();

    // Estado de la room
    private boolean countdownRunning = false;
    private boolean combatStarted = false;

    // Propiedades avanzadas (como en Zone)
    private ZoneProperties properties = new ZoneProperties();

    public ClanDuelRoom(String name, World world, double minX, double minY, double minZ,
                        double maxX, double maxY, double maxZ) {
        this.name = name;
        this.world = world;
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
        this.maxPlayersPerClan = 2; // Por defecto 2v2
        this.maxPlayersPerTeam = 2; // Por defecto 2v2 para equipos sin clan
    }

    public void setMaxPlayersPerClan(int maxPlayersPerClan) {
        this.maxPlayersPerClan = maxPlayersPerClan;
    }

    public int getMaxPlayersPerClan() {
        return maxPlayersPerClan;
    }

    public void setMaxPlayersPerTeam(int maxPlayersPerTeam) {
        this.maxPlayersPerTeam = maxPlayersPerTeam;
    }

    public int getMaxPlayersPerTeam() {
        return maxPlayersPerTeam;
    }

    public boolean isRequireClans() {
        return requireClans;
    }

    public void setRequireClans(boolean requireClans) {
        this.requireClans = requireClans;
    }

    public int getMaxTotalPlayers() {
        if (requireClans) {
            return maxPlayersPerClan * 2; // 2 clanes
        } else {
            return maxPlayersPerTeam * 2; // 2 equipos
        }
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public World getWorld() {
        return world;
    }

    /**
     * Verifica si una ubicación está dentro de la zona general de la room.
     */
    public boolean isInRoom(Location loc) {
        if (!loc.getWorld().equals(world))
            return false;
        double x = loc.getX(), y = loc.getY(), z = loc.getZ();
        return (x >= minX && x <= maxX) &&
                (y >= minY && y <= maxY) &&
                (z >= minZ && z <= maxZ);
    }

    public void setTeleportLocation(Location loc) {
        this.teleportLocation = loc;
    }

    public Location getTeleportLocation() {
        return teleportLocation;
    }

    /**
     * Establece la región para la barrera usando dos objetos Location.
     */
    public void setBarrierArea(Location point1, Location point2) {
        this.barrierPoint1 = point1;
        this.barrierPoint2 = point2;
    }

    /**
     * Sobrecarga: Establece la región para la barrera usando 6 parámetros double.
     */
    public void setBarrierArea(double bx1, double by1, double bz1, double bx2, double by2, double bz2) {
        Location loc1 = new Location(world, bx1, by1, bz1);
        Location loc2 = new Location(world, bx2, by2, bz2);
        setBarrierArea(loc1, loc2);
    }

    /**
     * Permite cambiar el material de la barrera.
     */
    public void setBarrierMaterial(Material material) {
        this.barrierMaterial = material;
    }

    public Material getBarrierMaterial() {
        return barrierMaterial;
    }

    public boolean isBarrierActive() {
        return barrierActive;
    }

    public boolean isCombatStarted() {
        return combatStarted;
    }

    public void setCombatStarted(boolean combatStarted) {
        this.combatStarted = combatStarted;
    }

    public boolean isCountdownRunning() {
        return countdownRunning;
    }

    public void setCountdownRunning(boolean countdownRunning) {
        this.countdownRunning = countdownRunning;
    }

    /**
     * Intenta agregar a un jugador a la room según su clan.
     */
    public boolean addPlayer(UUID uuid, String clan) {
        if (requireClans) {
            // Modo clanes
            if (clan == null || clan.isEmpty()) {
                return false;
            }

            // Si ya hay dos clanes diferentes y este clan no es uno de ellos, rechazar
            if (clanPlayers.size() == 2 && !clanPlayers.containsKey(clan)) {
                return false;
            }

            Set<UUID> team = clanPlayers.get(clan);
            if (team == null) {
                // Si ya hay dos clanes, no se puede añadir un tercero
                if (clanPlayers.size() >= 2) {
                    return false;
                }
                team = new HashSet<>();
                clanPlayers.put(clan, team);
            }

            // Verificar límite por clan
            if (team.size() >= maxPlayersPerClan) {
                return false;
            }

            team.add(uuid);
        } else {
            // Modo equipos sin clanes - cualquiera puede entrar hasta llenar equipos
            if (teamPlayers.size() < 2) {
                // Si hay menos de 2 equipos, crear uno nuevo
                int teamNumber = teamPlayers.size() + 1;
                Set<UUID> team = new HashSet<>();
                team.add(uuid);
                teamPlayers.put(teamNumber, team);
            } else {
                // Buscar el equipo con menos jugadores
                int team1Size = teamPlayers.get(1) != null ? teamPlayers.get(1).size() : 0;
                int team2Size = teamPlayers.get(2) != null ? teamPlayers.get(2).size() : 0;

                if (team1Size < team2Size && team1Size < maxPlayersPerTeam) {
                    teamPlayers.get(1).add(uuid);
                } else if (team2Size < maxPlayersPerTeam) {
                    teamPlayers.get(2).add(uuid);
                } else {
                    return false; // No hay espacio en ningún equipo
                }
            }
        }

        // Aplicar efectos de la zona al jugador
        Player player = Bukkit.getPlayer(uuid);
        if (player != null && player.isOnline()) {
            applyEffectsToPlayer(player);
        }

        return true;
    }

    /**
     * Intenta agregar a un jugador a un equipo específico (para rooms sin clanes)
     */
    public boolean addPlayerToTeam(UUID uuid, int teamNumber) {
        if (requireClans) {
            return false; // No permitido en modo clanes
        }

        if (teamNumber < 1 || teamNumber > 2) {
            return false; // Solo equipos 1 y 2
        }

        // Obtener o crear el equipo
        Set<UUID> team = teamPlayers.computeIfAbsent(teamNumber, k -> new HashSet<>());

        // Verificar si hay espacio
        if (team.size() >= maxPlayersPerTeam) {
            return false;
        }

        team.add(uuid);

        // Aplicar efectos
        Player player = Bukkit.getPlayer(uuid);
        if (player != null && player.isOnline()) {
            applyEffectsToPlayer(player);
        }

        return true;
    }

    /**
     * Remueve a un jugador de la room dado su clan.
     */
    public void removePlayer(UUID uuid, String clan) {
        if (requireClans && clan != null && clanPlayers.containsKey(clan)) {
            Set<UUID> team = clanPlayers.get(clan);
            team.remove(uuid);
            if (team.isEmpty()) {
                clanPlayers.remove(clan);
            }
        } else {
            // Intentar remover de ambos equipos en modo sin clanes
            for (Map.Entry<Integer, Set<UUID>> entry : teamPlayers.entrySet()) {
                if (entry.getValue().remove(uuid) && entry.getValue().isEmpty()) {
                    teamPlayers.remove(entry.getKey());
                }
            }
        }

        // Eliminar efectos
        Player player = Bukkit.getPlayer(uuid);
        if (player != null && player.isOnline()) {
            removeEffectsFromPlayer(player);
        }
    }

    /**
     * Remueve a un jugador de la room sin necesidad de conocer su clan.
     */
    public void removePlayer(UUID uuid) {
        // Modo clanes
        for (String clan : new HashSet<>(clanPlayers.keySet())) {
            Set<UUID> team = clanPlayers.get(clan);
            if (team != null && team.contains(uuid)) {
                team.remove(uuid);
                if (team.isEmpty()) {
                    clanPlayers.remove(clan);
                }
            }
        }

        // Modo equipos sin clanes
        for (int team : new HashSet<>(teamPlayers.keySet())) {
            Set<UUID> players = teamPlayers.get(team);
            if (players != null && players.remove(uuid) && players.isEmpty()) {
                teamPlayers.remove(team);
            }
        }

        // Eliminar efectos
        Player player = Bukkit.getPlayer(uuid);
        if (player != null && player.isOnline()) {
            removeEffectsFromPlayer(player);
        }
    }

    /**
     * Retorna una copia del conjunto de jugadores (UUID) para un clan.
     */
    public Set<UUID> getPlayersForClan(String clan) {
        if (clanPlayers.containsKey(clan)) {
            return new HashSet<>(clanPlayers.get(clan));
        }
        return new HashSet<>();
    }

    /**
     * Retorna una copia del conjunto de jugadores (UUID) para un equipo.
     */
    public Set<UUID> getPlayersForTeam(int teamNumber) {
        if (teamPlayers.containsKey(teamNumber)) {
            return new HashSet<>(teamPlayers.get(teamNumber));
        }
        return new HashSet<>();
    }

    /**
     * BUGFIX: Devuelve el número total de jugadores actualmente en la room
     * No debe contar tanto clanes como equipos - solo el tipo que corresponde
     */
    public int getTotalPlayers() {
        int total = 0;

        if (requireClans) {
            // Solo contar jugadores en clanes
            for (Set<UUID> team : clanPlayers.values()) {
                if (team != null) {
                    total += team.size();
                }
            }
        } else {
            // Solo contar jugadores en equipos normales
            for (Set<UUID> team : teamPlayers.values()) {
                if (team != null) {
                    total += team.size();
                }
            }
        }

        return total;
    }

    /**
     * Obtiene todos los jugadores en la room, independientemente del equipo o clan
     */
    public Set<UUID> getAllPlayers() {
        Set<UUID> allPlayers = new HashSet<>();

        // Añadir jugadores de clanes
        for (Set<UUID> team : clanPlayers.values()) {
            allPlayers.addAll(team);
        }

        // Añadir jugadores de equipos
        for (Set<UUID> team : teamPlayers.values()) {
            allPlayers.addAll(team);
        }

        return allPlayers;
    }

    /**
     * Obtiene todos los jugadores activos en la room como objetos Player
     */
    public Set<Player> getPlayers() {
        Set<Player> players = new HashSet<>();
        for (UUID uuid : getAllPlayers()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                players.add(player);
            }
        }
        return players;
    }

    /**
     * Indica si la room está llena (máximo maxTotalPlayers).
     */
    public boolean isFull() {
        return getTotalPlayers() >= getMaxTotalPlayers();
    }

    /**
     * Verifica si hay suficientes jugadores para activar la barrera
     */
    public boolean readyForBarrier() {
        if (requireClans) {
            // Para rooms de clanes:
            // 1. Deben haber exactamente 2 clanes
            if (clanPlayers.size() != 2) {
                Bukkit.getLogger().info("readyForBarrier: No hay exactamente 2 clanes. Clanes actuales: " + clanPlayers.size());
                return false;
            }

            // 2. Verificar que cada clan tenga exactamente el número requerido de jugadores
            // Convertir el conjunto a una lista para poder acceder por índice
            List<String> clanList = new ArrayList<>(clanPlayers.keySet());
            if (clanList.size() != 2) {
                Bukkit.getLogger().info("readyForBarrier: Lista de clanes no tiene 2 elementos: " + clanList.size());
                return false;
            }

            String clan1 = clanList.get(0);
            String clan2 = clanList.get(1);

            Set<UUID> clan1Members = clanPlayers.get(clan1);
            Set<UUID> clan2Members = clanPlayers.get(clan2);

            // Verificar que ambos clanes tengan el número correcto de jugadores
            boolean clan1Ready = clan1Members != null && clan1Members.size() == maxPlayersPerClan;
            boolean clan2Ready = clan2Members != null && clan2Members.size() == maxPlayersPerClan;

            Bukkit.getLogger().info("readyForBarrier: Clan1 (" + clan1 + "): " +
                    (clan1Members != null ? clan1Members.size() : 0) + "/" + maxPlayersPerClan +
                    " jugadores. Listo: " + clan1Ready);
            Bukkit.getLogger().info("readyForBarrier: Clan2 (" + clan2 + "): " +
                    (clan2Members != null ? clan2Members.size() : 0) + "/" + maxPlayersPerClan +
                    " jugadores. Listo: " + clan2Ready);

            return clan1Ready && clan2Ready;
        } else {
            // Para rooms normales con equipos:
            // Debe haber exactamente maxPlayersPerTeam * 2 jugadores
            int total = getTotalPlayers();
            boolean ready = total == maxPlayersPerTeam * 2;
            Bukkit.getLogger().info("readyForBarrier: Room normal - Total jugadores: " + total + "/" +
                    (maxPlayersPerTeam * 2) + ". Listo: " + ready);
            return ready;
        }
    }

    /**
     * Devuelve la lista de nombres de clanes presentes en la room.
     */
    public Set<String> getClans() {
        return clanPlayers.keySet();
    }

    /**
     * Devuelve la lista de equipos presentes en la room (solo para modo sin clanes).
     */
    public Set<Integer> getTeams() {
        return teamPlayers.keySet();
    }

    /**
     * Construye la barrera usando el material definido en barrierMaterial en la región
     * definida por barrierPoint1 y barrierPoint2.
     */
    public void buildBarrier() {
        if (barrierPoint1 == null || barrierPoint2 == null) {
            return;
        }
        World world = getWorld();
        int bx1 = Math.min(barrierPoint1.getBlockX(), barrierPoint2.getBlockX());
        int by1 = Math.min(barrierPoint1.getBlockY(), barrierPoint2.getBlockY());
        int bz1 = Math.min(barrierPoint1.getBlockZ(), barrierPoint2.getBlockZ());
        int bx2 = Math.max(barrierPoint1.getBlockX(), barrierPoint2.getBlockX());
        int by2 = Math.max(barrierPoint1.getBlockY(), barrierPoint2.getBlockY());
        int bz2 = Math.max(barrierPoint1.getBlockZ(), barrierPoint2.getBlockZ());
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
        combatStarted = true;
        Location center = new Location(world, (bx1 + bx2) / 2.0, (by1 + by2) / 2.0, (bz1 + bz2) / 2.0);
        world.playSound(center, org.bukkit.Sound.BLOCK_GLASS_PLACE, 1.0f, 1.0f);
    }

    /**
     * Remueve la barrera, reemplazando los bloques del perímetro por aire.
     */
    public void removeBarrier() {
        if (!barrierActive) return;
        if (barrierPoint1 == null || barrierPoint2 == null) {
            return;
        }
        World world = getWorld();
        int bx1 = Math.min(barrierPoint1.getBlockX(), barrierPoint2.getBlockX());
        int by1 = Math.min(barrierPoint1.getBlockY(), barrierPoint2.getBlockY());
        int bz1 = Math.min(barrierPoint1.getBlockZ(), barrierPoint2.getBlockZ());
        int bx2 = Math.max(barrierPoint1.getBlockX(), barrierPoint2.getBlockX());
        int by2 = Math.max(barrierPoint1.getBlockY(), barrierPoint2.getBlockY());
        int bz2 = Math.max(barrierPoint1.getBlockZ(), barrierPoint2.getBlockZ());
        for (int x = bx1; x <= bx2; x++) {
            for (int y = by1; y <= by2; y++) {
                for (int z = bz1; z <= bz2; z++) {
                    if (x == bx1 || x == bx2 || y == by1 || y == by2 || z == bz1 || z == bz2) {
                        if (world.getBlockAt(x, y, z).getType() == barrierMaterial) {
                            world.getBlockAt(x, y, z).setType(org.bukkit.Material.AIR);
                        }
                    }
                }
            }
        }
        barrierActive = false;
        countdownRunning = false;
        Location center = new Location(world, (bx1 + bx2) / 2.0, (by1 + by2) / 2.0, (bz1 + bz2) / 2.0);
        world.playSound(center, org.bukkit.Sound.BLOCK_GLASS_BREAK, 1.0f, 1.0f);
    }

    /**
     * Obtiene el clan del jugador usando UltimateClans.
     * Se asume que UltimateClans está cargado y que PlayerAPIManager ofrece el método getClanID(UUID)
     * que retorna un Optional<UUID>, que se convierte a String.
     */
    public static String getClan(Player player, Plugin plugin) {
        org.bukkit.plugin.Plugin p = Bukkit.getPluginManager().getPlugin("UltimateClans");
        if (p == null || !(p instanceof Clans)) {
            plugin.getLogger().warning("UltimateClans no se encontró.");
            return null;
        }
        Clans clans = (Clans) p;
        PlayerAPIManager playerManager = clans.getPlayerAPI();
        Optional<UUID> optionalTag = playerManager.getClanID(player.getUniqueId());
        return optionalTag.map(UUID::toString).orElse(null);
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
    /**
     * Obtiene el primer punto de la barrera.
     * @return Ubicación del primer punto de la barrera
     */
    public Location getBarrierPoint1() {
        return barrierPoint1;
    }

    /**
     * Obtiene el segundo punto de la barrera.
     * @return Ubicación del segundo punto de la barrera
     */
    public Location getBarrierPoint2() {
        return barrierPoint2;
    }

    // Métodos para ZoneProperties
    public ZoneProperties getProperties() {
        return properties;
    }

    public void setProperties(ZoneProperties properties) {
        if (properties != null) {
            this.properties = properties;

            // Aplicar los nuevos efectos a todos los jugadores en la room
            for (Player player : getPlayers()) {
                removeEffectsFromPlayer(player);
                applyEffectsToPlayer(player);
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
     * Verifica si el keep inventory está activado para esta zona
     */
    public boolean isKeepInventoryEnabled() {
        return properties.isKeepInventory();
    }

    /**
     * Verifica si el combat log está activado para esta zona
     */
    public boolean isCombatLogEnabled() {
        return properties.isCombatLog();
    }
}