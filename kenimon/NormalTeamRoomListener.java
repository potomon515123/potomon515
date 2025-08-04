package mp.kenimon;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.*;

/**
 * Listener especializado para manejar eventos en rooms normales con equipos (2v2/4v4)
 * Separado de ZoneListener para mejor organización
 */
public class NormalTeamRoomListener implements Listener {
    
    private final ZonePlugin plugin;
    private final Map<String, NormalTeamRoom> teamRooms;
    private final Map<UUID, NormalTeamRoom> playerRoomMap = new HashMap<>();
    
    public NormalTeamRoomListener(ZonePlugin plugin, Map<String, NormalTeamRoom> teamRooms) {
        this.plugin = plugin;
        this.teamRooms = teamRooms;
    }
    
    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        if (event.getFrom().getBlockX() == event.getTo().getBlockX() &&
            event.getFrom().getBlockY() == event.getTo().getBlockY() &&
            event.getFrom().getBlockZ() == event.getTo().getBlockZ()) {
            return; // No se movió realmente
        }
        
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        Location to = event.getTo();
        
        // Verificar si el jugador sale de su room actual
        NormalTeamRoom currentRoom = playerRoomMap.get(uuid);
        if (currentRoom != null) {
            if (currentRoom.isInRoom(to)) {
                return; // Sigue en la misma room
            } else {
                // Sale de la room
                handlePlayerLeaveRoom(player, currentRoom);
            }
        }
        
