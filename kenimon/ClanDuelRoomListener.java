package mp.kenimon;

import java.util.*;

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
import org.bukkit.scheduler.BukkitRunnable;

public class ClanDuelRoomListener implements Listener {

    private final ClanDuelRoom duelRoom;
    private final ZonePlugin plugin;
    // Set para evitar mensajes repetidos de ingreso
    private final Set<UUID> playersEntered = new HashSet<>();

    public ClanDuelRoomListener(ZonePlugin plugin, ClanDuelRoom duelRoom) {
        this.plugin = plugin;
        this.duelRoom = duelRoom;
    }

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        if (event.getFrom().getBlockX() == event.getTo().getBlockX() &&
                event.getFrom().getBlockY() == event.getTo().getBlockY() &&
                event.getFrom().getBlockZ() == event.getTo().getBlockZ())
            return;

        Player player = event.getPlayer();
        Location to = event.getTo();
        UUID uuid = player.getUniqueId();

        // Si el jugador está dentro de la room
        if (duelRoom.isInRoom(to)) {
            // Si el jugador NO estaba previamente registrado
            if (!playersEntered.contains(uuid)) {
                // Si la room ya está llena, teletransporta al jugador extra
                if (duelRoom.isFull() && !player.hasPermission("zoneplugin.staff")) {
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("room", duelRoom.getName());
                    player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            plugin.getMessage("clanRoomOverflow", placeholders)));
                    Location tpLoc = duelRoom.getTeleportLocation();
                    if (tpLoc != null) {
                        player.teleport(tpLoc);
                    }
                    event.setTo(event.getFrom());
                    return;
                }

