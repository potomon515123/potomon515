package mp.kenimon;

import java.util.*;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitRunnable;
import org.jetbrains.annotations.NotNull;

public class ZoneListener implements Listener {

    private ZonePlugin plugin;

    public ZoneListener(ZonePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerMove(@NotNull PlayerMoveEvent event) {
        // Si el jugador no se ha movido realmente, ignorar
        if (event.getFrom().getBlockX() == event.getTo().getBlockX() &&
                event.getFrom().getBlockY() == event.getTo().getBlockY() &&
                event.getFrom().getBlockZ() == event.getTo().getBlockZ())
            return;

        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        Location to = event.getTo();

        // Si el jugador ya estaba en una zona, verificar si sigue dentro
        Zone currentZone = plugin.getPlayerZoneMap().get(uuid);
        if (currentZone != null) {
            if (currentZone.isInZone(to)) {
                return;
            } else {
                // El jugador sale de la zona
                String playerName = player.getName();
                String roomName = currentZone.getName();

                // IMPORTANTE: Procesar apuestas ANTES de remover al jugador de la zona
                // Esto asegura que las apuestas se devuelven correctamente
                BettingGUIListener bettingGUI = plugin.getBettingGUIListener();
                if (bettingGUI != null) {
                    bettingGUI.processPlayerLeftRoom(roomName, playerName);
                }

                // Ahora sí, remover al jugador de la zona
                currentZone.removePlayer(uuid);
                plugin.getPlayerZoneMap().remove(uuid);

                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("room", currentZone.getName());
                player.sendMessage(ChatColor.translateAlternateColorCodes('&', plugin.getMessage("exitZone", placeholders)));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 1.0f);

                // Si la zona queda vacía, quita la barrera inmediatamente
                if (currentZone.getPlayersInZone().isEmpty() && currentZone.isBarrierActive()) {
                    currentZone.removeBarrier();
                } else if (currentZone.getPlayersInZone().size() == 1 && currentZone.isBarrierActive()) {
                    // Si queda un solo jugador, guardar quién se salió y verificar si hay que iniciar countdown
                    currentZone.setLastPlayerThatLeft(uuid);
                    checkSinglePlayerCountdown(currentZone);
                }
            }
        }

        // Verifica si el jugador entra en alguna zona
        for (Zone zone : plugin.getZones().values()) {
            if (zone.isInZone(to)) {
                // Verificar primero si la zona está en cooldown
                if (zone.isOnCooldown()) {
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("room", zone.getName());
                    player.sendMessage(ChatColor.translateAlternateColorCodes('&', plugin.getMessage("zoneCooldown", placeholders)));
                    event.setTo(event.getFrom());
                    return;
                }
                
                // BUGFIX: Si hay un countdown activo y entra otro jugador, cancelarlo y reactivar la room
                if (zone.isCountdownRunning() && zone.isBarrierActive()) {
                    zone.setCountdownRunning(false);
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("room", zone.getName());
                    
                    // NUEVO: Distinguir entre la misma persona vs otra persona
                    UUID lastPlayerThatLeft = zone.getLastPlayerThatLeft();
                    boolean isSamePlayer = (lastPlayerThatLeft != null && lastPlayerThatLeft.equals(uuid));
                    
                    // SOLO notificar a los jugadores que YA estaban en la room (no al que acaba de entrar)
                    for (UUID existingPlayerUUID : zone.getPlayersInZone()) {
                        Player existingPlayer = plugin.getServer().getPlayer(existingPlayerUUID);
                        if (existingPlayer != null && existingPlayer.isOnline()) {
                            if (!isSamePlayer) {
                                // Si es otra persona diferente, mostrar mensaje de cancelación
                                existingPlayer.sendMessage(ChatColor.translateAlternateColorCodes('&', 
                                    plugin.getMessage("countdownCanceled", placeholders)));
                            }
                            // Siempre mostrar mensaje de reactivación
                            existingPlayer.sendMessage(ChatColor.translateAlternateColorCodes('&', 
                                plugin.getMessage("roomReactivated", placeholders)));
                        }
                    }
                    
                    // Limpiar el tracking del último jugador
                    zone.clearLastPlayerThatLeft();
                }

                // Obtener el modo de la room desde la configuración
                String roomMode = plugin.getConfig().getString("zones." + zone.getName() + ".roomMode", "traditional");
                boolean isNormalRoom = roomMode.startsWith("normal_");

                // Si la zona ya tiene el máximo de jugadores, teletransporta al jugador extra
                if (zone.getPlayersInZone().size() >= zone.getAllowedPlayers() && !player.hasPermission("zoneplugin.staff")) {
                    handleRoomOverflow(player, zone, event);
                    return;
                }

                // Team room logic moved to NormalTeamRoom for 2v2/4v4 rooms

                // Si llegamos aquí, el jugador puede entrar a la zona
                if (zone.addPlayer(uuid)) {
                    plugin.getPlayerZoneMap().put(uuid, zone);
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("room", zone.getName());
                    
                    // BUGFIX: Usar mensaje correcto según si la room usa equipos o no
                    boolean useTeams = plugin.getConfig().getBoolean("zones." + zone.getName() + ".useTeams", false);
                    
                    // Teams logic for 2v2/4v4 moved to NormalTeamRoom
                    
                    if (useTeams) {
                        // Traditional room con equipos - usar mensaje normalRoomEnter con información del equipo
                        Integer playerTeam = zone.getPlayerTeam(uuid);
                        String teamName = (playerTeam != null) ? "Equipo " + playerTeam : "Sin equipo";
                        placeholders.put("team", teamName);
                        player.sendMessage(ChatColor.translateAlternateColorCodes('&', plugin.getMessage("normalRoomEnter", placeholders)));
                        
                        // Log para debug (traditional teams only)
                        plugin.getLogger().info("Jugador " + player.getName() + " entró a traditional room " + zone.getName() + 
                            " - Asignado a " + teamName + 
                            " [Total en room: " + zone.getPlayersInZone().size() + "/" + zone.getAllowedPlayers() + "]");
                    } else {
                        // Room tradicional - usar mensaje enterZone
                        player.sendMessage(ChatColor.translateAlternateColorCodes('&', plugin.getMessage("enterZone", placeholders)));
                    }
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, 1.0f);

                    // Verificar apuestas para jugadores que ya no están
                    handleBetVerification(zone, player);

                    // SOLUCIÓN: Lógica mejorada sin redefinir roomMode
                    int playerCount = zone.getPlayersInZone().size();

                    // Para salas 1v1, simplemente verificar si hay exactamente 2 jugadores
                    if (roomMode == null || roomMode.equals("traditional") || roomMode.isEmpty()) {
                        // Para salas tradicionales o sin modo específico, activar con 2 jugadores
                        if (playerCount == 2 && !zone.isBarrierActive()) {
                            zone.buildBarrier();
                            notifyPlayersBarrierActivated(zone);
                        }
                    }
                    // Para otros modos, mantener la lógica existente
                    else if (isRoomComplete(zone, roomMode) && !zone.isBarrierActive()) {
                        zone.buildBarrier();
                        notifyPlayersBarrierActivated(zone);
                    }
                }
                break;
            }
        }
    }

    /**
     * BUGFIX: Verifica si una room está completa basándose en su modo - Movido a clase utilitaria
     * @deprecated Use RoomUtils.isRoomComplete() instead
     */
    @Deprecated
    private boolean isRoomComplete(Zone zone, String roomMode) {
        return RoomUtils.isRoomComplete(zone, roomMode, plugin);
    }

    /**
     * Maneja el caso cuando un jugador intenta entrar a una room
     */
    private void handleRoomOverflow(Player player, Zone zone, PlayerMoveEvent event) {
        // SOLUCIÓN: Evitar enviar múltiples mensajes implementando un cooldown para este mensaje
        UUID uuid = player.getUniqueId();
        long currentTime = System.currentTimeMillis();
        Map<UUID, Long> messageTimers = plugin.getLastOverflowMessage();

        // Si ya se envió un mensaje recientemente (últimos 2 segundos), no enviar otro
        if (messageTimers.containsKey(uuid)) {
            long lastTime = messageTimers.get(uuid);
            if ((currentTime - lastTime) < 2000) { // 2 segundos de cooldown
                event.setTo(event.getFrom());
                return;
            }
        }

        // Registrar este mensaje
        messageTimers.put(uuid, currentTime);

        // Verificar si el jugador puede entrar a la sala según el modo de la room
        String roomMode = plugin.getConfig().getString("zones." + zone.getName() + ".roomMode", "traditional");
        int playersInZone = zone.getPlayersInZone().size();
        int maxPlayersAllowed;

        // Para salas tradicionales (2v2/4v4 logic moved to NormalTeamRoom)
        maxPlayersAllowed = zone.getAllowedPlayers();

        // SOLUCIÓN: Verificar explícitamente si hay espacio según el modo
        if (playersInZone < maxPlayersAllowed) {
            // La sala aún tiene espacio, permitir entrada
            // (El jugador será agregado en onPlayerMove())
            return;
        }

        // Si llegamos aquí, la sala está llena. Teleportar al jugador
        if (zone.getTeleportLocation() != null) {
            // Crear una nueva ubicación que preserve la dirección de la mirada
            Location tpLoc = zone.getTeleportLocation().clone();
            tpLoc.setPitch(player.getLocation().getPitch());
            tpLoc.setYaw(player.getLocation().getYaw());

            player.teleport(tpLoc);
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("room", zone.getName());
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', plugin.getMessage("zoneOverflow", placeholders)));
            event.setTo(tpLoc);
        } else {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("room", zone.getName());
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', plugin.getMessage("zoneFull", placeholders)));
            event.setTo(event.getFrom());
        }
    }

    /**
     * Notifica a los jugadores que la barrera ha sido activada
     */
    private void notifyPlayersBarrierActivated(Zone zone) {
        for (UUID playerId : zone.getPlayersInZone()) {
            Player p = plugin.getServer().getPlayer(playerId);
            if (p != null) {
                p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("barrierActivated")));
                p.playSound(p.getLocation(), Sound.BLOCK_STONE_PLACE, 1.0f, 1.0f);
            }
        }
    }

    /**
     * Verifica apuestas para jugadores que ya no están en la zona
     */
    private void handleBetVerification(Zone zone, Player player) {
        BettingGUIListener bettingGUI = plugin.getBettingGUIListener();
        if (bettingGUI != null) {
            String roomName = zone.getName();
            String panelKey = "Apuesta: " + roomName;
            Map<String, BettingBetsDB.BetData> allBets = bettingGUI.getBettingBetsDB().getAllBets(panelKey);

            if (allBets != null && !allBets.isEmpty()) {
                // Código existente para verificar apuestas...
            }
        }
    }

    /**
     * Verifica si un bloque está dentro del área de la barrera de una zona
     */
    private boolean isBlockInBarrierArea(Location blockLoc, Zone zone) {
        double[] barrierCoords = zone.getBarrierCoordinates();
        if (barrierCoords == null) return false;

        double minX = barrierCoords[0];
        double minY = barrierCoords[1];
        double minZ = barrierCoords[2];
        double maxX = barrierCoords[3];
        double maxY = barrierCoords[4];
        double maxZ = barrierCoords[5];

        double x = blockLoc.getX();
        double y = blockLoc.getY();
        double z = blockLoc.getZ();

        // Verificar si el bloque está en el perímetro del área de la barrera con un pequeño margen
        double margin = 0.1;

        // Verificar cada cara del perímetro
        // Cara X mínima o máxima
        boolean isOnXFace = (Math.abs(x - minX) < margin || Math.abs(x - maxX) < margin) &&
                (y >= minY - margin && y <= maxY + margin) &&
                (z >= minZ - margin && z <= maxZ + margin);

        // Cara Z mínima o máxima
        boolean isOnZFace = (Math.abs(z - minZ) < margin || Math.abs(z - maxZ) < margin) &&
                (x >= minX - margin && x <= maxX + margin) &&
                (y >= minY - margin && y <= maxY + margin);

        // Cara Y mínima o máxima
        boolean isOnYFace = (Math.abs(y - minY) < margin || Math.abs(y - maxY) < margin) &&
                (x >= minX - margin && x <= maxX + margin) &&
                (z >= minZ - margin && z <= maxZ + margin);

        return isOnXFace || isOnZFace || isOnYFace;
    }

    /**
     * Verifica si un jugador está tocando la barrera de una zona y lo teletransporta si es necesario.
     */
    private boolean isPlayerTouchingBarrier(Player player, Zone zone) {
        // NUEVO: Verificar si el anti-bug está habilitado
        if (!plugin.getConfig().getBoolean("barrierAntiGlitch.enabled", true)) {
            return false;
        }
        
        if (!zone.isBarrierActive()) return false;

        // Obtener la ubicación del jugador
        Location playerLoc = player.getLocation();
        Material barrierMaterial = zone.getBarrierMaterial();
        boolean isTouchingBarrier = false;

        // Verificar un área más grande alrededor del jugador
        // Usar un radio mayor para asegurar la detección
        for (double x = -0.6; x <= 0.6; x += 0.2) {
            for (double y = 0; y <= 2.0; y += 0.2) { // Desde los pies por encima de la cabeza
                for (double z = -0.6; z <= 0.6; z += 0.2) {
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

        // Si está tocando la barrera, teleportar inmediatamente
        if (isTouchingBarrier) {
            Location tpLoc = zone.getTeleportLocation();
            if (tpLoc != null) {
                // Teleportar al jugador con un pequeño delay para evitar problemas
                Bukkit.getScheduler().runTask(plugin, () -> {
                    player.teleport(tpLoc);
                    player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            "&eHas tocado la barrera y has sido teletransportado fuera de la room."));
                });

                return true;
            }
        }

        return isTouchingBarrier;
    }

    /**
     * Verifica si un jugador está tocando la barrera de una room de clanes.
     */
    private boolean isPlayerTouchingBarrier(Player player, ClanDuelRoom room) {
        // NUEVO: Verificar si el anti-bug está habilitado
        if (!plugin.getConfig().getBoolean("barrierAntiGlitch.enabled", true)) {
            return false;
        }
        
        if (!room.isBarrierActive()) return false;

        // Obtener la ubicación del jugador
        Location loc = player.getLocation();

        // Similar a la lógica para zonas normales
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    Location checkLoc = loc.clone().add(x, y, z);
                    if (checkLoc.getBlock().getType() == room.getBarrierMaterial()) {
                        return true;
                    }
                }
            }
        }

        return false;
    }

    private boolean isCommandBlocked(Player player) {
        Zone currentZone = plugin.getPlayerZoneMap().get(player.getUniqueId());
        if (currentZone == null) {
            // No está en una zona, no bloquear comandos
            return false;
        }

        boolean blockCommands = plugin.getConfig().getBoolean("blockCommandsInCombat", true);
        if (!blockCommands) {
            // La función está desactivada
            return false;
        }

        // Verificar si ha ocurrido combate en la zona y está la barrera activa
        if (currentZone.hasCombatOccurred() && currentZone.isBarrierActive()) {
            // Comprobar excepciones de comandos
            List<String> allowedCommands = plugin.getConfig().getStringList("allowedCommandsInCombat");
            // Esta verificación la implementaríamos en el evento de ejecución de comandos
            return true;
        }

        return false;
    }

    /**
     * Maneja cuando un jugador sale durante el combate
     */
    private void handlePlayerCombatLeave(Player player, Zone zone) {
        // Verificar si el combatlog está activado para esta zona
        boolean combatLogEnabled = zone.getProperties().isCombatLog();

        // Solo proceder si combatlog está activado y ha ocurrido combate con barrera activa
        if (combatLogEnabled && zone.hasCombatOccurred() && zone.isBarrierActive()) {
            // Verificar si hay otro jugador en la zona
            Set<UUID> remainingPlayers = new HashSet<>(zone.getPlayersInZone());
            remainingPlayers.remove(player.getUniqueId());

            if (remainingPlayers.size() >= 1) {
                // Transferir ítems al primer jugador restante
                UUID remainingPlayerUUID = remainingPlayers.iterator().next();
                Player remainingPlayer = plugin.getServer().getPlayer(remainingPlayerUUID);

                if (remainingPlayer != null && remainingPlayer.isOnline()) {
                    // Transferir inventario completo
                    for (ItemStack item : player.getInventory().getContents()) {
                        if (item != null && item.getType() != Material.AIR) {
                            Map<Integer, ItemStack> leftover = remainingPlayer.getInventory().addItem(item);
                            // Si no cabe todo en el inventario, tirarlo al suelo
                            for (ItemStack leftoverItem : leftover.values()) {
                                remainingPlayer.getWorld().dropItemNaturally(remainingPlayer.getLocation(), leftoverItem);
                            }
                        }
                    }

                    // Transferir armadura también
                    for (ItemStack item : player.getInventory().getArmorContents()) {
                        if (item != null && item.getType() != Material.AIR) {
                            Map<Integer, ItemStack> leftover = remainingPlayer.getInventory().addItem(item);
                            // Si no cabe todo en el inventario, tirarlo al suelo
                            for (ItemStack leftoverItem : leftover.values()) {
                                remainingPlayer.getWorld().dropItemNaturally(remainingPlayer.getLocation(), leftoverItem);
                            }
                        }
                    }

                    // Notificar a los jugadores
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("player", player.getName());
                    remainingPlayer.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            plugin.getMessage("receivedItemsFromCombatLeave", placeholders)));

                    placeholders.put("opponent", remainingPlayer.getName());
                    player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            plugin.getMessage("combatLogDefeat", placeholders)));
                }
            }
        }
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        UUID uuid = victim.getUniqueId();
        
        // BUGFIX: No procesar si el jugador está en una team room - NormalTeamRoomListener se encarga
        if (plugin.getNormalTeamRoomListener() != null && 
            plugin.getNormalTeamRoomListener().getPlayerRoom(uuid) != null) {
            return; // Dejar que NormalTeamRoomListener maneje este evento
        }
        
        Zone zone = plugin.getPlayerZoneMap().get(uuid);
        if (zone != null) {
            zone.removePlayer(uuid);
            plugin.getPlayerZoneMap().remove(uuid);
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("room", zone.getName());
            victim.sendMessage(ChatColor.translateAlternateColorCodes('&', plugin.getMessage("playerDeath", placeholders)));

            int remaining = zone.getPlayersInZone().size();
            if (remaining == 0) {
                // Si no queda nadie, remueve la barrera inmediatamente
                if (zone.isBarrierActive()) {
                    zone.removeBarrier();
                }
            } else {
                // Si queda 1 o 2 jugadores, inicia cooldown de 10 segundos para romper la barrera
                if (zone.isBarrierActive() && !zone.isCountdownRunning()) {
                    zone.setCountdownRunning(true);
                    int countdownSeconds = zone.getDeathBarrierCooldown();
                    new BukkitRunnable() {
                        int counter = countdownSeconds;

                        @Override
                        public void run() {
                            if (counter > 0) {
                                Map<String, String> ph = new HashMap<>();
                                ph.put("time", String.valueOf(counter));
                                // Se envía mensaje al jugador killer si existe, o a todos los jugadores restantes
                                Player killer = victim.getKiller();
                                if (killer != null && killer.isOnline()) {
                                    killer.sendMessage(ChatColor.translateAlternateColorCodes('&', plugin.getMessage("cooldownCountdown", ph)));
                                } else {
                                    for (UUID id : zone.getPlayersInZone()) {
                                        Player p = plugin.getServer().getPlayer(id);
                                        if (p != null && p.isOnline()) {
                                            p.sendMessage(ChatColor.translateAlternateColorCodes('&', plugin.getMessage("cooldownCountdown", ph)));
                                        }
                                    }
                                }
                                counter--;
                            } else {
                                zone.removeBarrier();
                                if (zone.getPlayersInZone().isEmpty()) {
                                    zone.setCombatOccurred(false); // Resetear indicador de combate
                                    if (zone.isBarrierActive()) {
                                        zone.removeBarrier();
                                    }
                                    // Si quedó vacío, se notifica a nadie en particular
                                } else {
                                    for (UUID id : zone.getPlayersInZone()) {
                                        Player p = plugin.getServer().getPlayer(id);
                                        if (p != null && p.isOnline()) {
                                            Map<String, String> barrierPlaceholders = new HashMap<>();
                                            p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                                    plugin.getMessage("barrierRemoved", barrierPlaceholders)));
                                        }
                                    }
                                }
                                zone.setCountdownRunning(false);
                                cancel();
                            }
                        }
                    }.runTaskTimer(plugin, 0L, 20L);
                }
            }
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        String playerName = player.getName();

        // BUGFIX: No procesar si el jugador está en una team room - NormalTeamRoomListener se encarga
        if (plugin.getNormalTeamRoomListener() != null && 
            plugin.getNormalTeamRoomListener().getPlayerRoom(uuid) != null) {
            return; // Dejar que NormalTeamRoomListener maneje este evento
        }

        // IMPORTANTE: Buscar en todas las zonas, no solo en la que está el jugador
        // Esto es para asegurarnos que si el jugador estaba en una apuesta, se devuelva correctamente
        BettingGUIListener bettingGUI = plugin.getBettingGUIListener();

        if (bettingGUI != null) {
            // Verificar todas las zonas para procesar apuestas
            for (Map.Entry<String, Zone> zoneEntry : plugin.getZones().entrySet()) {
                String roomName = zoneEntry.getKey();
                bettingGUI.processPlayerLeftRoom(roomName, playerName);
            }
        }

        // Ahora manejo normal de la zona actual
        Zone zone = plugin.getPlayerZoneMap().remove(uuid);
        if (zone != null) {
            // Manejar combate si es necesario
            handlePlayerCombatLeave(player, zone);

            zone.removePlayer(uuid);
            String roomName = zone.getName();

            // Si la zona queda vacía, resetear todos los estados
            if (zone.getPlayersInZone().isEmpty()) {
                // Resetear estados relacionados con el contador
                zone.setCountdownRunning(false);
                zone.setDeathOccurred(false);

                // Si la barrera está activa, quitarla
                if (zone.isBarrierActive()) {
                    zone.removeBarrier();
                    plugin.clearBarrierCacheForPlayer(uuid);
                }
            }
            // Si queda exactamente un jugador y la barrera está activa
            else if (zone.getPlayersInZone().size() == 1 && zone.isBarrierActive()) {
                UUID remainingPlayerUUID = zone.getPlayersInZone().iterator().next();

                // Iniciar countdown para romper barrera, independientemente de si hubo muerte
                // Esto garantiza que si un jugador abandona, siempre se inicie el contador
                if (!zone.isCountdownRunning()) {
                    checkSinglePlayerCountdown(zone);
                }
            }
        }
    }

    // Mover este método fuera, como un método separado de la clase
    private void checkSinglePlayerCountdown(Zone zone) {
        // BUGFIX: Verificar que haya exactamente un jugador, la barrera esté activa - SIN importar si hubo combate
        if (zone.getPlayersInZone().size() == 1 && zone.isBarrierActive() && !zone.isCountdownRunning()) {
            zone.setCountdownRunning(true);

            UUID remainingPlayerUUID = zone.getPlayersInZone().iterator().next();
            final Player remainingPlayer = plugin.getServer().getPlayer(remainingPlayerUUID);

            if (remainingPlayer != null && remainingPlayer.isOnline()) {
                // BUGFIX: Usar cooldownTime en lugar de deathBarrierCooldown para cuando alguien se sale
                final int countdownTime = plugin.getConfig().getInt("cooldownTime", 5);
                
                plugin.getLogger().info("Iniciando cuenta regresiva de " + countdownTime + " segundos para " + remainingPlayer.getName() + " en " + zone.getName());

                new BukkitRunnable() {
                    int counter = countdownTime;  // Usar tiempo de configuración

                    @Override
                    public void run() {
                        // Si el jugador ya no está en la zona o se desconectó, cancelar countdown
                        if (!zone.getPlayersInZone().contains(remainingPlayerUUID) ||
                                !remainingPlayer.isOnline() ||
                                zone.getPlayersInZone().size() != 1) {
                            zone.setCountdownRunning(false);
                            cancel();
                            return;
                        }

                        if (counter > 0) {
                            // Mensaje directo sin placeholders para depuración
                            Map<String, String> placeholders = new HashMap<>();
                            placeholders.put("time", String.valueOf(counter));
                            // AQUÍ ESTÁ EL ERROR: Usar remainingPlayer en lugar de this.player
                            remainingPlayer.sendMessage(ChatColor.translateAlternateColorCodes('&', plugin.getMessage("deathBarrierCountdown", placeholders)));
                            counter--;
                        } else {
                            zone.removeBarrier();
                            // AQUÍ TAMBIÉN: Usar remainingPlayer
                            remainingPlayer.sendMessage(ChatColor.translateAlternateColorCodes('&', plugin.getMessage("barrierRemoved", null)));
                            zone.setCountdownRunning(false);
                            cancel();
                        }
                    }
                }.runTaskTimer(plugin, 0L, 20L);
            } else {
                // Si el jugador no está online, simplemente desactivar el countdown
                zone.setCountdownRunning(false);
            }
        }
    }

    /**
     * Procesa las apuestas cuando un jugador abandona la room
     */
    private void processPlayerLeftBets(Zone zone, String playerName) {
        String roomName = zone.getName();
        BettingGUIListener bettingGUI = plugin.getBettingGUIListener();

        if (bettingGUI != null) {
            String panelKey = "Apuesta: " + roomName;
            Map<String, BettingBetsDB.BetData> allBets = bettingGUI.getBettingBetsDB().getAllBets(panelKey);

            if (allBets != null && !allBets.isEmpty()) {
                List<String> bettersToRefund = new ArrayList<>();

                // Buscar apuestas para este jugador específico
                for (Map.Entry<String, BettingBetsDB.BetData> entry : allBets.entrySet()) {
                    String betterUUID = entry.getKey();
                    BettingBetsDB.BetData betData = entry.getValue();

                    // Si la apuesta es para el jugador que se fue
                    if (betData.targetPlayerName != null && betData.targetPlayerName.equalsIgnoreCase(playerName)) {
                        bettersToRefund.add(betterUUID);

                        // Devolver la apuesta
                        try {
                            UUID betterUUIDObj = UUID.fromString(betterUUID);
                            Player better = Bukkit.getPlayer(betterUUIDObj);

                            if (better != null && better.isOnline()) {
                                // Devolver ítem sin lore
                                ItemStack itemToReturn = betData.item.clone();
                                if (itemToReturn.hasItemMeta()) {
                                    ItemMeta meta = itemToReturn.getItemMeta();
                                    meta.setLore(null);
                                    itemToReturn.setItemMeta(meta);
                                }

                                // Añadir ítem al inventario y notificar
                                better.getInventory().addItem(itemToReturn);
                                Map<String, String> placeholders = new HashMap<>();
                                placeholders.put("player", playerName);
                                better.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                        plugin.getMessage("betPlayerLeft", placeholders)));
                                better.playSound(better.getLocation(), Sound.ENTITY_ITEM_PICKUP, 1.0f, 1.0f);
                            }
                        } catch (Exception e) {
                            plugin.getLogger().warning("Error devolviendo apuesta: " + e.getMessage());
                        }
                    }
                }

                // Eliminar apuestas devueltas
                for (String betterUUID : bettersToRefund) {
                    bettingGUI.getBettingBetsDB().removeBet(panelKey, betterUUID);
                }

                // Notificar si se devolvieron apuestas
                if (!bettersToRefund.isEmpty()) {
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("player", playerName);
                    placeholders.put("room", roomName);
                    String broadcastMsg = ChatColor.translateAlternateColorCodes('&',
                            plugin.getMessage("bettingPlayerLeftBroadcast", placeholders));
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        p.sendMessage(broadcastMsg);
                    }
                }
            }
        }
    }

    @EventHandler
    public void onPlayerKick(PlayerKickEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        Zone zone = plugin.getPlayerZoneMap().remove(uuid);
        if (zone != null) {
            zone.removePlayer(uuid);

            // Si la zona queda vacía o con un solo jugador, devolver las apuestas
            if (zone.getPlayersInZone().isEmpty() || zone.getPlayersInZone().size() == 1) {
                BettingManager bettingManager = new BettingManager(plugin);
                bettingManager.returnAllBets(zone.getName(),
                        zone.getPlayersInZone().isEmpty()
                                ? "La sala quedó vacía porque los jugadores se fueron."
                                : "La sala quedó con un solo jugador.");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerInteract(PlayerInteractEvent event) {
        // NUEVO: Verificar si el anti-bug está habilitado
        if (!plugin.getConfig().getBoolean("barrierAntiGlitch.enabled", true)) {
            return;
        }
        
        Player player = event.getPlayer();
        Block block = event.getClickedBlock();

        if (block != null) {
            // Para cada zona con barrera activa
            for (Zone zone : plugin.getZones().values()) {
                if (!zone.isBarrierActive()) continue;

                // Verificar si el bloque es parte de la barrera de esta zona
                if (block.getType() == zone.getBarrierMaterial()) {
                    double[] barrierCoords = zone.getBarrierCoordinates();
                    if (barrierCoords != null) {
                        Location blockLoc = block.getLocation();

                        // Verificar si el bloque está en la región de la barrera
                        boolean isBarrierBlock = isBlockInBarrierPerimeter(blockLoc,
                                barrierCoords[0], barrierCoords[1], barrierCoords[2],
                                barrierCoords[3], barrierCoords[4], barrierCoords[5]);

                        if (isBarrierBlock) {
                            // Es un bloque de barrera, cancelar la interacción
                            event.setCancelled(true);

                            // Si el jugador no es miembro de esta zona, teletransportar
                            if (!zone.getPlayersInZone().contains(player.getUniqueId())) {
                                teleportPlayerFromBarrier(player, zone);
                            }

                            // Ya encontramos el bloque, no necesitamos verificar más zonas
                            return;
                        }
                    }
                }
            }
        }
    }

    /**
     * Verifica si un bloque está en el perímetro de la barrera
     */
    private boolean isBlockInBarrierPerimeter(Location blockLoc,
                                              double minX, double minY, double minZ,
                                              double maxX, double maxY, double maxZ) {
        int x = blockLoc.getBlockX();
        int y = blockLoc.getBlockY();
        int z = blockLoc.getBlockZ();

        // Comparar con enteros en lugar de doubles para evitar problemas de precisión
        int iMinX = (int) Math.floor(minX);
        int iMinY = (int) Math.floor(minY);
        int iMinZ = (int) Math.floor(minZ);
        int iMaxX = (int) Math.ceil(maxX);
        int iMaxY = (int) Math.ceil(maxY);
        int iMaxZ = (int) Math.ceil(maxZ);

        // Está en el perímetro si está en una de las caras exteriores
        return (x == iMinX || x == iMaxX || y == iMinY || y == iMaxY || z == iMinZ || z == iMaxZ) &&
                x >= iMinX && x <= iMaxX && y >= iMinY && y <= iMaxY && z >= iMinZ && z <= iMaxZ;
    }

    /**
     * Teletransporta a un jugador desde la barrera
     */
    private void teleportPlayerFromBarrier(Player player, Zone zone) {
        // NUEVO: Verificar si el anti-bug está habilitado
        if (!plugin.getConfig().getBoolean("barrierAntiGlitch.enabled", true)) {
            return;
        }
        
        UUID playerUUID = player.getUniqueId();

        // Verificar cooldown para evitar teleports múltiples
        long currentTime = System.currentTimeMillis();
        Long lastTp = plugin.getLastTeleportTime().get(playerUUID);
        if (lastTp != null && (currentTime - lastTp) < 3000) { // 3 segundos de cooldown
            return;
        }

        Location tpLoc = zone.getTeleportLocation();
        if (tpLoc != null) {
            // Registrar este teleport
            plugin.getLastTeleportTime().put(playerUUID, currentTime);

            // Teleportar preservando dirección
            Location newLoc = tpLoc.clone();
            newLoc.setPitch(player.getLocation().getPitch());
            newLoc.setYaw(player.getLocation().getYaw());
            player.teleport(newLoc);

            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("room", zone.getName());
            player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                    plugin.getMessage("touchingBarrierTeleport", placeholders)));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBlockPlace(org.bukkit.event.block.BlockPlaceEvent event) {
        Player player = event.getPlayer();
        Block block = event.getBlockPlaced();

        // Verificar todas las zonas
        for (Zone zone : plugin.getZones().values()) {
            if (zone.isInZone(block.getLocation())) {
                if (zone.getProperties().isPreventBlockPlacement()) {
                    event.setCancelled(true);
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("room", zone.getName());
                    player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            plugin.getMessage("cannotPlaceBlocksInRoom", placeholders)));
                    return;
                }
            }
        }

        // Verificar rooms de clanes
        for (ClanDuelRoom room : plugin.getClanDuelRooms().values()) {
            if (room.isInRoom(block.getLocation())) {
                if (room.getProperties().isPreventBlockPlacement()) {
                    event.setCancelled(true);
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("room", room.getName());
                    player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            plugin.getMessage("cannotPlaceBlocksInRoom", placeholders)));
                    return;
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onEntityDamage(org.bukkit.event.entity.EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player) || !(event.getDamager() instanceof Player)) {
            return;
        }

        Player victim = (Player) event.getEntity();
        Player attacker = (Player) event.getDamager();

        // Verificar si están en la misma zona
        Zone victimZone = plugin.getPlayerZoneMap().get(victim.getUniqueId());
        Zone attackerZone = plugin.getPlayerZoneMap().get(attacker.getUniqueId());

        if (victimZone != null && victimZone == attackerZone) {
            // Están en la misma zona, verificar si está completa
            String roomName = victimZone.getName();
            String roomMode = plugin.getConfig().getString("zones." + roomName + ".roomMode", "traditional");

            // Si la zona no está completa según el modo, cancelar daño
            if (!isRoomComplete(victimZone, roomMode) && !victimZone.isBarrierActive()) {
                event.setCancelled(true);
                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("current", String.valueOf(victimZone.getPlayersInZone().size()));
                int required;

                // 2v2/4v4 logic moved to NormalTeamRoom
                required = 2; // Tradicional 1v1

                placeholders.put("required", String.valueOf(required));
                attacker.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("pvpBlockedUntilFull", placeholders)));
                return;
            }
        }
    }
}
