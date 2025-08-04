package mp.kenimon;

import org.bukkit.*;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import java.util.UUID;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class BettingGUIListener implements Listener {

    private final ZonePlugin plugin;
    // BUGFIX: Usar ConcurrentHashMap para thread safety y prevenir race conditions
    private final Map<String, String> lastMessages = new ConcurrentHashMap<>();
    private final Map<String, Long> lastMessageTime = new ConcurrentHashMap<>();
    private final Map<String, String> playerTargetNames = new ConcurrentHashMap<>();
    private final BettingBetsDB bettingBetsDB;
    private final Map<String, Integer> activeDepositSlot = new ConcurrentHashMap<>();
    private final Map<String, Integer> activeDepositTeam = new ConcurrentHashMap<>();
    private static final int CANCEL_SLOT = 4;
    
    // BUGFIX: Añadir locks para operaciones críticas y prevenir race conditions
    private final Object bettingLock = new Object();

    public BettingGUIListener(ZonePlugin plugin) {
        this.plugin = plugin;
        this.bettingBetsDB = new BettingBetsDB(plugin);
    }

    private boolean isDebugEnabled() {
        return plugin.getConfig().getBoolean("debug", false);
    }

    private void debug(String msg) {
        if (isDebugEnabled()) {
            Bukkit.getLogger().info("[BettingGUI] " + msg);
        }
    }

    private void sendUniqueMessage(Player player, String message) {
        String key = player.getUniqueId().toString();
        long now = System.currentTimeMillis();

        // Si el jugador recibió un mensaje hace poco tiempo y es el mismo mensaje, no lo envíes
        String lastMessage = lastMessages.get(key);
        if (lastMessage != null && lastMessage.equals(message) &&
                lastMessageTime.containsKey(key) && (now - lastMessageTime.get(key) < 3000)) {
            return;
        }

        player.sendMessage(message);
        lastMessages.put(key, message);
        lastMessageTime.put(key, now);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        InventoryView view = event.getView();
        String invTitle = view.getTitle();
        Player player = (Player) event.getWhoClicked();
        int topSize = view.getTopInventory().getSize();
        int rawSlot = event.getRawSlot();
        debug("Click: invTitle=" + invTitle + ", rawSlot=" + rawSlot + ", action=" + event.getAction());

        // PANEL DE SELECCIÓN DE ROOMS
        if (invTitle.contains("Selecciona una Room para Apostar")) {
            event.setCancelled(true);
            if (event.getCurrentItem() == null || event.getCurrentItem().getType() == Material.AIR) return;
            ItemMeta meta = event.getCurrentItem().getItemMeta();
            if (meta == null || meta.getDisplayName() == null) return;
            String displayName = ChatColor.stripColor(meta.getDisplayName());
            debug("Panel selección: " + displayName);
            if (displayName.startsWith("Room: ")) {
                String roomName = displayName.replace("Room: ", "");
                Zone room = plugin.getZones().get(roomName);
                if (room == null) {
                    player.sendMessage(ChatColor.RED + "Room no encontrada.");
                    return;
                }
                if (room.getPlayers().size() < 2) {
                    Map<String, String> placeholders = new HashMap<>();
                    player.sendMessage(ChatColor.RED + plugin.getMessage("notEnoughPlayersForBetting", placeholders));
                    return;
                }
                openRoomBettingPanel(player, roomName);
            }
            return;
        }
        // PANEL DE APUESTAS
        else if (invTitle.startsWith(ChatColor.GOLD + "Apuesta: ")) {
            if (rawSlot < topSize) {
                String panelKey = ChatColor.stripColor(view.getTitle());
                String roomName = panelKey.replace("Apuesta: ", "");
                String playerKey = player.getUniqueId().toString();
                // BUGFIX: Botón de cancelar apuesta con sincronización para evitar race conditions
                if (rawSlot == CANCEL_SLOT) {
                    synchronized (bettingLock) {
                        BettingBetsDB.BetData bet = bettingBetsDB.getBet(panelKey, playerKey);
                        if (bet != null && bet.item != null) {
                            // Devolver el ítem sin el lore
                            ItemStack itemToReturn = bet.item.clone();
                            if (itemToReturn.hasItemMeta()) {
                                ItemMeta meta = itemToReturn.getItemMeta();
                                meta.setLore(null); // Cambiar a null para eliminar todo el lore
                                itemToReturn.setItemMeta(meta);
                            }
                            
                            // BUGFIX: Verificar que el inventario tenga espacio antes de añadir
                            Map<Integer, ItemStack> leftover = player.getInventory().addItem(itemToReturn);
                            if (!leftover.isEmpty()) {
                                // Si no cabe, tirar al suelo
                                for (ItemStack item : leftover.values()) {
                                    player.getWorld().dropItemNaturally(player.getLocation(), item);
                                }
                            }
                            
                            bettingBetsDB.removeBet(panelKey, playerKey);
                            sendUniqueMessage(player, ChatColor.RED + "Has cancelado tu apuesta. Tu ítem ha sido devuelto.");
                            player.playSound(player.getLocation(), org.bukkit.Sound.ENTITY_ITEM_BREAK, 1.0f, 1.0f);
                        } else {
                            sendUniqueMessage(player, ChatColor.RED + "No se encontró una apuesta registrada.");
                        }
                        activeDepositSlot.remove(playerKey);
                        activeDepositTeam.remove(playerKey);
                    }
                    event.setCancelled(true);
                    player.closeInventory();
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        openRoomBettingPanel(player, roomName);
                    }, 5L);
                    return;
                }
                // Si ya hay una apuesta registrada, bloquear modificaciones
                if (bettingBetsDB.getBet(panelKey, playerKey) != null) {
                    sendUniqueMessage(player, ChatColor.RED + "Ya tienes una apuesta registrada. Usa el botón de cancelar para cambiarla.");
                    event.setCancelled(true);
                    return;
                }
                // Clic en un slot de depósito
                // En el evento onInventoryClick, donde se selecciona un equipo para apostar:
                if (SlotValidator.isDepositSlot(rawSlot)) {
                    if (activeDepositTeam.containsKey(playerKey)) {
                        int currentTeam = activeDepositTeam.get(playerKey);
                        int teamClicked = SlotValidator.getDepositTeam(rawSlot);
                        if (currentTeam != teamClicked) {
                            Map<String, String> teamPlaceholders = new HashMap<>();
                            teamPlaceholders.put("team", (currentTeam == 1 ? "azul" : "rojo"));
                            sendUniqueMessage(player, ChatColor.translateAlternateColorCodes('&',
                                    plugin.getMessage("teamAlreadySelected", teamPlaceholders)));
                            player.closeInventory();
                            event.setCancelled(true);
                            return;
                        }
                    } else {
                        int teamClicked = SlotValidator.getDepositTeam(rawSlot);

                        // NUEVO: Verificar si el jugador está apostando por sí mismo
                        String targetPlayerName = getPlayerNameForTeam(teamClicked, roomName);
                        if (targetPlayerName != null && targetPlayerName.equalsIgnoreCase(player.getName())) {
                            Map<String, String> placeholders = new HashMap<>();
                            player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                    plugin.getMessage("cannotBetOnSelf", placeholders)));
                            event.setCancelled(true);
                            return;
                        }

                        activeDepositTeam.put(playerKey, teamClicked);
                        if (targetPlayerName != null) {
                            playerTargetNames.put(playerKey, targetPlayerName);
                        }
                    }

                    int slotNumber = event.getSlot();

                    activeDepositSlot.put(playerKey, rawSlot);
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("slot", String.valueOf(slotNumber));
                    player.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            plugin.getMessage("bettingSystem.slotSelected", placeholders)));
                    event.setCancelled(true);
                    return;
                }
                event.setCancelled(true);
                return;
            } else {
                // BUGFIX: Clic en la parte inferior (inventario del jugador) con sincronización
                String playerKey = player.getUniqueId().toString();
                if (activeDepositSlot.containsKey(playerKey)) {
                    synchronized (bettingLock) {
                        // BUGFIX: Re-verificar dentro del bloque sincronizado para evitar race conditions
                        if (activeDepositSlot.containsKey(playerKey) && bettingBetsDB.getBet(ChatColor.stripColor(invTitle), playerKey) == null) {
                            if (event.getClickedInventory() != null && event.getClickedInventory().equals(player.getInventory())) {
                                ItemStack clickedItem = event.getCurrentItem();
                                if (clickedItem != null && !clickedItem.getType().equals(Material.AIR)) {
                                    int depositSlot = activeDepositSlot.get(playerKey);
                                    String panelKey = ChatColor.stripColor(invTitle);
                                    int team = activeDepositTeam.getOrDefault(playerKey, -1);

                                    // Obtener el nombre del jugador al que se apuesta
                                    String targetPlayerName = playerTargetNames.get(playerKey);

                                    // Clonar y añadir lore indicando quién apostó
                                    ItemStack betItem = clickedItem.clone();
                                    ItemMeta betMeta = betItem.getItemMeta();
                                    if (betMeta != null) {
                                        ArrayList<String> lore = betMeta.hasLore() ? new ArrayList<>(betMeta.getLore()) : new ArrayList<>();
                                        lore.add(ChatColor.GRAY + "Apostado por: " + player.getName());

                                        // NUEVO: Añadir información del jugador al que se apuesta
                                        if (targetPlayerName != null) {
                                            lore.add(ChatColor.GRAY + "Apuesta por: " + targetPlayerName);
                                        }

                                        betMeta.setLore(lore);
                                        betItem.setItemMeta(betMeta);
                                    }

                                    try {
                                        // Usar el nuevo método setBet que incluye team y targetPlayerName
                                        bettingBetsDB.setBet(panelKey, playerKey, depositSlot, betItem, team, targetPlayerName);
                                    } catch (NoSuchMethodError | NoClassDefFoundError e) {
                                        // Si el método con 6 parámetros falla, usar el antiguo método
                                        bettingBetsDB.setBet(panelKey, playerKey, depositSlot, betItem);

                                        // Intentar usar el método setTeam si existe
                                        try {
                                            bettingBetsDB.setTeam(panelKey, playerKey, team);
                                        } catch (NoSuchMethodError ignored) {
                                            // Si este método tampoco existe, simplemente continuamos
                                        }

                                        // Intentar usar el método setTargetPlayerName si existe
                                        if (targetPlayerName != null) {
                                            try {
                                                bettingBetsDB.setTargetPlayerName(panelKey, playerKey, targetPlayerName);
                                            } catch (NoSuchMethodError ignored) {
                                                // Si este método tampoco existe, simplemente continuamos
                                            }
                                        }
                                    }

                                    debug("Apuesta registrada: " + player.getName() + " en slot " + depositSlot + " con ítem " + betItem.getType());
                                    
                                    // BUGFIX: Actualizar inventarios de manera segura
                                    try {
                                        for (Player p : Bukkit.getOnlinePlayers()) {
                                            InventoryView v = p.getOpenInventory();
                                            if (v != null && ChatColor.stripColor(v.getTitle()).equals(panelKey)) {
                                                v.getTopInventory().setItem(depositSlot, betItem.clone());
                                            }
                                        }
                                    } catch (Exception e) {
                                        plugin.getLogger().warning("Error actualizando inventarios de apuestas: " + e.getMessage());
                                    }
                                    
                                    player.getInventory().setItem(event.getSlot(), new ItemStack(Material.AIR));
                                    sendUniqueMessage(player, ChatColor.GREEN + "Apuesta registrada en el slot " + depositSlot + ".");
                                    activeDepositSlot.remove(playerKey);
                                    activeDepositTeam.remove(playerKey);
                                    playerTargetNames.remove(playerKey);

                                    event.setCancelled(true);
                                    return;
                                }
                            }
                        }
                    }
                }
                event.setCancelled(true);
            }
        }
    }

    // BUGFIX: Método corregido para obtener el nombre del jugador por equipo con validaciones NPE
    private String getPlayerNameForTeam(int team, String roomName) {
        if (roomName == null || team <= 0) {
            return "Equipo " + team;
        }
        
        Zone zone = plugin.getZones().get(roomName);
        if (zone != null) {
            try {
                // BUGFIX: Validar que getPlayers() no sea null
                Set<Player> playersSet = zone.getPlayers();
                if (playersSet != null && !playersSet.isEmpty()) {
                    List<Player> players = new ArrayList<>(playersSet);

                    if (players.size() >= team && team > 0) {
                        Player targetPlayer = players.get(team - 1);
                        // BUGFIX: Validar que el jugador no sea null
                        if (targetPlayer != null) {
                            return targetPlayer.getName();
                        }
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Error obteniendo nombre de jugador para equipo " + team + " en room " + roomName + ": " + e.getMessage());
            }
        }
        return "Equipo " + team;
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        InventoryView view = event.getView();
        String invTitle = view.getTitle();
        if (isDebugEnabled()) {
            debug("onInventoryDrag: invTitle=" + invTitle + " | RawSlots=" + event.getRawSlots());
        }
        if (invTitle.startsWith(ChatColor.GOLD + "Apuesta: ")) {
            int topSize = view.getTopInventory().getSize();
            for (Integer slot : event.getRawSlots()) {
                if (slot < topSize && !SlotValidator.isDepositSlot(slot)) {
                    event.setCancelled(true);
                    Player player = (Player) event.getWhoClicked();
                    player.closeInventory();
                    sendUniqueMessage(player, ChatColor.RED + "No puedes depositar ahí. Usa solo los slots permitidos.");
                    return;
                }
            }
            event.setCancelled(false);
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        Player player = (Player) event.getPlayer();
        String playerKey = player.getUniqueId().toString();
        activeDepositSlot.remove(playerKey);
        activeDepositTeam.remove(playerKey);
        debug("Estado pendiente limpiado al cerrar inventario para " + player.getName());
    }

    public void openRoomBettingPanel(Player player, String roomName) {
        // BUGFIX: Validaciones NPE
        if (player == null || roomName == null) {
            return;
        }
        
        // Limpiar estado pendiente del jugador
        String playerKey = player.getUniqueId().toString();
        activeDepositSlot.remove(playerKey);
        activeDepositTeam.remove(playerKey);

        Zone room = plugin.getZones().get(roomName);
        if (room == null) {
            player.sendMessage(ChatColor.RED + "Room no encontrada.");
            return;
        }
        
        // BUGFIX CRÍTICO: Solo permitir apuestas en rooms tradicionales (1v1)
        String roomMode = plugin.getConfig().getString("zones." + roomName + ".roomMode", "traditional");
        if (!roomMode.equals("traditional")) {
            player.sendMessage(ChatColor.RED + "Las apuestas solo están disponibles en rooms 1v1 tradicionales.");
            return;
        }
        
        // BUGFIX: Validar que getPlayers() no sea null antes de usar size()
        Set<Player> roomPlayers = room.getPlayers();
        if (roomPlayers == null || roomPlayers.size() < 2) {
            Map<String, String> placeholders = new HashMap<>();
            player.sendMessage(ChatColor.RED + plugin.getMessage("notEnoughPlayersForBetting", placeholders));
            return;
        }

        String rawPanelTitle = "Apuesta: " + roomName;
        String panelKey = ChatColor.stripColor(rawPanelTitle);
        // Cargar apuesta persistente para este jugador
        BettingBetsDB.BetData savedBet = bettingBetsDB.getBet(panelKey, playerKey);

        Inventory inv = Bukkit.createInventory(null, 36, ChatColor.GOLD + rawPanelTitle);

        // FILA 0: Cabezas de jugadores
        // BUGFIX: Obtener los jugadores con validaciones NPE
        List<Player> players = new ArrayList<>(roomPlayers);
        if (players.size() < 2) {
            player.sendMessage(ChatColor.RED + "No hay suficientes jugadores en la room.");
            return;
        }

        Player player1 = players.get(0);
        Player player2 = players.get(1);

        // BUGFIX: Validar que los jugadores no sean null
        if (player1 == null || player2 == null) {
            player.sendMessage(ChatColor.RED + "Error: Jugadores no válidos en la room.");
            return;
        }

        // Crear cabeza para el jugador 1
        ItemStack leftHead = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta leftMeta = (SkullMeta) leftHead.getItemMeta();
        if (leftMeta != null) {
            leftMeta.setDisplayName(ChatColor.AQUA + player1.getName());
            leftMeta.setOwner(player1.getName());
            leftHead.setItemMeta(leftMeta);
        }
        inv.setItem(0, leftHead);

        // Crear cabeza para el jugador 2
        ItemStack rightHead = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta rightMeta = (SkullMeta) rightHead.getItemMeta();
        if (rightMeta != null) {
            rightMeta.setDisplayName(ChatColor.RED + player2.getName());
            rightMeta.setOwner(player2.getName());
            rightHead.setItemMeta(rightMeta);
        }
        inv.setItem(8, rightHead);

        // FILA 1: Panel gris (slots 9-17)
        for (int s = 9; s <= 17; s++) {
            ItemStack grayPane = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
            ItemMeta gm = grayPane.getItemMeta();
            gm.setDisplayName(ChatColor.GRAY + "División");
            grayPane.setItemMeta(gm);
            inv.setItem(s, grayPane);
        }
        // Slot 4: Cancelar apuesta, solo si ya hay una apuesta guardada
        if (savedBet != null) {
            ItemStack barrierItem = new ItemStack(Material.BARRIER);
            ItemMeta barrierMeta = barrierItem.getItemMeta();
            barrierMeta.setDisplayName(ChatColor.RED + "Cancelar apuesta");
            barrierItem.setItemMeta(barrierMeta);
            inv.setItem(CANCEL_SLOT, barrierItem);
        } else {
            inv.setItem(CANCEL_SLOT, new ItemStack(Material.AIR));
        }

        // FILA 2: Depósitos (slots 18-26)
        int[] depositBlueRow2 = {18, 19, 20, 21};
        for (int s : depositBlueRow2) {
            ItemStack depositBlue = new ItemStack(Material.LIGHT_BLUE_STAINED_GLASS_PANE);
            ItemMeta dm = depositBlue.getItemMeta();
            dm.setDisplayName(ChatColor.translateAlternateColorCodes('&',
                    plugin.getConfig().getString("bettingGui.depositItemName", "&7Deposita tu apuesta aquí")));
            depositBlue.setItemMeta(dm);
            inv.setItem(s, depositBlue);
        }
        ItemStack dividerRow2 = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta dm2 = dividerRow2.getItemMeta();
        dm2.setDisplayName(ChatColor.GRAY + "División");
        dividerRow2.setItemMeta(dm2);
        inv.setItem(22, dividerRow2);
        int[] depositRedRow2 = {23, 24, 25, 26};
        for (int s : depositRedRow2) {
            ItemStack depositRed = new ItemStack(Material.RED_STAINED_GLASS_PANE);
            ItemMeta dmRed = depositRed.getItemMeta();
            dmRed.setDisplayName(ChatColor.translateAlternateColorCodes('&',
                    plugin.getConfig().getString("bettingGui.depositItemName", "&7Deposita tu apuesta aquí")));
            depositRed.setItemMeta(dmRed);
            inv.setItem(s, depositRed);
        }

        // FILA 3: Depósitos (slots 27-35)
        int[] depositBlueRow3 = {27, 28, 29, 30};
        for (int s : depositBlueRow3) {
            ItemStack depositBlue = new ItemStack(Material.LIGHT_BLUE_STAINED_GLASS_PANE);
            ItemMeta dm = depositBlue.getItemMeta();
            dm.setDisplayName(ChatColor.translateAlternateColorCodes('&',
                    plugin.getConfig().getString("bettingGui.depositItemName", "&7Deposita tu apuesta aquí")));
            depositBlue.setItemMeta(dm);
            inv.setItem(s, depositBlue);
        }
        ItemStack dividerRow3 = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta dm3 = dividerRow3.getItemMeta();
        dm3.setDisplayName(ChatColor.GRAY + "División");
        dividerRow3.setItemMeta(dm3);
        inv.setItem(31, dividerRow3);
        int[] depositRedRow3 = {32, 33, 34, 35};
        for (int s : depositRedRow3) {
            ItemStack depositRed = new ItemStack(Material.RED_STAINED_GLASS_PANE);
            ItemMeta dmRed = depositRed.getItemMeta();
            dmRed.setDisplayName(ChatColor.translateAlternateColorCodes('&',
                    plugin.getConfig().getString("bettingGui.depositItemName", "&7Deposita tu apuesta aquí")));
            depositRed.setItemMeta(dmRed);
            inv.setItem(s, depositRed);
        }

        // Sobrescribir el layout con todas las apuestas guardadas
        Map<String, BettingBetsDB.BetData> allBets = bettingBetsDB.getAllBets(panelKey);
        for (BettingBetsDB.BetData bet : allBets.values()) {
            if (bet != null && bet.item != null) {
                inv.setItem(bet.slot, bet.item);
                debug("Cargando apuesta: slot=" + bet.slot + " | item=" + bet.item.getType());
            }
        }

        debug("Abriendo panel de apuestas para " + player.getName() + " en la room " + roomName);
        player.openInventory(inv);
    }

    /**
     * Devuelve todas las apuestas de una room específica
     */
    public void returnAllBetsForEmptyRoom(String roomName) {
        String panelKey = "Apuesta: " + roomName;
        Map<String, BettingBetsDB.BetData> allBets = bettingBetsDB.getAllBets(panelKey);

        if (allBets == null || allBets.isEmpty()) {
            return; // No hay apuestas para devolver
        }

        // Crear una lista para guardar los UUIDs de las apuestas a eliminar
        List<String> bettersToRefund = new ArrayList<>(allBets.keySet());

        // Devolver cada apuesta a su dueño
        for (Map.Entry<String, BettingBetsDB.BetData> entry : allBets.entrySet()) {
            String betterUUID = entry.getKey();
            BettingBetsDB.BetData betData = entry.getValue();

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
                    placeholders.put("room", roomName);
                    better.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            plugin.getMessage("bettingRoom.yourBetReturned", placeholders)));
                    better.playSound(better.getLocation(), Sound.ENTITY_ITEM_PICKUP, 1.0f, 1.0f);
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Error devolviendo apuesta: " + e.getMessage());
            }
        }

        // Eliminar cada apuesta individualmente usando el método existente
        for (String betterUUID : bettersToRefund) {
            bettingBetsDB.removeBet(panelKey, betterUUID);
        }
    }

    /**
     * BUGFIX: Procesa las apuestas cuando un jugador muere en una room con sincronización
     *
     * @param roomName       Nombre de la room
     * @param deadPlayerUUID UUID del jugador que murió
     */
    public void processRoomCombatResult(String roomName, UUID deadPlayerUUID) {
        // BUGFIX: Sincronizar todo el procesamiento para evitar race conditions
        synchronized (bettingLock) {
        Zone zone = plugin.getZones().get(roomName);
        if (zone == null) return;

        // Obtener todos los jugadores en la zona
        List<UUID> zonePlayerUUIDs = new ArrayList<>(zone.getPlayersInZone());
        if (zonePlayerUUIDs.isEmpty()) return;

        // Identificar al jugador que sigue vivo (ganador)
        UUID winnerUUID = null;
        String winnerName = null;

        // Encontrar al ganador
        for (UUID uuid : zonePlayerUUIDs) {
            if (!uuid.equals(deadPlayerUUID)) {
                winnerUUID = uuid;
                Player winner = Bukkit.getPlayer(uuid);
                winnerName = winner != null ? winner.getName() : Bukkit.getOfflinePlayer(uuid).getName();
                break;
            }
        }

        if (winnerUUID == null) {
            debug("No se pudo identificar al ganador en la room: " + roomName);
            return;
        }

        // Obtener nombre del jugador muerto
        String deadPlayerName = Bukkit.getPlayer(deadPlayerUUID) != null ?
                Bukkit.getPlayer(deadPlayerUUID).getName() :
                Bukkit.getOfflinePlayer(deadPlayerUUID).getName();

        String panelKey = "Apuesta: " + roomName;
        Map<String, BettingBetsDB.BetData> allBets = bettingBetsDB.getAllBets(panelKey);

        if (allBets != null && !allBets.isEmpty()) {
            // Notificar resultado a los jugadores online
            Map<String, String> resultPlaceholders = new HashMap<>();
            resultPlaceholders.put("winner", winnerName);
            resultPlaceholders.put("loser", deadPlayerName);

            // Separar las apuestas de ganadores y perdedores
            List<ItemStack> loserItems = new ArrayList<>();
            List<UUID> winningBetters = new ArrayList<>();

            // Lista para llevar un registro de los ítems que deben ser devueltos
            Map<UUID, ItemStack> winnerItems = new HashMap<>();

            for (Map.Entry<String, BettingBetsDB.BetData> entry : allBets.entrySet()) {
                String betterUUID = entry.getKey();
                BettingBetsDB.BetData betData = entry.getValue();

                // Identificar si la apuesta fue al ganador o al perdedor
                boolean betOnWinner = false;

                // Verificar si targetPlayerName está disponible
                if (betData.targetPlayerName != null) {
                    betOnWinner = betData.targetPlayerName.equals(winnerName);
                } else {
                    // Si no tenemos targetPlayerName, usar la lógica de equipos (1 o 2)
                    int team = betData.team;
                    // Determinar si el ganador es el equipo 1 o 2
                    int winnerTeam = zonePlayerUUIDs.indexOf(winnerUUID) + 1;
                    betOnWinner = (team == winnerTeam);
                }

                try {
                    UUID betterUUIDObj = UUID.fromString(betterUUID);
                    Player better = Bukkit.getPlayer(betterUUIDObj);

                    // Guardar la información necesaria según si ganó o perdió
                    if (betOnWinner) {
                        winningBetters.add(betterUUIDObj);
                        winnerItems.put(betterUUIDObj, betData.item);

                        if (better != null && better.isOnline()) {
                            Map<String, String> winPlaceholders = new HashMap<>();
                            winPlaceholders.put("player", winnerName);
                            better.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                    plugin.getMessage("betWon", winPlaceholders)));
                        }
                    } else {
                        // El apostador perdió - guardar el ítem para distribuirlo
                        ItemStack itemToDistribute = betData.item.clone();
                        if (itemToDistribute.hasItemMeta()) {
                            ItemMeta meta = itemToDistribute.getItemMeta();
                            meta.setLore(null);
                            itemToDistribute.setItemMeta(meta);
                        }
                        loserItems.add(itemToDistribute);

                        if (better != null && better.isOnline()) {
                            Map<String, String> losePlaceholders = new HashMap<>();
                            losePlaceholders.put("player", deadPlayerName);
                            better.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                    plugin.getMessage("betLost", losePlaceholders)));
                            better.playSound(better.getLocation(), org.bukkit.Sound.ENTITY_VILLAGER_NO, 1.0f, 0.8f);
                        }
                    }
                } catch (Exception e) {
                    debug("Error procesando apuesta de " + betterUUID + ": " + e.getMessage());
                }
            }

            // Primero, devolver sus propias apuestas a los ganadores
            for (UUID winner : winningBetters) {
                Player p = Bukkit.getPlayer(winner);
                if (p != null && p.isOnline()) {
                    ItemStack ownItem = winnerItems.get(winner);
                    if (ownItem != null) {
                        ItemStack cleanItem = ownItem.clone();
                        if (cleanItem.hasItemMeta()) {
                            ItemMeta meta = cleanItem.getItemMeta();
                            meta.setLore(null);
                            cleanItem.setItemMeta(meta);
                        }
                        p.getInventory().addItem(cleanItem);
                        Map<String, String> returnPlaceholders = new HashMap<>();
                        p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                plugin.getMessage("betReturned", returnPlaceholders)));

                        // Efectos de victoria para ganadores
                        playWinningEffects(p);
                    }
                }
            }

            // Luego, distribuir los ítems de los perdedores
            if (!winningBetters.isEmpty() && !loserItems.isEmpty()) {
                // Distribuir equitativamente
                int itemsPerWinner = loserItems.size() / winningBetters.size();
                if (itemsPerWinner >= 1) {
                    for (UUID winner : winningBetters) {
                        Player p = Bukkit.getPlayer(winner);
                        if (p != null && p.isOnline()) {
                            for (int i = 0; i < itemsPerWinner && !loserItems.isEmpty(); i++) {
                                ItemStack item = loserItems.remove(0);
                                p.getInventory().addItem(item);
                                Map<String, String> lootPlaceholders = new HashMap<>();
                                lootPlaceholders.put("item", item.getType().name());
                                p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                        plugin.getMessage("receivedLoot", lootPlaceholders)));
                            }
                            p.playSound(p.getLocation(), org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);
                        }
                    }

                    // Si quedaron ítems sin distribuir, dar al primer ganador en línea
                    if (!loserItems.isEmpty()) {
                        for (UUID winner : winningBetters) {
                            Player p = Bukkit.getPlayer(winner);
                            if (p != null && p.isOnline()) {
                                for (ItemStack item : loserItems) {
                                    p.getInventory().addItem(item);
                                    Map<String, String> extraLootPlaceholders = new HashMap<>();
                                    extraLootPlaceholders.put("item", item.getType().name());
                                    p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                            plugin.getMessage("receivedExtraLoot", extraLootPlaceholders)));
                                }
                                break;
                            }
                        }
                    }
                } else {
                    // No hay suficientes ítems para distribuir, dar compensación
                    int compensationAmount = plugin.getConfig().getInt("betting.compensationAmount", 1000);

                    for (UUID winner : winningBetters) {
                        Player p = Bukkit.getPlayer(winner);
                        if (p != null && p.isOnline()) {
                            givePlayerMoney(p, compensationAmount);
                            Map<String, String> compensationPlaceholders = new HashMap<>();
                            compensationPlaceholders.put("amount", String.valueOf(compensationAmount));
                            p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                    plugin.getMessage("compensationMessage", compensationPlaceholders)));
                            p.playSound(p.getLocation(), org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);
                        }
                    }
                }
            }

            // Limpiar todas las apuestas para esta room
            bettingBetsDB.clearBets(panelKey);
        }
        } // BUGFIX: Cerrar bloque synchronized
    }

    private void playWinningEffects(Player p) {
        // Efecto de sonido
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);

        // Fuegos artificiales
        Location loc = p.getLocation();
        Firework fw = loc.getWorld().spawn(loc, Firework.class);
        FireworkMeta meta = fw.getFireworkMeta();

        // Color aleatorio para los fuegos artificiales
        Color[] colors = {Color.RED, Color.BLUE, Color.GREEN, Color.YELLOW, Color.AQUA, Color.PURPLE};
        Color randomColor = colors[new Random().nextInt(colors.length)];

        // Crear efecto de fuegos artificiales
        FireworkEffect effect = FireworkEffect.builder()
                .withColor(randomColor)
                .withFade(Color.WHITE)
                .with(FireworkEffect.Type.BALL_LARGE)
                .trail(true)
                .build();

        meta.addEffect(effect);
        meta.setPower(1);
        fw.setFireworkMeta(meta);

        // Título personalizado
        p.sendTitle(
                ChatColor.GOLD + "¡Apuesta Ganada!",
                ChatColor.YELLOW + "Has ganado la apuesta",
                10, 40, 10
        );

        // Efecto de partículas
        p.getWorld().spawnParticle(Particle.VILLAGER_HAPPY, p.getLocation().add(0, 1, 0), 30, 0.5, 0.5, 0.5, 0.1);
    }

    /**
     * Da dinero a un jugador usando la economía configurada
     */
    private void givePlayerMoney(Player player, int amount) {
        // Implementar según el sistema de economía que uses (Vault, etc.)
        try {
            if (plugin.getServer().getPluginManager().isPluginEnabled("Vault") && plugin.getEconomy() != null) {
                plugin.getEconomy().depositPlayer(player, amount);
            } else {
                // Si no hay economía disponible, puedes enviar un comando de consola
                String command = plugin.getConfig().getString("betting.moneyCommand", "eco give %player% %amount%")
                        .replace("%player%", player.getName())
                        .replace("%amount%", String.valueOf(amount));

                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
            }
        } catch (Exception e) {
            debug("Error al dar dinero a " + player.getName() + ": " + e.getMessage());
        }
    }

    public BettingBetsDB getBettingBetsDB() {
        return bettingBetsDB;
    }

    /**
     * Procesa cuando un jugador sale de la room y devuelve las apuestas asociadas a él
     */
    public void processPlayerLeftRoom(String roomName, String playerName) {
        String panelKey = "Apuesta: " + roomName;
        // IMPORTANTE: Imprimir mensajes de depuración para verificar
        Map<String, BettingBetsDB.BetData> allBets = bettingBetsDB.getAllBets(panelKey);
        if (allBets == null || allBets.isEmpty()) {
            return;
        }

        // Crear una lista para guardar los UUIDs de las apuestas que debemos devolver
        List<String> bettersToRefund = new ArrayList<>();

        // Buscar todas las apuestas para el jugador que salió (por nombre explícito)
        for (Map.Entry<String, BettingBetsDB.BetData> entry : allBets.entrySet()) {
            String betterUUID = entry.getKey();
            BettingBetsDB.BetData betData = entry.getValue();

            plugin.getLogger().info("Revisando apuesta de " + betterUUID + ", targetPlayer=" +
                    (betData.targetPlayerName != null ? betData.targetPlayerName : "null"));

            // Si apostaron por este jugador específicamente (por nombre)
            if (betData.targetPlayerName != null && betData.targetPlayerName.equalsIgnoreCase(playerName)) {
                bettersToRefund.add(betterUUID);
                plugin.getLogger().info("Marcando para devolución la apuesta de " + betterUUID + " por " + playerName);

                // Devolver la apuesta inmediatamente - no esperar al final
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

                        // CAMBIO: Ya no enviamos mensaje individual, solo reproducimos sonido
                        better.playSound(better.getLocation(), Sound.ENTITY_ITEM_PICKUP, 1.0f, 1.0f);

                        plugin.getLogger().info("Devuelta apuesta a " + better.getName() + " por " + playerName);
                    }
                } catch (Exception e) {
                    plugin.getLogger().warning("Error devolviendo apuesta: " + e.getMessage());
                    e.printStackTrace();
                }
            }
        }

        // Eliminar las apuestas que se han devuelto
        for (String betterUUID : bettersToRefund) {
            bettingBetsDB.removeBet(panelKey, betterUUID);
            plugin.getLogger().info("Eliminada apuesta de " + betterUUID + " de la BD");
        }

        // Notificar a todos los jugadores si hubo devoluciones
        if (!bettersToRefund.isEmpty()) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("player", playerName);
            placeholders.put("room", roomName);
            String message = ChatColor.translateAlternateColorCodes('&',
                    plugin.getMessage("betPlayerLeftBroadcast", placeholders));

            // Enviar mensaje global y sonido a todos los jugadores
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendMessage(message);
                // Añadir sonido para el mensaje global
                p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.0f);
            }

            plugin.getLogger().info("Devueltas " + bettersToRefund.size() + " apuestas en total por salida de " + playerName);
        }
    }

    /**
     * Maneja el caso cuando un jugador abandona la room sin morir.
     * Los apostadores del jugador que queda ganan, los del jugador que se fue pierden.
     */
    public void handlePlayerLeftBetting(String roomName, UUID playerLeftUUID, UUID remainingPlayerUUID) {
        String panelKey = "Apuesta: " + roomName;
        Map<String, BettingBetsDB.BetData> allBets = bettingBetsDB.getAllBets(panelKey);

        // Si no hay apuestas, no hacer nada
        if (allBets == null || allBets.isEmpty()) {
            return;
        }

        Player playerLeft = Bukkit.getPlayer(playerLeftUUID);
        Player remainingPlayer = Bukkit.getPlayer(remainingPlayerUUID);

        if (playerLeft == null || remainingPlayer == null) return;

        String playerLeftName = playerLeft.getName();
        String remainingPlayerName = remainingPlayer.getName();

        // Separar apuestas por jugador al que apostaron
        List<String> betsForPlayerLeft = new ArrayList<>();
        List<String> betsForRemainingPlayer = new ArrayList<>();

        for (Map.Entry<String, BettingBetsDB.BetData> entry : allBets.entrySet()) {
            String betterUUID = entry.getKey();
            BettingBetsDB.BetData betData = entry.getValue();

            if (betData.targetPlayerName != null) {
                // Si apostaron por nombre
                if (betData.targetPlayerName.equalsIgnoreCase(playerLeftName)) {
                    betsForPlayerLeft.add(betterUUID);
                } else if (betData.targetPlayerName.equalsIgnoreCase(remainingPlayerName)) {
                    betsForRemainingPlayer.add(betterUUID);
                }
            } else {
                // Si apostaron por equipo
                int remainingPlayerTeam = -1;
                Zone zone = plugin.getZones().get(roomName);
                if (zone != null) {
                    List<Player> players = new ArrayList<>(zone.getPlayers());
                    for (int i = 0; i < players.size(); i++) {
                        if (players.get(i).getUniqueId().equals(remainingPlayerUUID)) {
                            remainingPlayerTeam = i + 1; // Equipo 1 o 2
                            break;
                        }
                    }
                }

                // Asignar apuesta según equipo
                if (betData.team == remainingPlayerTeam) {
                    betsForRemainingPlayer.add(betterUUID);
                } else {
                    betsForPlayerLeft.add(betterUUID);
                }
            }
        }

        // CASO 1: Hay apostadores para el jugador que se quedó (ganadores)
        if (!betsForRemainingPlayer.isEmpty()) {
            // 1. Primero devolver sus propias apuestas a los ganadores
            for (String winnerUUID : betsForRemainingPlayer) {
                BettingBetsDB.BetData betData = allBets.get(winnerUUID);
                if (betData != null) {
                    Player winner = Bukkit.getPlayer(UUID.fromString(winnerUUID));
                    if (winner != null && winner.isOnline()) {
                        // Devolver apuesta sin lore
                        ItemStack itemToReturn = betData.item.clone();
                        if (itemToReturn.hasItemMeta()) {
                            ItemMeta meta = itemToReturn.getItemMeta();
                            meta.setLore(null);
                            itemToReturn.setItemMeta(meta);
                        }
                        winner.getInventory().addItem(itemToReturn);
                        // Mensaje configurable para ganador cuando otro jugador abandona
                        winner.sendMessage(ChatColor.translateAlternateColorCodes('&',
                                plugin.getMessage("betWonPlayerLeft")));
                        // Sonido para ganador
                        winner.playSound(winner.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);
                    }
                }
            }

            // 2. Distribuir apuestas de perdedores entre ganadores
            if (!betsForPlayerLeft.isEmpty() && !betsForRemainingPlayer.isEmpty()) {
                int totalWinners = betsForRemainingPlayer.size();

                for (String loserUUID : betsForPlayerLeft) {
                    BettingBetsDB.BetData loserBet = allBets.get(loserUUID);
                    if (loserBet != null) {
                        // Notificar al perdedor
                        Player loser = Bukkit.getPlayer(UUID.fromString(loserUUID));
                        if (loser != null && loser.isOnline()) {
                            loser.sendMessage(ChatColor.RED + "Has perdido tu apuesta porque " +
                                    playerLeftName + " abandonó la room.");
                            loser.playSound(loser.getLocation(), Sound.ENTITY_VILLAGER_NO, 1.0f, 0.8f);
                        }

                        // Distribuir ítem a ganadores
                        ItemStack itemToDistribute = cloneWithoutLore(loserBet.item);

                        // Distribuir equitativamente
                        int amountPerWinner = Math.max(1, itemToDistribute.getAmount() / totalWinners);
                        for (String winnerUUID : betsForRemainingPlayer) {
                            Player winner = Bukkit.getPlayer(UUID.fromString(winnerUUID));
                            if (winner != null && winner.isOnline()) {
                                ItemStack winnerItem = itemToDistribute.clone();
                                winnerItem.setAmount(amountPerWinner);
                                winner.getInventory().addItem(winnerItem);
                                winner.sendMessage(ChatColor.GREEN + "Has recibido " + amountPerWinner + " " +
                                        winnerItem.getType().name() + " como recompensa.");
                            }
                        }
                    }
                }
            }
        }
        // CASO 2: Nadie apostó por el jugador que se quedó, pero sí hay apuestas para el que se fue
        else if (!betsForPlayerLeft.isEmpty() && betsForRemainingPlayer.isEmpty()) {
            // Devolver todas las apuestas ya que no hay ganadores
            for (String betterUUID : betsForPlayerLeft) {
                BettingBetsDB.BetData betData = allBets.get(betterUUID);
                Player better = Bukkit.getPlayer(UUID.fromString(betterUUID));
                if (better != null && better.isOnline() && betData != null) {
                    // Devolver apuesta sin lore
                    ItemStack itemToReturn = betData.item.clone();
                    if (itemToReturn.hasItemMeta()) {
                        ItemMeta meta = itemToReturn.getItemMeta();
                        meta.setLore(null);
                        itemToReturn.setItemMeta(meta);
                    }
                    better.getInventory().addItem(itemToReturn);
                    better.sendMessage(ChatColor.YELLOW + "Tu apuesta ha sido devuelta porque " +
                            playerLeftName + " abandonó la room y nadie apostó por el ganador.");
                    better.playSound(better.getLocation(), Sound.ENTITY_ITEM_PICKUP, 1.0f, 1.0f);
                }
            }
        }

        // Limpiar todas las apuestas para esta room
        bettingBetsDB.clearBets(panelKey);

        // Notificar que se han procesado las apuestas
        plugin.getLogger().info("Apuestas procesadas para la room " + roomName + " por salida de " + playerLeftName);
    }

    /**
     * Clona un ítem eliminando su lore
     */
    private ItemStack cloneWithoutLore(ItemStack item) {
        ItemStack clone = item.clone();
        if (clone.hasItemMeta()) {
            ItemMeta meta = clone.getItemMeta();
            meta.setLore(null); // Eliminar todo el lore
            clone.setItemMeta(meta);
        }
        return clone;
    }
}
