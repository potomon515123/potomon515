package mp.kenimon;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.FireworkEffect.Type;
import org.bukkit.Location;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

public class BettingManager {

    private final ZonePlugin plugin;
    // Usar ConcurrentHashMap para evitar condiciones de carrera
    private static final Map<String, BetInfo> betsByRoom = new ConcurrentHashMap<>();
    // Usar ReentrantLock para operaciones que necesitan exclusión mutua
    private static final Map<String, ReentrantLock> roomLocks = new ConcurrentHashMap<>();

    public BettingManager(ZonePlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Obtiene o crea un lock para una sala específica
     */
    private ReentrantLock getLockForRoom(String roomName) {
        return roomLocks.computeIfAbsent(roomName, k -> new ReentrantLock());
    }

    /**
     * Registra una apuesta en una sala específica de manera thread-safe
     */
    public void registerBet(String roomName, Player bettor, String itemName, ItemStack stack, int targetTeam, String targetPlayerName) {
        ReentrantLock lock = getLockForRoom(roomName);
        lock.lock();
        try {
            BetInfo info = betsByRoom.computeIfAbsent(roomName, k -> new BetInfo());
            BetInfo.BetData data = new BetInfo.BetData();
            data.bettor = bettor.getUniqueId();
            data.item = stack.clone();
            data.itemName = itemName;
            data.targetTeam = targetTeam;
            data.targetPlayer = targetPlayerName;
            info.addBet(data);

            bettor.sendMessage(ChatColor.translateAlternateColorCodes('&',
                    "Apostaste " + itemName + " al jugador " +
                            (targetPlayerName != null ? targetPlayerName : "del equipo " + targetTeam) +
                            " en " + roomName));
        } finally {
            lock.unlock();
        }
    }

    /**
     * Versión que no requiere targetPlayerName para mantener compatibilidad
     */
    public void registerBet(String roomName, Player bettor, String itemName, ItemStack stack, int targetTeam) {
        registerBet(roomName, bettor, itemName, stack, targetTeam, null);
    }

    /**
     * Distribuye las recompensas cuando un jugador gana por nombre de manera thread-safe
     */
    public void distributeRewardsByName(String roomName, String winnerName) {
        ReentrantLock lock = getLockForRoom(roomName);
        lock.lock();
        try {
            BetInfo info = betsByRoom.get(roomName);
            if (info == null) return;

            // Buscar qué equipo corresponde al ganador
            int winnerTeam = -1;

            // Buscar entre las apuestas por el nombre del jugador ganador
            for (BetInfo.BetData bet : info.betsPlayer1) {
                if (bet.targetPlayer != null && bet.targetPlayer.equalsIgnoreCase(winnerName)) {
                    winnerTeam = 1;
                    break;
                }
            }

            if (winnerTeam == -1) {
                for (BetInfo.BetData bet : info.betsPlayer2) {
                    if (bet.targetPlayer != null && bet.targetPlayer.equalsIgnoreCase(winnerName)) {
                        winnerTeam = 2;
                        break;
                    }
                }
            }

            // Si no se encontró el nombre en ninguna apuesta, usar el método tradicional
            if (winnerTeam == -1) {
                // Obtener los jugadores de la sala
                Zone zone = plugin.getZones().get(roomName);
                if (zone != null) {
                    List<Player> players = new ArrayList<>();
                    for (UUID uuid : zone.getPlayersInZone()) {
                        Player p = Bukkit.getPlayer(uuid);
                        if (p != null) {
                            players.add(p);
                        }
                    }
                    for (int i = 0; i < players.size(); i++) {
                        if (players.get(i).getName().equalsIgnoreCase(winnerName)) {
                            winnerTeam = i + 1; // Equipo 1 o 2 según la posición
                            break;
                        }
                    }
                }
            }

            // Si todavía no se pudo determinar, salimos
            if (winnerTeam == -1) {
                plugin.getLogger().warning("No se pudo determinar el equipo del ganador: " + winnerName);
                return;
            }

            // Usar el método existente con el número de equipo ganador
            distributeRewards(roomName, winnerTeam);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Distribuye las recompensas cuando un equipo gana de manera thread-safe
     */
    public void distributeRewards(String roomName, int winner) {
        ReentrantLock lock = getLockForRoom(roomName);
        lock.lock();
        try {
            BetInfo info = betsByRoom.get(roomName);
            if (info == null) return;

            // Obtener combatientes a partir de la Zone.
            // Se asume que la room tiene al menos dos combatientes.
            Player[] playersArray = plugin.getZones().get(roomName).getPlayers().toArray(new Player[0]);
            Player winningCombatant = null;
            Player losingCombatant = null;
            if (playersArray.length >= 2) {
                if (winner == 1) {
                    winningCombatant = playersArray[0];
                    losingCombatant = playersArray[1];
                } else {
                    winningCombatant = playersArray[1];
                    losingCombatant = playersArray[0];
                }
            }

            // Separamos las apuestas según el targetTeam declarado.
            List<BetInfo.BetData> betsTeam1 = info.betsPlayer1;
            List<BetInfo.BetData> betsTeam2 = info.betsPlayer2;
            List<BetInfo.BetData> winningBets = (winner == 1) ? betsTeam1 : betsTeam2;
            List<BetInfo.BetData> losingBets = (winner == 1) ? betsTeam2 : betsTeam1;

            // Si algún jugador del lado ganador en realidad es el combatiente perdedor (por apostar por sí mismo),
            // se retira de winningBets y se añade a losingBets.
            if (losingCombatant != null) {
                List<BetInfo.BetData> selfBets = new ArrayList<>();
                for (BetInfo.BetData bd : winningBets) {
                    if (bd.bettor.equals(losingCombatant.getUniqueId())) {
                        selfBets.add(bd);
                    }
                }
                winningBets.removeAll(selfBets);
                losingBets.addAll(selfBets);
            }

            // Procesar las apuestas
            int winnersCount = winningBets.size();
            if (winnersCount > 0) {
                // Repartir las apuestas perdedoras.
                if (!losingBets.isEmpty()) {
                    if (winnersCount == 1) {
                        // Un único ganador recibe el total de cada apuesta perdedora.
                        BetInfo.BetData soleWinner = winningBets.get(0);
                        Player p = pluginSafeGetPlayer(soleWinner.bettor);
                        if (p != null) {
                            for (BetInfo.BetData losingBet : losingBets) {
                                ItemStack itemToGive = cloneWithoutLore(losingBet.item);
                                p.getInventory().addItem(itemToGive);
                                p.sendMessage(ChatColor.GREEN + "Has recibido la recompensa completa de "
                                        + losingBet.item.getType());
                            }
                        }
                    } else {
                        // Múltiples ganadores: se reparte equitativamente cada apuesta perdedora.
                        for (BetInfo.BetData losingBet : losingBets) {
                            int total = losingBet.item.getAmount();
                            int share = total / winnersCount;
                            if (share > 0) {
                                for (BetInfo.BetData winnerBet : winningBets) {
                                    Player p = pluginSafeGetPlayer(winnerBet.bettor);
                                    if (p != null) {
                                        ItemStack shareItem = cloneWithoutLore(losingBet.item);
                                        shareItem.setAmount(share);
                                        p.getInventory().addItem(shareItem);
                                        p.sendMessage(ChatColor.GREEN + "Has recibido " + share + " "
                                                + shareItem.getType() + " de la apuesta rival.");
                                    }
                                }
                            }
                        }
                    }
                }

                // Devolver la apuesta original a los ganadores, con mensaje y efecto de cohete.
                for (BetInfo.BetData winnerBet : winningBets) {
                    Player p = pluginSafeGetPlayer(winnerBet.bettor);
                    if (p != null) {
                        ItemStack itemToReturn = cloneWithoutLore(winnerBet.item);
                        p.getInventory().addItem(itemToReturn);
                        p.sendMessage(ChatColor.GREEN + "¡Has ganado la apuesta! Se te ha devuelto tu apuesta original.");
                        spawnFirework(p);
                    }
                }

                // Avisar a los perdedores y borrar sus ítems (no se devuelven).
                for (BetInfo.BetData losingBet : losingBets) {
                    Player p = pluginSafeGetPlayer(losingBet.bettor);
                    if (p != null) {
                        String targetName = losingBet.targetPlayer != null ? losingBet.targetPlayer : "equipo " + losingBet.targetTeam;
                        p.sendMessage(ChatColor.RED + "Has perdido tu apuesta por " + targetName + ". Tu ítem se ha perdido.");
                    }
                }
            } else {
                // Caso: nadie apostó al lado ganador.
                for (BetInfo.BetData losingBet : losingBets) {
                    Player p = pluginSafeGetPlayer(losingBet.bettor);
                    if (p != null) {
                        String targetName = losingBet.targetPlayer != null ? losingBet.targetPlayer : "equipo " + losingBet.targetTeam;
                        p.sendMessage(ChatColor.RED + "Has perdido tu apuesta por " + targetName + ". Tu ítem se ha borrado automáticamente.");
                    }
                }
            }

            // Limpiar las apuestas de la room
            betsByRoom.remove(roomName);
            // También eliminar el lock cuando ya no sea necesario
            roomLocks.remove(roomName);

        } finally {
            lock.unlock();
        }
    }

    /**
     * Devuelve todas las apuestas cuando un panel se cierra o la sala queda vacía
     */
    public void returnAllBetsForPanel(String roomName) {
        returnAllBets(roomName, "La sala ha quedado vacía.");
    }

    /**
     * Devuelve todas las apuestas con un mensaje personalizado de manera thread-safe
     */
    public void returnAllBets(String roomName, String reason) {
        ReentrantLock lock = getLockForRoom(roomName);
        lock.lock();
        try {
            BetInfo info = betsByRoom.get(roomName);
            if (info == null) return;

            List<BetInfo.BetData> allBets = new ArrayList<>();
            allBets.addAll(info.betsPlayer1);
            allBets.addAll(info.betsPlayer2);

            for (BetInfo.BetData bet : allBets) {
                Player p = pluginSafeGetPlayer(bet.bettor);
                if (p != null) {
                    // Devolver ítem sin lore
                    ItemStack itemToReturn = cloneWithoutLore(bet.item);
                    p.getInventory().addItem(itemToReturn);
                    p.sendMessage(ChatColor.YELLOW + "Tu apuesta ha sido devuelta: " + reason);
                }
            }

            // Limpiar apuestas de la sala
            betsByRoom.remove(roomName);
            // También eliminar el lock cuando ya no sea necesario
            roomLocks.remove(roomName);

        } finally {
            lock.unlock();
        }
    }

    /**
     * Verifica si hay apuestas para una sala de manera thread-safe
     */
    public boolean hasBets(String roomName) {
        ReentrantLock lock = getLockForRoom(roomName);
        lock.lock();
        try {
            BetInfo info = betsByRoom.get(roomName);
            return info != null && (!info.betsPlayer1.isEmpty() || !info.betsPlayer2.isEmpty());
        } finally {
            lock.unlock();
        }
    }

    private Player pluginSafeGetPlayer(UUID uuid) {
        if (plugin == null) return null;
        return plugin.getServer().getPlayer(uuid);
    }

    // Lanza un efecto de cohete en la ubicación del jugador.
    private void spawnFirework(Player player) {
        try {
            Location loc = player.getLocation();
            Firework firework = loc.getWorld().spawn(loc, Firework.class);
            FireworkEffect effect = FireworkEffect.builder()
                    .with(Type.BURST)
                    .withColor(Color.AQUA)
                    .withFade(Color.WHITE)
                    .build();
            FireworkMeta meta = firework.getFireworkMeta();
            meta.addEffect(effect);
            meta.setPower(1);
            firework.setFireworkMeta(meta);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // Clona el item sin el lore.
    private ItemStack cloneWithoutLore(ItemStack item) {
        ItemStack clone = item.clone();
        if (clone.hasItemMeta()) {
            ItemMeta meta = clone.getItemMeta();
            meta.setLore(null); // Eliminar todo el lore
            clone.setItemMeta(meta);
        }
        return clone;
    }

    /**
     * Clase para almacenar información de apuestas
     */
    static class BetInfo {
        List<BetData> betsPlayer1 = new ArrayList<>(); // Apuestas para el equipo 1.
        List<BetData> betsPlayer2 = new ArrayList<>(); // Apuestas para el equipo 2.

        void addBet(BetData data) {
            if (data.targetTeam == 1) {
                betsPlayer1.add(data);
            } else if (data.targetTeam == 2) {
                betsPlayer2.add(data);
            }
        }

        static class BetData {
            UUID bettor;
            String itemName;
            ItemStack item;
            int targetTeam; // 1 o 2, según a quién se apueste.
            String targetPlayer; // Nombre del jugador al que se apuesta (opcional)
        }
    }
}