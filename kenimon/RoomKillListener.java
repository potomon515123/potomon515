package mp.kenimon;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.*;

public class RoomKillListener implements Listener {

    private final ZonePlugin plugin;

    public RoomKillListener(ZonePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        // BUGFIX: Validaciones NPE críticas
        if (event == null || event.getEntity() == null || plugin == null) {
            return;
        }
        
        Player victim = event.getEntity();
        if (victim == null) return;
        
        Player killer = victim.getKiller(); // Puede ser null si no fue asesinado por otro jugador
        UUID victimUUID = victim.getUniqueId();
        if (victimUUID == null) return;

        // Evitar procesar la muerte dos veces
        if (victim.hasMetadata("KillProcessed")) {
            return;
        }
        
        try {
            victim.setMetadata("KillProcessed", new FixedMetadataValue(plugin, true));
        } catch (Exception e) {
            plugin.getLogger().warning("Error estableciendo metadata de muerte: " + e.getMessage());
            return;
        }

        // BUGFIX: Buscar la zona donde ocurrió la muerte con validaciones
        Location deathLoc = victim.getLocation();
        if (deathLoc == null) {
            plugin.getLogger().warning("Ubicación de muerte es null para " + victim.getName());
            return;
        }
        
        // NEW: Primero buscar en team rooms
        NormalTeamRoom foundTeamRoom = null;
        try {
            if (plugin.getNormalTeamRooms() != null) {
                for (NormalTeamRoom teamRoom : plugin.getNormalTeamRooms().values()) {
                    if (teamRoom != null && teamRoom.isInRoom(deathLoc)) {
                        foundTeamRoom = teamRoom;
                        break;
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Error buscando team room de muerte: " + e.getMessage());
        }
        
        // Si es team room, usar lógica especializada
        if (foundTeamRoom != null) {
            handleTeamRoomDeath(victim, killer, foundTeamRoom);
            return;
        }
        
        Zone foundZone = null;

        // BUGFIX: Buscar en todas las zonas tradicionales con validaciones
        try {
            if (plugin.getZones() != null) {
                for (Zone z : plugin.getZones().values()) {
                    if (z != null && z.isInZone(deathLoc)) {
                        foundZone = z;
                        break;
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Error buscando zona de muerte: " + e.getMessage());
            return;
        }

        if (foundZone == null) return; // No estaba en ninguna zona

        // BUGFIX: Verificar y registrar datos antes de remover al jugador de la zona
        String roomName = foundZone.getName();
        if (roomName == null || roomName.trim().isEmpty()) {
            plugin.getLogger().warning("Room sin nombre válido en muerte");
            return;
        }
        
        String roomMode = plugin.getConfig().getString("zones." + roomName + ".roomMode", "traditional");
        
        Set<UUID> remainingPlayers;
        try {
            remainingPlayers = new HashSet<>(foundZone.getPlayersInZone());
            remainingPlayers.remove(victimUUID); // Eliminar a la víctima
        } catch (Exception e) {
            plugin.getLogger().warning("Error obteniendo jugadores de zona: " + e.getMessage());
            return;
        }
        
        int remainingCount = remainingPlayers.size();

        // Log de diagnóstico
        plugin.getLogger().info("[DEATH] Muerte en room " + roomName + " - Modo: " + roomMode +
                " - Jugadores restantes: " + remainingCount);

        // BUGFIX: Remover al jugador muerto de la zona de manera segura
        try {
            foundZone.removePlayer(victimUUID);
            if (plugin.getPlayerZoneMap() != null) {
                plugin.getPlayerZoneMap().remove(victimUUID);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Error removiendo jugador de zona: " + e.getMessage());
        }

        // BUGFIX: Procesar estadísticas y apuestas con validaciones
        if (killer != null && killer.getUniqueId() != null) {
            try {
                // Registrar kill para el killer
                plugin.getDatabaseManager().addKill(killer.getUniqueId());
                
                // Determinar tipo de room para estadísticas
                String roomType = getRoomType(foundZone);
                if (roomType != null) {
                    RoomStatsManager.recordWin(killer, roomName, roomType, victim);
                    RoomStatsManager.recordLoss(victim, roomName, roomType, killer);
                    RoomStatsManager.recordKill(killer, roomType);
                    RoomStatsManager.recordDeath(victim, roomType);
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Error procesando estadísticas: " + e.getMessage());
            }
        }

        // BUGFIX: Enviar mensaje al jugador con validaciones
        try {
            Map<String, String> placeholders = new HashMap<>();
                            placeholders.put("room", foundZone.getName());
            victim.sendMessage(ChatColor.translateAlternateColorCodes('&',
                    plugin.getMessage("playerDeath", placeholders)));
        } catch (Exception e) {
            plugin.getLogger().warning("Error enviando mensaje de muerte: " + e.getMessage());
        }

        // BUGFIX CRÍTICO: Determinar cuándo iniciar el countdown basado en equipos sobrevivientes
        if (foundZone.isBarrierActive()) {
            boolean shouldStartCountdown = false;

            // Según el tipo de room, determinar si debe iniciar el countdown
            switch (roomMode) {
                case "traditional": // Room 1v1
                    // En 1v1, iniciar countdown cuando quede 1 jugador (el ganador)
                    shouldStartCountdown = (remainingCount == 1);
                    break;

                case "normal_2v2": // Room 2v2 - Now handled by NormalTeamRoom
                case "normal_4v4": // Room 4v4 - Now handled by NormalTeamRoom
                    // Delegate to NormalTeamRoom if available
                    NormalTeamRoom teamRoom = plugin.getNormalTeamRooms().get(foundZone.getName());
                    if (teamRoom != null) {
                        shouldStartCountdown = teamRoom.shouldStartCountdown();
                    } else {
                        // Fallback to old logic during migration
                        shouldStartCountdown = checkIfOnlyOneTeamRemains(foundZone, roomMode);
                    }
                    break;

                default:
                    // Para otros modos, usar el comportamiento por defecto
                    shouldStartCountdown = (remainingCount <= foundZone.getAllowedPlayers() / 2);
            }

            if (shouldStartCountdown && !foundZone.isCountdownRunning()) {
                // Obtener el tiempo de cuenta regresiva desde la configuración
                int countdownTime = foundZone.getDeathBarrierCooldown();
                if (countdownTime <= 0) {
                    countdownTime = 10; // Valor predeterminado de 10 segundos
                }

                plugin.getLogger().info("[COUNTDOWN] Iniciando cuenta regresiva de " + countdownTime +
                        " segundos para room " + roomName);
                startBarrierCountdown(foundZone, countdownTime);
            }
        }
    }

    private String getRoomType(Zone zone) {
        // BUGFIX: Verificar si la zona es room de clanes o normal con validaciones
        if (zone == null || zone.getName() == null) {
            return null;
        }
        
        try {
            if (plugin.getClanDuelRooms() != null) {
                for (Map.Entry<String, ClanDuelRoom> entry : plugin.getClanDuelRooms().entrySet()) {
                    ClanDuelRoom room = entry.getValue();
                    if (room != null && room.getName() != null && room.getName().equals(zone.getName())) {
                        return RoomStatsManager.ROOM_TYPE_CLAN;
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Error determinando tipo de room: " + e.getMessage());
        }
        
        // Si no está en las rooms de clanes, es una room normal
        return RoomStatsManager.ROOM_TYPE_NORMAL;
    }

    /**
     * Método separado para iniciar la cuenta regresiva de la barrera.
     * Esto asegura consistencia en cómo se maneja el contador.
     */
    private void startBarrierCountdown(final Zone zone, int seconds) {
        // Marcar que hay una cuenta regresiva en progreso
        zone.setCountdownRunning(true);

        plugin.getLogger().info("[BARRIER_COUNTDOWN] Iniciando cuenta de " + seconds +
                " segundos para room " + zone.getName());

        new BukkitRunnable() {
            int counter = seconds;

            @Override
            public void run() {
                // Si no hay jugadores en la zona o la barrera ya no está activa, cancelar
                if (zone.getPlayersInZone().isEmpty() || !zone.isBarrierActive()) {
                    zone.setCountdownRunning(false);
                    plugin.getLogger().info("[BARRIER_COUNTDOWN] Cancelado para room " + zone.getName() +
                            " - Sin jugadores o barrera inactiva");
                    cancel();
                    return;
                }

                if (counter > 0) {
                    // Notificar cada 5 segundos o los últimos 5 segundos
                    if (counter <= 5 || counter % 5 == 0) {
                        // Notificar a todos los jugadores en la zona
                        for (UUID id : zone.getPlayersInZone()) {
                            Player p = plugin.getServer().getPlayer(id);
                            if (p != null && p.isOnline()) {
                                Map<String, String> ph = new HashMap<>();
                                ph.put("time", String.valueOf(counter));
                                ph.put("zone", zone.getName());
                                p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                        plugin.getMessage("deathBarrierCountdown", ph)));
                            }
                        }
                    }
                    counter--;
                } else {
                    // Tiempo terminado, romper la barrera
                    zone.removeBarrier();

                    // Notificar a todos los jugadores en la zona
                    for (UUID id : zone.getPlayersInZone()) {
                        Player p = plugin.getServer().getPlayer(id);
                        if (p != null && p.isOnline()) {
                            Map<String, String> ph = new HashMap<>();
                            p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                    plugin.getMessage("barrierRemoved", ph)));
                        }
                    }

                    plugin.getLogger().info("[BARRIER_COUNTDOWN] Barrera removida para room " + zone.getName());

                    // Marcar que la cuenta regresiva ha terminado
                    zone.setCountdownRunning(false);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 20L);
    }

    // Método auxiliar para encontrar la zona en una ubicación
    private Zone findZoneAtLocation(Location location) {
        for (Zone z : plugin.getZones().values()) {
            if (z.isInZone(location)) {
                return z;
            }
        }
        return null;
    }

    /**
     * BUGFIX CRÍTICO: Determina el equipo ganador basado en el tipo de room.
     * 
     * Para rooms 1v1 (traditional): Funciona como antes
     * Para rooms 2v2/4v4: Determina ganador por equipos reales, NO por orden de entrada
     *
     * @param zone   la zona en la que ocurrió la muerte.
     * @param victim el jugador que murió.
     * @param killer el jugador que realizó el kill.
     * @return 1 si gana el equipo 1, 2 si gana el equipo 2.
     */
    private int determineWinner(Zone zone, Player victim, Player killer) {
        try {
            String roomMode = plugin.getConfig().getString("zones." + zone.getName() + ".roomMode", "traditional");
            
            if (roomMode.equals("traditional")) {
                // LÓGICA ORIGINAL PARA 1v1: Funciona por posición
                Player[] playersArray = zone.getPlayers().toArray(new Player[0]);
                if (playersArray.length >= 2) {
                    if (playersArray[0].getUniqueId().equals(victim.getUniqueId())) {
                        return 2; // Si muere el jugador del equipo 1, gana el equipo 2
                    } else if (playersArray[1].getUniqueId().equals(victim.getUniqueId())) {
                        return 1; // Si muere el jugador del equipo 2, gana el equipo 1
                    } else {
                        // Si la víctima no es uno de los dos principales, se decide por el killer
                        if (playersArray[0].getUniqueId().equals(killer.getUniqueId())) {
                            return 1;
                        } else if (playersArray[1].getUniqueId().equals(killer.getUniqueId())) {
                            return 2;
                        }
                    }
                }
                return 2; // Fallback para 1v1
            } else {
                // NUEVA LÓGICA PARA 2v2/4v4: Determina ganador por equipos sobrevivientes
                return determineWinnerByTeam(zone);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Error determinando ganador en room " + zone.getName() + ": " + e.getMessage());
            return 2; // Fallback seguro
        }
    }

    /**
     * BUGFIX CRÍTICO: Determina el equipo ganador en rooms con equipos basado en quién queda vivo.
     * Solo debe llamarse cuando quede un solo equipo completo.
     */
    private int determineWinnerByTeam(Zone zone) {
        try {
            Map<Integer, Integer> teamCounts = zone.getTeamCounts();
            int team1Alive = teamCounts.getOrDefault(1, 0);
            int team2Alive = teamCounts.getOrDefault(2, 0);
            
            plugin.getLogger().info("Determinando ganador por equipos - Equipo 1: " + team1Alive + ", Equipo 2: " + team2Alive);
            
            // Si solo un equipo tiene jugadores vivos, ese es el ganador
            if (team1Alive > 0 && team2Alive == 0) {
                return 1; // Gana equipo 1
            } else if (team2Alive > 0 && team1Alive == 0) {
                return 2; // Gana equipo 2
            } else if (team1Alive > team2Alive) {
                return 1; // Equipo 1 tiene más sobrevivientes
            } else if (team2Alive > team1Alive) {
                return 2; // Equipo 2 tiene más sobrevivientes
            } else {
                // Empate o situación inesperada - decidir por el primer equipo que tenga jugadores
                if (team1Alive > 0) return 1;
                if (team2Alive > 0) return 2;
                return 1; // Fallback
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Error en determineWinnerByTeam: " + e.getMessage());
            return 1; // Fallback seguro
        }
    }

    /**
     * LEGACY: Verifica si solo queda un equipo con jugadores vivos.
     * NOTE: This logic is now handled by NormalTeamRoom.shouldStartCountdown()
     * Kept for compatibility during migration period.
     */
    private boolean checkIfOnlyOneTeamRemains(Zone zone, String roomMode) {
        try {
            Map<Integer, Integer> teamCounts = zone.getTeamCounts();
            int team1Alive = teamCounts.getOrDefault(1, 0);
            int team2Alive = teamCounts.getOrDefault(2, 0);
            
            // Solo debe iniciar countdown si:
            // 1. Un equipo está completamente eliminado (0 jugadores)
            // 2. Y el otro equipo tiene al menos 1 jugador
            boolean onlyOneTeamAlive = (team1Alive > 0 && team2Alive == 0) || (team2Alive > 0 && team1Alive == 0);
            
            if (onlyOneTeamAlive) {
                int winningTeam = (team1Alive > 0) ? 1 : 2;
                int aliveInWinningTeam = (team1Alive > 0) ? team1Alive : team2Alive;
                plugin.getLogger().info("COUNTDOWN INICIADO: Solo queda el Equipo " + winningTeam + 
                    " con " + aliveInWinningTeam + " jugador(es) en room " + zone.getName());
            }
            
            return onlyOneTeamAlive;
        } catch (Exception e) {
            plugin.getLogger().warning("Error verificando equipos sobrevivientes en room " + zone.getName() + ": " + e.getMessage());
            return false; // No iniciar countdown si hay error
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerDeathKeepInventory(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        UUID victimUUID = victim.getUniqueId();

        // Buscar la zona donde ocurrió la muerte
        Zone deathZone = null;
        for (Zone zone : plugin.getZones().values()) {
            if (zone.isInZone(victim.getLocation())) {
                deathZone = zone;
                break;
            }
        }

        // Si no estaba en ninguna zona o la zona no tiene keepInventory, no hacer nada
        if (deathZone == null || !deathZone.isKeepInventoryEnabled()) {
            return;
        }

        // Activar keep inventory para esta muerte específica
        event.setKeepInventory(true);
        event.getDrops().clear(); // No soltar items

        // También podríamos mantener la experiencia si es deseado
        event.setKeepLevel(true);
        event.setDroppedExp(0);

        // Notificar al jugador
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("room", deathZone.getName());
        victim.sendMessage(ChatColor.translateAlternateColorCodes('&',
                plugin.getMessage("keepInventoryActive", placeholders)));
    }
    
    /**
     * NEW: Maneja las muertes específicamente en team rooms
     */
    private void handleTeamRoomDeath(Player victim, Player killer, NormalTeamRoom teamRoom) {
        UUID victimUUID = victim.getUniqueId();
        String roomName = teamRoom.getName();
        
        plugin.debugLog("roomEvents", "Muerte en team room " + roomName + " - Víctima: " + victim.getName() + 
            (killer != null ? " - Killer: " + killer.getName() : ""));
        
        // CRITICAL: Remover al jugador muerto de la team room
        teamRoom.removePlayer(victimUUID);
        
        // Remover del mapa de jugadores también
        if (plugin.getPlayerZoneMap() != null) {
            plugin.getPlayerZoneMap().remove(victimUUID);
        }
        
        // Procesar estadísticas si hay killer
        if (killer != null && killer.getUniqueId() != null) {
            try {
                // Registrar kill para el killer
                plugin.getDatabaseManager().addKill(killer.getUniqueId());
                
                // Registrar estadísticas para team room
                String roomType = "team_" + teamRoom.getRoomMode().toString().toLowerCase();
                RoomStatsManager.recordWin(killer, roomName, roomType, victim);
                RoomStatsManager.recordLoss(victim, roomName, roomType, killer);
            } catch (Exception e) {
                plugin.getLogger().warning("Error procesando estadísticas de team room: " + e.getMessage());
            }
        }
        
        // Procesar apuestas
        try {
            BettingGUIListener bettingGUI = plugin.getBettingGUIListener();
            if (bettingGUI != null) {
                bettingGUI.processPlayerLeftRoom(roomName, victim.getName());
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Error procesando apuestas de team room: " + e.getMessage());
        }
        
        // Verificar si solo queda un equipo
        if (teamRoom.shouldStartCountdown() && !teamRoom.isCountdownRunning()) {
            plugin.debugLog("roomEvents", "Iniciando countdown en team room " + roomName + " - Solo queda un equipo");
            startTeamRoomCountdown(teamRoom);
        }
        
        // Log de estado actual
        plugin.debugLog("roomEvents", "Estado team room " + roomName + " después de muerte: " +
            teamRoom.getTotalPlayers() + " jugadores restantes");
    }
    
    /**
     * NEW: Inicia countdown específico para team rooms
     */
    private void startTeamRoomCountdown(NormalTeamRoom teamRoom) {
        teamRoom.setCountdownRunning(true);
        
        final int countdownTime = plugin.getTeamRoomDeathBarrierCooldown() > 0 ? 
                plugin.getTeamRoomDeathBarrierCooldown() : 10;
        
        plugin.debugLog("barriers", "Iniciando countdown de " + countdownTime + "s para team room " + teamRoom.getName());
        
        new BukkitRunnable() {
            int counter = countdownTime;
            
            @Override
            public void run() {
                // Verificar si debemos cancelar
                if (teamRoom.getTotalPlayers() == 0 || !teamRoom.isBarrierActive() || !teamRoom.shouldStartCountdown()) {
                    teamRoom.setCountdownRunning(false);
                    cancel();
                    return;
                }
                
                if (counter > 0) {
                    // Notificar countdown a todos los jugadores
                    for (UUID uuid : teamRoom.getAllPlayers()) {
                        Player player = Bukkit.getPlayer(uuid);
                        if (player != null && player.isOnline()) {
                            Map<String, String> placeholders = new HashMap<>();
                            placeholders.put("time", String.valueOf(counter));
                            
                            String message = plugin.getMessage("teamRoomCountdown", placeholders);
                            player.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
                        }
                    }
                    counter--;
                } else {
                    // Abrir la room
                    teamRoom.removeBarrier();
                    teamRoom.setCountdownRunning(false);
                    
                    // Determinar y notificar ganador
                    int winningTeam = determineWinningTeam(teamRoom);
                    notifyTeamRoomWinner(teamRoom, winningTeam);
                    
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 20L);
    }
    
    /**
     * NEW: Determina el equipo ganador en team room
     */
    private int determineWinningTeam(NormalTeamRoom teamRoom) {
        Map<Integer, Integer> teamCounts = teamRoom.getTeamCounts();
        int team1Count = teamCounts.getOrDefault(1, 0);
        int team2Count = teamCounts.getOrDefault(2, 0);
        
        if (team1Count > 0 && team2Count == 0) return 1;
        if (team2Count > 0 && team1Count == 0) return 2;
        
        // Si ambos equipos tienen jugadores o ninguno tiene, no hay ganador claro
        return team1Count >= team2Count ? 1 : 2;
    }
    
    /**
     * NEW: Notifica el ganador de team room
     */
    private void notifyTeamRoomWinner(NormalTeamRoom teamRoom, int winningTeam) {
        for (UUID uuid : teamRoom.getAllPlayers()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("room", teamRoom.getName());
                placeholders.put("team", "Equipo " + winningTeam);
                
                String message = plugin.getMessage("teamRoomWinner", placeholders);
                player.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
            }
        }
        
        plugin.debugLog("roomEvents", "Team room " + teamRoom.getName() + " ganada por Equipo " + winningTeam);
    }
}