        // Verificar si entra a alguna room
        for (Map.Entry<String, NormalTeamRoom> entry : teamRooms.entrySet()) {
            NormalTeamRoom room = entry.getValue();
            if (room.isInRoom(to)) {
                handlePlayerEnterRoom(player, room, event);
                break;
            }
        }
    }
    
    /**
     * Maneja cuando un jugador entra a una room de equipos
     */
    private void handlePlayerEnterRoom(Player player, NormalTeamRoom room, PlayerMoveEvent event) {
        UUID uuid = player.getUniqueId();
        
        // Verificar si hay espacio
        if (room.getTotalPlayers() >= room.getMaxTotalPlayers()) {
            handleRoomOverflow(player, room, event);
            return;
        }
        
        // Intentar añadir al jugador
        if (room.addPlayer(uuid)) {
            playerRoomMap.put(uuid, room);
            
            // Mensaje de entrada
            int playerTeam = room.getPlayerTeam(uuid);
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("room", room.getName());
            placeholders.put("team", "Equipo " + playerTeam);
            
                    String message = plugin.getMessage("normalRoomEnter", placeholders);
        player.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
        
        // SONIDO: Reproducir sonido de entrada
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, 1.0f);
            
            // Debug log usando nuevo sistema
            plugin.debugLog("teamAssignment", "Jugador " + player.getName() + " entró a room " + room.getName() + 
                " (" + room.getRoomMode() + ") - Equipo " + playerTeam + 
                " [Total: " + room.getTotalPlayers() + "/" + room.getMaxTotalPlayers() + "]");
            
            // Verificar si la room está lista para combate, ha pasado el cooldown Y los ganadores anteriores se fueron
            if (room.isReadyForBattle() && !room.isBarrierActive() && room.isCombatCooldownExpired() && room.canStartNewCombat()) {
                plugin.debugLog("barriers", "Activando barrera en room " + room.getName() + " - Room completa y ganadores anteriores se fueron");
                room.buildBarrier();
                notifyRoomReady(room);
            } else if (room.isReadyForBattle() && !room.isBarrierActive()) {
                // Debug más específico sobre por qué no se activa
                if (!room.isCombatCooldownExpired()) {
                    plugin.debugLog("barriers", "Room " + room.getName() + " lista pero en cooldown post-combate");
                } else if (!room.canStartNewCombat()) {
                    plugin.debugLog("barriers", "Room " + room.getName() + " lista pero ganadores anteriores siguen presentes. " +
                        room.getLastCombatDebugInfo());
                }
            }
        }
    }
    
    /**
     * Maneja cuando un jugador sale de una room
     */
    private void handlePlayerLeaveRoom(Player player, NormalTeamRoom room) {
        UUID uuid = player.getUniqueId();
        String roomName = room.getName();
        
        // Procesar apuestas antes de remover
        BettingGUIListener bettingGUI = plugin.getBettingGUIListener();
        if (bettingGUI != null) {
            bettingGUI.processPlayerLeftRoom(roomName, player.getName());
        }
        
        // Remover de la room
        room.removePlayer(uuid);
        playerRoomMap.remove(uuid);
        
        // Mensaje de salida
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("room", roomName);
        
        String message = plugin.getMessage("normalRoomExit", placeholders);
        player.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
        
        // SONIDO: Reproducir sonido de salida
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 1.0f);
        
        // Verificar si queda solo un equipo
        if (room.isBarrierActive() && room.onlyOneTeamRemains()) {
            if (!room.isCountdownRunning()) {
                startEndGameCountdown(room);
            }
        } else if (room.getTotalPlayers() == 0 && room.isBarrierActive()) {
            // Si la room queda vacía, remover barrera inmediatamente
            room.removeBarrier();
        }
    }
    
    /**
     * Maneja overflow cuando la room está llena
     */
    private void handleRoomOverflow(Player player, NormalTeamRoom room, PlayerMoveEvent event) {
        if (room.getTeleportLocation() != null) {
            Location tpLoc = room.getTeleportLocation().clone();
            tpLoc.setPitch(player.getLocation().getPitch());
            tpLoc.setYaw(player.getLocation().getYaw());
            
            player.teleport(tpLoc);
            
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("room", room.getName());
            
            String message = plugin.getMessage("normalRoomFull", placeholders);
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
            
            event.setTo(tpLoc);
        } else {
            event.setTo(event.getFrom());
        }
    }
    
    /**
     * Notifica que la room está lista para combate
     */
    private void notifyRoomReady(NormalTeamRoom room) {
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("room", room.getName());
        
        String message = plugin.getMessage("normalRoomReady", placeholders);
        
        for (UUID uuid : room.getAllPlayers()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                player.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
            }
        }
        
        plugin.getLogger().info("Room " + room.getName() + " (" + room.getRoomMode() + ") está lista para combate");
    }
    
    /**
     * Inicia countdown para terminar el juego cuando solo queda un equipo
     */
    private void startEndGameCountdown(NormalTeamRoom room) {
        room.setCountdownRunning(true);
        
        int countdownTime = 10; // 10 segundos por defecto
        
        plugin.getLogger().info("Iniciando countdown de fin de juego para room " + room.getName());
        
        new BukkitRunnable() {
            int counter = countdownTime;
            
            @Override
            public void run() {
                if (room.getTotalPlayers() == 0 || !room.isBarrierActive() || !room.onlyOneTeamRemains()) {
                    room.setCountdownRunning(false);
                    cancel();
                    return;
                }
                
                if (counter > 0) {
                    // Notificar countdown
                    for (UUID uuid : room.getAllPlayers()) {
                        Player player = Bukkit.getPlayer(uuid);
                        if (player != null && player.isOnline()) {
                            Map<String, String> placeholders = new HashMap<>();
                            placeholders.put("time", String.valueOf(counter));
                            
                            String message = plugin.getMessage("deathBarrierCountdown", placeholders);
                            player.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
                        }
                    }
                    counter--;
                } else {
                    // Terminar el juego
                    room.removeBarrier();
                    
                    // Determinar equipo ganador
                    int winnerTeam = room.determineWinner();
                    
                    // NUEVO: Marcar al equipo ganador para evitar reactivación inmediata
                    if (winnerTeam > 0) {
                        room.markTeamAsWinners(winnerTeam);
                    }
                    
                    // Notificar ganador
                    for (UUID uuid : room.getAllPlayers()) {
                        Player player = Bukkit.getPlayer(uuid);
                        if (player != null && player.isOnline()) {
                            Map<String, String> placeholders = new HashMap<>();
                            placeholders.put("team", "Equipo " + winnerTeam);
                            
                            String message = plugin.getMessage("teamWon", placeholders);
                            player.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
                        }
                    }
                    
                    room.setCountdownRunning(false);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 20L);
    }
    
    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        UUID uuid = victim.getUniqueId();
        
        NormalTeamRoom room = playerRoomMap.get(uuid);
        if (room == null) return;
        
        // Remover al jugador muerto
        room.removePlayer(uuid);
        playerRoomMap.remove(uuid);
        
        // Mensaje de muerte
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("room", room.getName());
        
        String message = plugin.getMessage("playerDeath", placeholders);
        victim.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
        
        // Verificar si solo queda un equipo
        if (room.isBarrierActive() && room.onlyOneTeamRemains() && !room.isCountdownRunning()) {
            startEndGameCountdown(room);
        } else if (room.getTotalPlayers() == 0 && room.isBarrierActive()) {
            room.removeBarrier();
        }
        
        // Registrar estadísticas si hay killer
        Player killer = victim.getKiller();
        if (killer != null) {
            // Registrar kill/death en estadísticas
            try {
                RoomStatsManager.recordKill(killer, RoomStatsManager.ROOM_TYPE_NORMAL);
                RoomStatsManager.recordDeath(victim, RoomStatsManager.ROOM_TYPE_NORMAL);
            } catch (Exception e) {
                plugin.getLogger().warning("Error registrando estadísticas: " + e.getMessage());
            }
        }
    }
    
    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        
        NormalTeamRoom room = playerRoomMap.remove(uuid);
        if (room != null) {
            handlePlayerLeaveRoom(player, room);
        }
    }
    
    /**
     * Obtiene la room donde está un jugador
     */
    public NormalTeamRoom getPlayerRoom(UUID uuid) {
        return playerRoomMap.get(uuid);
    }
    
    /**
     * Añadir una room al sistema
     */
    public void addRoom(String name, NormalTeamRoom room) {
        teamRooms.put(name, room);
    }
    
    /**
     * Remover una room del sistema
     */
    public void removeRoom(String name) {
        teamRooms.remove(name);
    }
    
    /**
     * Obtener todas las rooms
     */
    public Map<String, NormalTeamRoom> getAllRooms() {
        return new HashMap<>(teamRooms);
    }
    
    /**
     * Maneja el PvP en team rooms para evitar friendly fire y PvP antes de que esté completa
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player) || !(event.getDamager() instanceof Player)) {
            return;
        }
        
        Player victim = (Player) event.getEntity();
        Player attacker = (Player) event.getDamager();
        
        UUID victimUUID = victim.getUniqueId();
        UUID attackerUUID = attacker.getUniqueId();
        
        // Verificar si están en alguna team room
        NormalTeamRoom victimRoom = playerRoomMap.get(victimUUID);
        NormalTeamRoom attackerRoom = playerRoomMap.get(attackerUUID);
        
        // Si no están en la misma room, permitir daño
        if (victimRoom == null || attackerRoom == null || !victimRoom.equals(attackerRoom)) {
            return;
        }
        
        NormalTeamRoom room = victimRoom;
        
        // 1. Bloquear PvP si la room no está completa Y el combate no ha iniciado
        // BUGFIX: Una vez que la barrera está activa (combate iniciado), permitir PvP sin importar muertes
        if (!room.isReadyForBattle() && !room.isBarrierActive()) {
            event.setCancelled(true);
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("current", String.valueOf(room.getTotalPlayers()));
            placeholders.put("required", String.valueOf(room.getMaxTotalPlayers()));
            
            String message = plugin.getMessage("pvpBlockedUntilFull", placeholders);
            attacker.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
            return;
        }
        
        // 2. Bloquear friendly fire (mismo equipo) - Solo si está deshabilitado en config
        if (!plugin.isTeamRoomFriendlyFireEnabled()) {
            int victimTeam = room.getPlayerTeam(victimUUID);
            int attackerTeam = room.getPlayerTeam(attackerUUID);
            
            if (victimTeam == attackerTeam && victimTeam > 0) {
                event.setCancelled(true);
                
                plugin.debugLog("pvp", "Friendly fire bloqueado: " + attacker.getName() + " vs " + victim.getName() + " (Equipo " + attackerTeam + ")");
                
                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("teammate", victim.getName());
                placeholders.put("team", "Equipo " + attackerTeam);
                
                // BUGFIX: Siempre usar el mensaje configurado del messages.yml
                String message = plugin.getMessage("friendlyFireBlocked", placeholders);
                attacker.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
            }
        }
    }
}