                // Si es una room de clanes, verificar clan
                if (duelRoom.isRequireClans()) {
                    String clan = ClanDuelRoom.getClan(player, plugin);
                    if (clan == null || clan.isEmpty()) {
                        Map<String, String> placeholders = new HashMap<>();
                        placeholders.put("room", duelRoom.getName());
                        player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                plugin.getMessage("clanRoomNoClan", placeholders)));
                        event.setTo(event.getFrom());
                        return;
                    }

                    // Verificar si este clan puede entrar (máximo 2 clanes)
                    boolean added = duelRoom.addPlayer(uuid, clan);
                    if (!added) {
                        Map<String, String> placeholders = new HashMap<>();
                        placeholders.put("room", duelRoom.getName());
                        player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                plugin.getMessage("clanRoomOverflow", placeholders)));
                        Location tpLoc = duelRoom.getTeleportLocation();
                        if (tpLoc != null) {
                            player.teleport(tpLoc);
                        }
                        event.setTo(event.getFrom());
                    } else {
                        playersEntered.add(uuid);
                        Map<String, String> placeholders = new HashMap<>();
                        placeholders.put("room", duelRoom.getName());
                        player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                plugin.getMessage("clanRoomEnter", placeholders)));
                        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, 1.0f);

                        // SOLUCIÓN: Verificar explícitamente si la room está lista para la barrera
                        plugin.getLogger().info("Verificando readyForBarrier() para la room: " + duelRoom.getName() +
                                " - Clanes: " + duelRoom.getClans().size() +
                                " - Jugadores: " + duelRoom.getTotalPlayers() +
                                " - MaxPlayersPerClan: " + duelRoom.getMaxPlayersPerClan());

                        boolean isReady = duelRoom.readyForBarrier();
                        plugin.getLogger().info("readyForBarrier resultado: " + isReady);

                        if (isReady && !duelRoom.isBarrierActive()) {
                            plugin.getLogger().info("Activando barrera para room de clanes: " + duelRoom.getName());
                            duelRoom.buildBarrier();
                            // Notificar a todos los jugadores
                            for (UUID playerId : duelRoom.getAllPlayers()) {
                                Player p = plugin.getServer().getPlayer(playerId);
                                if (p != null && p.isOnline()) {
                                    Map<String, String> roomPlaceholders = new HashMap<>();
                                    roomPlaceholders.put("requiredPlayers", String.valueOf(duelRoom.getMaxTotalPlayers()));
                                    roomPlaceholders.put("playersPerClan", String.valueOf(duelRoom.getMaxPlayersPerClan()));
                                    p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                            plugin.getMessage("clanRoomReady", roomPlaceholders)));
                                }
                            }
                        }
                    }
                } else {
                    // Room normal - cualquier jugador puede entrar
                    boolean added = duelRoom.addPlayer(uuid, null);
                    if (added) {
                        playersEntered.add(uuid);
                        Map<String, String> placeholders = new HashMap<>();
                        placeholders.put("room", duelRoom.getName());
                        placeholders.put("team", ""); // No hay equipos específicos
                        player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                plugin.getMessage("normalRoomEnter", placeholders)));
                        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, 1.0f);

                        // BUGFIX: Verificar si la room está completa según su tipo
                        if (duelRoom.isRequireClans()) {
                            // Para rooms de clanes: usar readyForBarrier (verifica 2 clanes con jugadores correctos)
                            if (duelRoom.readyForBarrier() && !duelRoom.isBarrierActive()) {
                                duelRoom.buildBarrier();
                                notifyRoomComplete(duelRoom);
                            }
                        } else {
                            // Para rooms normales: verificar total de jugadores
                            if (duelRoom.getTotalPlayers() >= duelRoom.getMaxTotalPlayers()) {
                                duelRoom.buildBarrier();
                                notifyRoomComplete(duelRoom);
                            }
                        }
                    } else {
                        Map<String, String> placeholders = new HashMap<>();
                        placeholders.put("room", duelRoom.getName());
                        player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                plugin.getMessage("normalRoomFull", placeholders)));
                        event.setTo(event.getFrom());
                    }
                }
            }
        } else if (playersEntered.contains(uuid)) {
            // SOLUCIÓN: El jugador estaba dentro pero ahora sale
            playersEntered.remove(uuid);

            // Determinar el clan del jugador (si aplica)
            String clan = null;
            if (duelRoom.isRequireClans()) {
                clan = ClanDuelRoom.getClan(player, plugin);
            }

            // Remover al jugador
            duelRoom.removePlayer(uuid, clan);

            // Notificar al jugador
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("room", duelRoom.getName());
            if (duelRoom.isRequireClans()) {
                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("clanRoomExit", placeholders)));
            } else {
                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("normalRoomExit", placeholders)));
            }
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 1.0f);

            // Verificar si hay que iniciar cuenta regresiva por quedar un solo clan
            if (duelRoom.isBarrierActive() && duelRoom.isRequireClans()) {
                Set<String> remainingClans = duelRoom.getClans();
                if (remainingClans.size() == 1) {
                    // Solo queda un clan, iniciar cuenta regresiva
                    int countdownTime = plugin.getConfig().getInt("clanDeathBarrierCooldown", 20);
                    if (!duelRoom.isCountdownRunning()) {
                        iniciarCuentaRegresiva(countdownTime, "clanRoomCountdown15", "clanRoomBarrierRemoved");
                    }
                }
            }
        }
    }

    /**
     * Notifica a todos los jugadores que la room está completa
     */
    private void notifyRoomComplete(ClanDuelRoom room) {
        for (UUID id : room.getAllPlayers()) {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null && p.isOnline()) {
                Map<String, String> placeholders = new HashMap<>();
                if (room.isRequireClans()) {
                    p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            plugin.getMessage("clanRoomReady", placeholders)));
                } else {
                    if (room.getMaxPlayersPerTeam() == 4) {
                        p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                plugin.getMessage("room4vs4Ready", placeholders)));
                    } else {
                        p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                plugin.getMessage("normalRoomReady", placeholders)));
                    }
                }
            }
        }
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        UUID uuid = victim.getUniqueId();

        // Verificar si el jugador estaba en esta room de clanes
        if (playersEntered.contains(uuid)) {
            playersEntered.remove(uuid);
            String victimClan = ClanDuelRoom.getClan(victim, plugin);
            if (victimClan != null) {
                duelRoom.removePlayer(uuid, victimClan);

                // SOLUCIÓN: Logs mejorados
                plugin.getLogger().info("[CLAN_DEATH] Muerte de " + victim.getName() + " del clan " + victimClan +
                        " en room " + duelRoom.getName());
            }
        } else {
            // No estaba en esta room
            return;
        }

        // SOLUCIÓN: Verificar si un clan ha sido completamente eliminado
        if (duelRoom.isBarrierActive() && !duelRoom.isCountdownRunning()) {
            Set<String> remainingClans = duelRoom.getClans();
            plugin.getLogger().info("[CLAN_CHECK] Clanes restantes: " + remainingClans.size() +
                    " - " + String.join(", ", remainingClans));

            if (remainingClans.size() == 1) {
                // Solo queda un clan - victoria!
                String winnerClan = remainingClans.iterator().next();
                int remainingPlayers = duelRoom.getPlayersForClan(winnerClan).size();

                plugin.getLogger().info("[CLAN_VICTORY] Clan " + winnerClan + " ganó con " +
                        remainingPlayers + " jugadores restantes");

                // Obtener el tiempo de configuración para clan rooms
                int countdownTime = plugin.getConfig().getInt("clanDeathBarrierCooldown", 20);

                // Iniciar la cuenta regresiva
                iniciarCuentaRegresiva(countdownTime, "clanRoomCountdown", "clanRoomBarrierRemoved");

                // Notificar la victoria del clan
                for (UUID playerId : duelRoom.getAllPlayers()) {
                    Player p = plugin.getServer().getPlayer(playerId);
                    if (p != null && p.isOnline()) {
                        p.sendMessage(ChatColor.GREEN + "¡El clan " + winnerClan + " ha ganado el combate!");
                        p.sendMessage(ChatColor.YELLOW + "La barrera se abrirá en " + countdownTime + " segundos.");
                    }
                }
            } else if (remainingClans.size() == 0) {
                // No quedan clanes - remover barrera inmediatamente
                duelRoom.removeBarrier();
            }
        }
    }

    /**
     * Inicia una cuenta regresiva para romper la barrera, enviando mensajes a los jugadores en la room.
     *
     * @param tiempo          Tiempo en segundos de countdown.
     * @param msgKeyCountdown Clave del mensaje de countdown.
     * @param msgKeyRemoved   Clave del mensaje cuando se remueve la barrera.
     */
    private void iniciarCuentaRegresiva(int tiempo, String msgKeyCountdown, String msgKeyRemoved) {
        // SOLUCIÓN: Marcar que el countdown está en curso
        duelRoom.setCountdownRunning(true);

        new BukkitRunnable() {
            int counter = tiempo;

            @Override
            public void run() {
                // Verificar si todavía hay jugadores en la room
                if (duelRoom.getTotalPlayers() == 0 || !duelRoom.isBarrierActive()) {
                    duelRoom.setCountdownRunning(false);
                    cancel();
                    return;
                }

                if (counter > 0) {
                    // Notificar cada 5 segundos o los últimos 5 segundos
                    if (counter <= 5 || counter % 5 == 0) {
                        for (UUID id : duelRoom.getAllPlayers()) {
                            Player p = plugin.getServer().getPlayer(id);
                            if (p != null && p.isOnline()) {
                                Map<String, String> timePlaceholders = new HashMap<>();
                                timePlaceholders.put("time", String.valueOf(counter));
                                p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                        plugin.getMessage(msgKeyCountdown, timePlaceholders)));
                            }
                        }
                    }
                    counter--;
                } else {
                    duelRoom.removeBarrier();
                    for (String clan : duelRoom.getClans()) {
                        for (UUID id : duelRoom.getPlayersForClan(clan)) {
                            Player p = plugin.getServer().getPlayer(id);
                            if (p != null && p.isOnline()) {
                                Map<String, String> placeholders = new HashMap<>();
                                p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                        plugin.getMessage(msgKeyRemoved, placeholders)));
                            }
                        }
                    }
                    duelRoom.setCountdownRunning(false);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 20L);
    }

    @EventHandler
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player) || !(event.getDamager() instanceof Player)) {
            return;
        }

        Player victim = (Player) event.getEntity();
        Player attacker = (Player) event.getDamager();

        // Verificar si ambos están en la room de clanes
        if (duelRoom.isInRoom(victim.getLocation()) && duelRoom.isInRoom(attacker.getLocation())) {
            // SOLUCIÓN: Añadir logs para diagnóstico
            plugin.getLogger().info("Combate en room de clanes: " + duelRoom.getName() +
                    " - Barrera activa: " + duelRoom.isBarrierActive() +
                    " - ReadyForBarrier: " + duelRoom.readyForBarrier());

            // La verificación clave: si la barrera está activa, permitir combate sin restricciones
            if (duelRoom.isBarrierActive()) {
                // Permitir el daño sin importar el clan o número de jugadores
                plugin.getLogger().info("Permitiendo combate en " + duelRoom.getName() + " porque la barrera está activa");
                return;
            }

            // Si la barrera no está activa, verificar si la room está lista para iniciar
            if (!duelRoom.readyForBarrier()) {
                event.setCancelled(true);
                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("requiredPlayers", String.valueOf(duelRoom.getMaxTotalPlayers()));
                placeholders.put("playersPerClan", String.valueOf(duelRoom.getMaxPlayersPerClan()));

                int currentPlayers = duelRoom.getTotalPlayers();
                placeholders.put("current", String.valueOf(currentPlayers));
                placeholders.put("required", String.valueOf(duelRoom.getMaxTotalPlayers()));

                attacker.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("pvpBlockedUntilFull", placeholders)));

                // SOLUCIÓN: Intentar activar la barrera si la sala está lista pero no se ha activado
                if (duelRoom.readyForBarrier() && !duelRoom.isBarrierActive()) {
                    plugin.getLogger().info("Activando barrera tardíamente en " + duelRoom.getName());
                    duelRoom.buildBarrier();
                    // Notificar a todos los jugadores
                    for (UUID playerId : duelRoom.getAllPlayers()) {
                        Player p = plugin.getServer().getPlayer(playerId);
                        if (p != null && p.isOnline()) {
                            p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                    plugin.getMessage("clanRoomReady", placeholders)));
                        }
                    }
                }
                return;
            }

            // Verificar si son del mismo clan
            if (duelRoom.isRequireClans()) {
                String attackerClan = ClanDuelRoom.getClan(attacker, plugin);
                String victimClan = ClanDuelRoom.getClan(victim, plugin);
                if (attackerClan != null && victimClan != null && attackerClan.equals(victimClan)) {
                    // No permitir PVP entre miembros del mismo clan al inicio
                    event.setCancelled(true);
                    attacker.sendMessage(ChatColor.RED + "No puedes atacar a miembros de tu propio clan.");
                    return;
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onCommandExecute(org.bukkit.event.player.PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();

        // Verificar si el jugador está en una room de clanes
        boolean isInClanRoom = false;
        for (UUID id : duelRoom.getAllPlayers()) {
            if (id.equals(player.getUniqueId())) {
                isInClanRoom = true;
                break;
            }
        }

        if (!isInClanRoom) {
            return; // No está en esta room
        }

        // Verificar si está activado el bloqueo de comandos
        boolean blockCommands = plugin.getConfig().getBoolean("blockCommandsInCombat", true);
        if (!blockCommands) {
            return; // Función desactivada
        }

        // Verificar si el combate ha comenzado y la barrera está activa
        if (duelRoom.isCombatStarted() && duelRoom.isBarrierActive()) {
            // Obtener el comando
            String command = event.getMessage().substring(1).split(" ")[0].toLowerCase();

            // Verificar si es un comando permitido
            List<String> allowedCommands = plugin.getConfig().getStringList("allowedCommandsInCombat");

            // Si es staff, permitir todos los comandos
            if (player.hasPermission("zoneplugin.staff")) {
                return;
            }

            // Si no es un comando permitido, cancelar
            if (!allowedCommands.contains(command)) {
                event.setCancelled(true);

                Map<String, String> placeholders = new HashMap<>();
                player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                        plugin.getMessage("commandBlockedInCombat", placeholders)));
            }
        }
    }
}
