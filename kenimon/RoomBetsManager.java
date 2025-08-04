package mp.kenimon;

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

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class RoomBetsManager {

    // BUGFIX: Usar ConcurrentHashMap para thread safety
    private static final Map<String, BetInfo> betsByRoom = new ConcurrentHashMap<>();
    private static ZonePlugin pluginInstance;

    public static void setPluginInstance(ZonePlugin plugin) {
        pluginInstance = plugin;
    }

    /**
     * BUGFIX: Registra una apuesta con detección dinámica de room.
     * targetTeam debe ser 1 o 2, indicando a cuál combatiente se apuesta.
     */
    public static void registerBet(Player bettor, String itemName, ItemStack stack, int targetTeam, String targetPlayerName) {
        // BUGFIX: Detectar dinámicamente la room donde está el jugador
        String roomName = getCurrentRoomName(bettor);
        if (roomName == null) {
            bettor.sendMessage(ChatColor.RED + "No estás en ninguna room válida para apostar.");
            return;
        }

        BetInfo info = betsByRoom.getOrDefault(roomName, new BetInfo());
        
        // BUGFIX: Verificar si el jugador ya tiene una apuesta en esta room
        UUID bettorUUID = bettor.getUniqueId();
        if (info.hasBetFromPlayer(bettorUUID)) {
            bettor.sendMessage(ChatColor.RED + "Ya tienes una apuesta activa en esta room. Cancélala primero.");
            return;
        }
        
        BetInfo.BetData data = new BetInfo.BetData();
        data.bettor = bettorUUID;
        data.item = stack.clone(); // Conservamos el item original (con lore, que luego se eliminará)
        data.itemName = itemName;
        data.targetTeam = targetTeam; // 1 o 2, según a quién se apueste
        data.targetPlayer = targetPlayerName; // Nombre del jugador al que se apuesta
        info.addBet(data);
        betsByRoom.put(roomName, info);

        bettor.sendMessage(ChatColor.translateAlternateColorCodes('&',
                "Apostaste " + itemName + " al jugador " + (targetPlayerName != null ? targetPlayerName : "del equipo " + targetTeam) + " en " + roomName));
    }

    // Sobrecarga para mantener compatibilidad con el código existente
    public static void registerBet(Player bettor, String itemName, ItemStack stack, int targetTeam) {
        registerBet(bettor, itemName, stack, targetTeam, null);
    }

    /**
     * BUGFIX: Detecta dinámicamente en qué room está el jugador
     */
    private static String getCurrentRoomName(Player player) {
        if (pluginInstance == null || player == null) return null;
        
        UUID playerUUID = player.getUniqueId();
        
        // Buscar en zonas normales
        for (Map.Entry<String, Zone> entry : pluginInstance.getZones().entrySet()) {
            Zone zone = entry.getValue();
            if (zone != null && zone.getPlayersInZone().contains(playerUUID)) {
                return entry.getKey();
            }
        }
        
        // BUGFIX: Usar método correcto para obtener jugadores en ClanDuelRoom
        for (Map.Entry<String, ClanDuelRoom> entry : pluginInstance.getClanDuelRooms().entrySet()) {
            ClanDuelRoom room = entry.getValue();
            if (room != null) {
                // Buscar en todos los jugadores de la room (tanto por equipos como por clanes)
                Set<Player> roomPlayers = room.getPlayers();
                for (Player p : roomPlayers) {
                    if (p != null && p.getUniqueId().equals(playerUUID)) {
                        return entry.getKey();
                    }
                }
            }
        }
        
        return null;
    }

    /**
     * Se invoca cuando finaliza la pelea en la room por nombre de jugador.
     * BUGFIX CRÍTICO: Solo funciona para rooms tradicionales (1v1)
     */
    public static void distributeRewardsByName(String roomName, String winnerName) {
        // BUGFIX CRÍTICO: Solo permitir distribución de recompensas en rooms 1v1
        if (pluginInstance != null) {
            String roomMode = pluginInstance.getConfig().getString("zones." + roomName + ".roomMode", "traditional");
            if (!roomMode.equals("traditional")) {
                pluginInstance.getLogger().info("Distribución de recompensas bloqueada - Solo disponible para rooms 1v1. Room: " + roomName + " (Modo: " + roomMode + ")");
                return;
            }
        }
        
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
            Player[] playersArray = pluginInstance.getZones().get(roomName).getPlayers().toArray(new Player[0]);
            for (int i = 0; i < playersArray.length; i++) {
                if (playersArray[i].getName().equalsIgnoreCase(winnerName)) {
                    winnerTeam = i + 1; // Equipo 1 o 2 según la posición
                    break;
                }
            }
        }

        // Si todavía no se pudo determinar, salimos
        if (winnerTeam == -1) {
            pluginInstance.getLogger().warning("No se pudo determinar el equipo del ganador: " + winnerName);
            return;
        }

        // Usar el método existente con el número de equipo ganador
        distributeRewards(roomName, winnerTeam);
    }

    /**
     * Se invoca cuando finaliza la pelea en la room.
     * winner = 1 (equipo 1, por ejemplo, Kenimon) o 2 (equipo 2, por ejemplo, Ticopi87).
     * BUGFIX CRÍTICO: Solo funciona para rooms tradicionales (1v1)
     */
    public static void distributeRewards(String roomName, int winner) {
        // BUGFIX CRÍTICO: Solo permitir distribución de recompensas en rooms 1v1
        if (pluginInstance != null) {
            String roomMode = pluginInstance.getConfig().getString("zones." + roomName + ".roomMode", "traditional");
            if (!roomMode.equals("traditional")) {
                pluginInstance.getLogger().info("Distribución de recompensas bloqueada - Solo disponible para rooms 1v1. Room: " + roomName + " (Modo: " + roomMode + ")");
                return;
            }
        }
        
        BetInfo info = betsByRoom.get(roomName);
        if (info == null) return;

        // BUGFIX: Obtener combatientes de manera segura
        Zone zone = pluginInstance.getZones().get(roomName);
        if (zone == null) {
            pluginInstance.getLogger().warning("Room " + roomName + " no encontrada al distribuir recompensas");
            return;
        }
        
        Player[] playersArray = zone.getPlayers().toArray(new Player[0]);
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

        // Helper: clonar item sin lore para devolver el item original.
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
        // Limpiar las apuestas de la room para reiniciar el menú.
        betsByRoom.remove(roomName);
    }

    /**
     * Devuelve todas las apuestas cuando la room queda vacía o la pelea se cancela
     */
    public static void returnAllBets(String roomName, String reason) {
        BetInfo info = betsByRoom.get(roomName);
        if (info == null) return;

        List<BetInfo.BetData> allBets = new ArrayList<>();
        allBets.addAll(info.betsPlayer1);
        allBets.addAll(info.betsPlayer2);

        for (BetInfo.BetData bet : allBets) {
            Player bettor = pluginSafeGetPlayer(bet.bettor);
            if (bettor != null) {
                // Devolver el ítem sin lore
                ItemStack itemToReturn = cloneWithoutLore(bet.item);
                bettor.getInventory().addItem(itemToReturn);

                // Enviar mensaje personalizado
                bettor.sendMessage(ChatColor.YELLOW + "Tu apuesta ha sido devuelta: " + reason);
            }
        }

        // Limpiar las apuestas de la room
        betsByRoom.remove(roomName);
    }

    /**
     * Verifica si hay apuestas para una sala específica
     */
    public static boolean hasBets(String roomName) {
        BetInfo info = betsByRoom.get(roomName);
        return info != null && (!info.betsPlayer1.isEmpty() || !info.betsPlayer2.isEmpty());
    }

    private static Player pluginSafeGetPlayer(UUID uuid) {
        if (pluginInstance == null) return null;
        return pluginInstance.getServer().getPlayer(uuid);
    }

    // Lanza un efecto de cohete en la ubicación del jugador.
    private static void spawnFirework(Player player) {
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
    private static ItemStack cloneWithoutLore(ItemStack item) {
        ItemStack clone = item.clone();
        if (clone.hasItemMeta()) {
            ItemMeta meta = clone.getItemMeta();
            meta.setLore(null); // Eliminar todo el lore
            clone.setItemMeta(meta);
        }
        return clone;
    }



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
        
        /**
         * BUGFIX: Verifica si un jugador ya tiene una apuesta en esta room
         */
        boolean hasBetFromPlayer(UUID playerUUID) {
            if (playerUUID == null) return false;
            
            for (BetData bet : betsPlayer1) {
                if (playerUUID.equals(bet.bettor)) {
                    return true;
                }
            }
            
            for (BetData bet : betsPlayer2) {
                if (playerUUID.equals(bet.bettor)) {
                    return true;
                }
            }
            
            return false;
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
