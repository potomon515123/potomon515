package mp.kenimon;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.inventory.ItemStack;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;

/**
 * Clase centralizada para gestión de base de datos.
 * Reemplaza las múltiples clases de DB del plugin con una implementación unificada.
 */
public class DatabaseManager {
    private static HikariDataSource dataSource;
    private final ZonePlugin plugin;
    private final long CACHE_EXPIRATION_MS = TimeUnit.SECONDS.toMillis(30); // 30 segundos para caché

    // Tablas en la base de datos
    public static final String TABLE_BETTING_BETS = "BettingBets";
    public static final String TABLE_ROOM_KILLS = "RoomKills";
    public static final String TABLE_ROOM_TYPE_STATS = "RoomTypeStats";
    public static final String TABLE_ROOM_RESULTS = "RoomResults";

    // Caché para consultas frecuentes
    private final Map<String, CachedResult<Map<String, BettingBetsDB.BetData>>> betCache = new ConcurrentHashMap<>();
    private final Map<UUID, CachedResult<Integer>> killsCache = new ConcurrentHashMap<>();

    private final Map<String, CachedResult<List<Map.Entry<UUID, Integer>>>> winsStatsCache = new ConcurrentHashMap<>();
    private final Map<String, CachedResult<List<Map.Entry<UUID, Integer>>>> killsStatsCache = new ConcurrentHashMap<>();
    private final Map<String, CachedResult<List<Map.Entry<UUID, Integer>>>> deathsStatsCache = new ConcurrentHashMap<>();
    private final Map<String, CachedResult<Integer>> playerStatsCache = new ConcurrentHashMap<>();

    /**
     * Constructor que inicializa la conexión y las tablas
     */
    public DatabaseManager(ZonePlugin plugin) {
        this.plugin = plugin;
        initializePool();
        initializeTables();
    }

    /**
     * Inicializa el pool de conexiones con HikariCP
     */
    private void initializePool() {
        try {
            // Asegurarse que exista el directorio
            File dataFolder = plugin.getDataFolder();
            if (!dataFolder.exists()) {
                dataFolder.mkdirs();
            }

            // Configurar HikariCP para SQLite
            HikariConfig config = new HikariConfig();
            config.setJdbcUrl("jdbc:sqlite:" + plugin.getDataFolder() + "/zoneplugin.db");
            config.setMaximumPoolSize(10);
            config.setPoolName("ZonePluginPool");

            // Propiedades para evitar fugas de conexiones
            config.setAutoCommit(true);
            config.setConnectionTimeout(30000); // 30 segundos
            config.setIdleTimeout(600000); // 10 minutos
            config.setMaxLifetime(1800000); // 30 minutos

            // Configuración específica para SQLite
            config.addDataSourceProperty("cachePrepStmts", "true");
            config.addDataSourceProperty("prepStmtCacheSize", "250");
            config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");

            dataSource = new HikariDataSource(config);

            plugin.getLogger().info("Pool de conexiones inicializado correctamente");
        } catch (Exception e) {
            plugin.getLogger().severe("Error al inicializar el pool de conexiones: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Inicializa todas las tablas necesarias
     */
    private void initializeTables() {
        try (Connection conn = getConnection()) {
            // Tabla BettingBets
            try (Statement stmt = conn.createStatement()) {
                String sql = "CREATE TABLE IF NOT EXISTS " + TABLE_BETTING_BETS + " (" +
                        "panelKey TEXT NOT NULL," +
                        "playerUUID TEXT NOT NULL," +
                        "slot INTEGER," +
                        "item TEXT," +
                        "team INTEGER DEFAULT -1," +
                        "targetPlayerName TEXT," +
                        "PRIMARY KEY (panelKey, playerUUID)" +
                        ");";
                stmt.execute(sql);

                // Índices para búsquedas rápidas
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_bettingbets_panelkey ON " +
                        TABLE_BETTING_BETS + "(panelKey);");
            }

            // Tabla RoomKills
            try (Statement stmt = conn.createStatement()) {
                String sql = "CREATE TABLE IF NOT EXISTS " + TABLE_ROOM_KILLS + " (" +
                        "uuid TEXT PRIMARY KEY," +
                        "kills INTEGER" +
                        ");";
                stmt.execute(sql);

                // Índice para búsquedas rápidas
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_roomkills_uuid ON " +
                        TABLE_ROOM_KILLS + "(uuid);");
            }

            // Tabla RoomTypeStats
            try (Statement stmt = conn.createStatement()) {
                String sql = "CREATE TABLE IF NOT EXISTS " + TABLE_ROOM_TYPE_STATS + " (" +
                        "uuid TEXT NOT NULL," +
                        "roomType TEXT NOT NULL," +
                        "wins INTEGER DEFAULT 0," +
                        "losses INTEGER DEFAULT 0," +
                        "kills INTEGER DEFAULT 0," +
                        "deaths INTEGER DEFAULT 0," +
                        "PRIMARY KEY (uuid, roomType)" +
                        ");";
                stmt.execute(sql);

                // Índices para búsquedas rápidas
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_roomtypestats_uuid ON " +
                        TABLE_ROOM_TYPE_STATS + "(uuid);");
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_roomtypestats_type ON " +
                        TABLE_ROOM_TYPE_STATS + "(roomType);");
            }

            // Tabla RoomResults
            try (Statement stmt = conn.createStatement()) {
                String sql = "CREATE TABLE IF NOT EXISTS " + TABLE_ROOM_RESULTS + " (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "uuid TEXT NOT NULL," +
                        "roomName TEXT NOT NULL," +
                        "roomType TEXT NOT NULL," +
                        "result TEXT NOT NULL," +
                        "opponentUuid TEXT," +
                        "opponentName TEXT," +
                        "timestamp INTEGER" +
                        ");";
                stmt.execute(sql);

                // Índices para búsquedas rápidas
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_roomresults_uuid ON " +
                        TABLE_ROOM_RESULTS + "(uuid);");
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_roomresults_type ON " +
                        TABLE_ROOM_RESULTS + "(roomType);");
            }

            plugin.getLogger().info("Tablas de base de datos inicializadas correctamente");
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al inicializar tablas: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * BUGFIX: Obtiene una conexión del pool con validaciones NPE mejoradas
     */
    public Connection getConnection() throws SQLException {
        // BUGFIX: Validar que dataSource no sea null
        if (dataSource == null) {
            plugin.getLogger().warning("DataSource es null, reinicializando...");
            initializePool();
            if (dataSource == null) {
                throw new SQLException("No se pudo inicializar el DataSource");
            }
        }
        
        // BUGFIX: Verificar si está cerrado de manera segura
        try {
            if (dataSource.isClosed()) {
                plugin.getLogger().warning("DataSource está cerrado, reinicializando...");
                initializePool();
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Error verificando estado del DataSource: " + e.getMessage());
            initializePool();
        }
        
        // BUGFIX: Intentar obtener conexión con manejo de errores
        try {
            Connection conn = dataSource.getConnection();
            if (conn == null) {
                throw new SQLException("DataSource devolvió conexión null");
            }
            return conn;
        } catch (SQLException e) {
            plugin.getLogger().severe("Error obteniendo conexión: " + e.getMessage());
            throw e;
        }
    }

    /**
     * Cierra el pool de conexiones
     */
    public void closePool() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
            plugin.getLogger().info("Pool de conexiones cerrado correctamente");
        }
    }

    /**
     * Verifica si la conexión está disponible
     */
    public boolean isConnectionValid() {
        try (Connection conn = getConnection()) {
            return conn != null && !conn.isClosed();
        } catch (SQLException e) {
            plugin.getLogger().warning("Error al verificar la conexión: " + e.getMessage());
            return false;
        }
    }

    //-------------------------------------------------------------------------
    // MÉTODOS PARA BETTINGBETS (antes en BettingBetsDB)
    //-------------------------------------------------------------------------

    /**
     * Guarda una apuesta en la base de datos
     */
    public void setBet(String panelKey, String playerUUID, int slot, ItemStack item, int team, String targetPlayerName) {
        String sql = "REPLACE INTO " + TABLE_BETTING_BETS +
                " (panelKey, playerUUID, slot, item, team, targetPlayerName) VALUES (?, ?, ?, ?, ?, ?)";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, panelKey);
            ps.setString(2, playerUUID);
            ps.setInt(3, slot);
            ps.setString(4, serializeItemStack(item));
            ps.setInt(5, team);
            ps.setString(6, targetPlayerName);
            ps.executeUpdate();

            // Invalidar caché para este panel
            betCache.remove(panelKey);
        } catch (SQLException e) {
            plugin.getLogger().severe("Error en setBet: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Método sobrecargado para mantener compatibilidad
     */
    public void setBet(String panelKey, String playerUUID, int slot, ItemStack item) {
        setBet(panelKey, playerUUID, slot, item, -1, null);
    }

    /**
     * Actualiza solo el nombre del jugador objetivo
     */
    public void setTargetPlayerName(String panelKey, String playerUUID, String targetPlayerName) {
        String sql = "UPDATE " + TABLE_BETTING_BETS + " SET targetPlayerName = ? WHERE panelKey = ? AND playerUUID = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, targetPlayerName);
            ps.setString(2, panelKey);
            ps.setString(3, playerUUID);
            ps.executeUpdate();

            // Invalidar caché para este panel
            betCache.remove(panelKey);
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al actualizar targetPlayerName: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Actualiza solo el equipo
     */
    public void setTeam(String panelKey, String playerUUID, int team) {
        String sql = "UPDATE " + TABLE_BETTING_BETS + " SET team = ? WHERE panelKey = ? AND playerUUID = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, team);
            ps.setString(2, panelKey);
            ps.setString(3, playerUUID);
            ps.executeUpdate();

            // Invalidar caché para este panel
            betCache.remove(panelKey);
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al actualizar equipo: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Obtiene una apuesta específica
     */
    public BettingBetsDB.BetData getBet(String panelKey, String playerUUID) {
        String sql = "SELECT slot, item, team, targetPlayerName FROM " + TABLE_BETTING_BETS +
                " WHERE panelKey = ? AND playerUUID = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, panelKey);
            ps.setString(2, playerUUID);

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int slot = rs.getInt("slot");
                    String serializedItem = rs.getString("item");
                    ItemStack item = deserializeItemStack(serializedItem);
                    int team = rs.getInt("team");
                    String targetPlayerName = rs.getString("targetPlayerName");

                    return new BettingBetsDB.BetData(slot, item, team, targetPlayerName);
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al obtener apuesta: " + e.getMessage());
            e.printStackTrace();
        }

        return null;
    }

    /**
     * Obtiene todas las apuestas para un panel con caché
     */
    public Map<String, BettingBetsDB.BetData> getAllBets(String panelKey) {
        // Verificar caché primero
        CachedResult<Map<String, BettingBetsDB.BetData>> cached = betCache.get(panelKey);
        if (cached != null && !cached.isExpired()) {
            return cached.getData();
        }

        Map<String, BettingBetsDB.BetData> bets = new LinkedHashMap<>();
        String sql = "SELECT playerUUID, slot, item, team, targetPlayerName FROM " +
                TABLE_BETTING_BETS + " WHERE panelKey = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, panelKey);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String playerUUID = rs.getString("playerUUID");
                    int slot = rs.getInt("slot");
                    String serializedItem = rs.getString("item");
                    ItemStack item = deserializeItemStack(serializedItem);
                    int team = rs.getInt("team");
                    String targetPlayerName = rs.getString("targetPlayerName");

                    bets.put(playerUUID, new BettingBetsDB.BetData(slot, item, team, targetPlayerName));
                }
            }

            // Guardar en caché
            betCache.put(panelKey, new CachedResult<>(bets, CACHE_EXPIRATION_MS));
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al obtener todas las apuestas: " + e.getMessage());
            e.printStackTrace();
        }

        return bets;
    }

    /**
     * Obtiene todas las apuestas para un equipo específico
     */
    public Map<String, BettingBetsDB.BetData> getBetsByTeam(String panelKey, int team) {
        Map<String, BettingBetsDB.BetData> bets = new LinkedHashMap<>();
        String sql = "SELECT playerUUID, slot, item, targetPlayerName FROM " +
                TABLE_BETTING_BETS + " WHERE panelKey = ? AND team = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, panelKey);
            ps.setInt(2, team);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String playerUUID = rs.getString("playerUUID");
                    int slot = rs.getInt("slot");
                    String serializedItem = rs.getString("item");
                    ItemStack item = deserializeItemStack(serializedItem);
                    String targetPlayerName = rs.getString("targetPlayerName");

                    bets.put(playerUUID, new BettingBetsDB.BetData(slot, item, team, targetPlayerName));
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al obtener apuestas por equipo: " + e.getMessage());
            e.printStackTrace();
        }

        return bets;
    }

    /**
     * Obtiene todas las apuestas por nombre de jugador
     */
    public Map<String, BettingBetsDB.BetData> getBetsByPlayerName(String panelKey, String targetPlayerName) {
        Map<String, BettingBetsDB.BetData> bets = new LinkedHashMap<>();
        String sql = "SELECT playerUUID, slot, item, team FROM " +
                TABLE_BETTING_BETS + " WHERE panelKey = ? AND targetPlayerName = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, panelKey);
            ps.setString(2, targetPlayerName);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String playerUUID = rs.getString("playerUUID");
                    int slot = rs.getInt("slot");
                    String serializedItem = rs.getString("item");
                    ItemStack item = deserializeItemStack(serializedItem);
                    int team = rs.getInt("team");

                    bets.put(playerUUID, new BettingBetsDB.BetData(slot, item, team, targetPlayerName));
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al obtener apuestas por nombre de jugador: " + e.getMessage());
            e.printStackTrace();
        }

        return bets;
    }

    /**
     * Elimina una apuesta específica
     */
    public void removeBet(String panelKey, String playerUUID) {
        String sql = "DELETE FROM " + TABLE_BETTING_BETS + " WHERE panelKey = ? AND playerUUID = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, panelKey);
            ps.setString(2, playerUUID);
            ps.executeUpdate();

            // Invalidar caché para este panel
            betCache.remove(panelKey);
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al eliminar apuesta: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Elimina todas las apuestas de un panel
     */
    public void clearBets(String panelKey) {
        String sql = "DELETE FROM " + TABLE_BETTING_BETS + " WHERE panelKey = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, panelKey);
            ps.executeUpdate();

            // Invalidar caché para este panel
            betCache.remove(panelKey);
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al limpiar apuestas: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Verifica si hay apuestas en una sala
     */
    public boolean hasBets(String panelKey) {
        String sql = "SELECT COUNT(*) FROM " + TABLE_BETTING_BETS + " WHERE panelKey = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, panelKey);

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1) > 0;
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al verificar si hay apuestas: " + e.getMessage());
            e.printStackTrace();
        }

        return false;
    }

    //-------------------------------------------------------------------------
    // MÉTODOS PARA ROOMKILLS (antes en RoomKillsDB)
    //-------------------------------------------------------------------------

    /**
     * Obtiene el número de kills de un jugador
     */
    public int getKills(UUID uuid) {
        if (uuid == null) return 0;

        // Verificar caché primero
        CachedResult<Integer> cached = killsCache.get(uuid);
        if (cached != null && !cached.isExpired()) {
            return cached.getData();
        }

        String sql = "SELECT kills FROM " + TABLE_ROOM_KILLS + " WHERE uuid = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int kills = rs.getInt("kills");
                    // Guardar en caché
                    killsCache.put(uuid, new CachedResult<>(kills, CACHE_EXPIRATION_MS));
                    return kills;
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al obtener kills: " + e.getMessage());
            e.printStackTrace();
        }

        return 0;
    }

    /**
     * BUGFIX: Añade una kill a un jugador con manejo mejorado de transacciones
     */
    public void addKill(UUID uuid) {
        if (uuid == null) return;

        Connection conn = null;
        try {
            conn = getConnection();
            conn.setAutoCommit(false);

            int currentKills = getKills(uuid);
            int newKills = currentKills + 1;

            String sql = "REPLACE INTO " + TABLE_ROOM_KILLS + " (uuid, kills) VALUES (?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setInt(2, newKills);
                ps.executeUpdate();
            }

            conn.commit();

            // Actualizar caché
            killsCache.put(uuid, new CachedResult<>(newKills, CACHE_EXPIRATION_MS));
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al agregar kill: " + e.getMessage());
            e.printStackTrace();
            
            // BUGFIX: Rollback en caso de error
            if (conn != null) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackEx) {
                    plugin.getLogger().severe("Error en rollback: " + rollbackEx.getMessage());
                }
            }
        } finally {
            // BUGFIX: Asegurar que la conexión se cierre correctamente
            if (conn != null) {
                try {
                    conn.setAutoCommit(true); // Restaurar autocommit
                    conn.close();
                } catch (SQLException closeEx) {
                    plugin.getLogger().warning("Error cerrando conexión: " + closeEx.getMessage());
                }
            }
        }
    }

    /**
     * Obtiene todas las kills de todos los jugadores
     */
    public Map<UUID, Integer> getAllKills() {
        Map<UUID, Integer> kills = new HashMap<>();
        String sql = "SELECT uuid, kills FROM " + TABLE_ROOM_KILLS;

        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {

            while (rs.next()) {
                try {
                    UUID uuid = UUID.fromString(rs.getString("uuid"));
                    int killCount = rs.getInt("kills");
                    kills.put(uuid, killCount);

                    // Actualizar caché individual
                    killsCache.put(uuid, new CachedResult<>(killCount, CACHE_EXPIRATION_MS));
                } catch (IllegalArgumentException e) {
                    plugin.getLogger().warning("UUID inválido en base de datos: " + rs.getString("uuid"));
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al obtener todas las kills: " + e.getMessage());
            e.printStackTrace();
        }

        return kills;
    }

    //-------------------------------------------------------------------------
    // MÉTODOS PARA ROOM STATS (antes en RoomStatsDB)
    //-------------------------------------------------------------------------

    /**
     * Registra un resultado de combate en una sala
     */
    public void recordRoomResult(UUID playerUUID, String roomName, String roomType,
                                 boolean isWin, UUID opponentUUID, String opponentName) {
        if (playerUUID == null) return;

        // Registrar el resultado en RoomResults
        String sql = "INSERT INTO " + TABLE_ROOM_RESULTS +
                " (uuid, roomName, roomType, result, opponentUuid, opponentName, timestamp) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, playerUUID.toString());
            ps.setString(2, roomName);
            ps.setString(3, roomType);
            ps.setString(4, isWin ? "win" : "loss");
            ps.setString(5, opponentUUID != null ? opponentUUID.toString() : null);
            ps.setString(6, opponentName);
            ps.setLong(7, System.currentTimeMillis());
            ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al registrar resultado: " + e.getMessage());
            e.printStackTrace();
        }

        // Actualizar estadísticas acumuladas
        updateTypeStats(playerUUID, roomType, isWin);

        // Invalidar caché relacionada
        String cacheKey = roomType + "_wins_" + playerUUID;
        playerStatsCache.remove(cacheKey);
        cacheKey = roomType + "_top_wins";
        winsStatsCache.remove(cacheKey);
    }

    /**
     * BUGFIX: Actualiza las estadísticas por tipo de sala con transacciones mejoradas
     */
    private void updateTypeStats(UUID playerUUID, String roomType, boolean isWin) {
        if (playerUUID == null || roomType == null) return;

        Connection conn = null;
        try {
            conn = getConnection();
            conn.setAutoCommit(false);
            
            // Primero verificar si ya existe una entrada para este jugador y tipo
            String checkSql = "SELECT * FROM " + TABLE_ROOM_TYPE_STATS +
                    " WHERE uuid = ? AND roomType = ?";

            boolean exists = false;
            try (PreparedStatement check = conn.prepareStatement(checkSql)) {
                check.setString(1, playerUUID.toString());
                check.setString(2, roomType);

                try (ResultSet rs = check.executeQuery()) {
                    exists = rs.next();
                }
            }

            if (exists) {
                // Actualizar entrada existente
                String updateSql = "UPDATE " + TABLE_ROOM_TYPE_STATS + " SET " +
                        (isWin ? "wins = wins + 1" : "losses = losses + 1") +
                        " WHERE uuid = ? AND roomType = ?";

                try (PreparedStatement update = conn.prepareStatement(updateSql)) {
                    update.setString(1, playerUUID.toString());
                    update.setString(2, roomType);
                    update.executeUpdate();
                }
            } else {
                // Crear nueva entrada
                String insertSql = "INSERT INTO " + TABLE_ROOM_TYPE_STATS +
                        " (uuid, roomType, wins, losses) VALUES (?, ?, ?, ?)";

                try (PreparedStatement insert = conn.prepareStatement(insertSql)) {
                    insert.setString(1, playerUUID.toString());
                    insert.setString(2, roomType);
                    insert.setInt(3, isWin ? 1 : 0);
                    insert.setInt(4, isWin ? 0 : 1);
                    insert.executeUpdate();
                }
            }
            
            conn.commit();
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al actualizar estadísticas por tipo: " + e.getMessage());
            e.printStackTrace();
            
            // BUGFIX: Rollback en caso de error
            if (conn != null) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackEx) {
                    plugin.getLogger().severe("Error en rollback de updateTypeStats: " + rollbackEx.getMessage());
                }
            }
        } finally {
            // BUGFIX: Asegurar que la conexión se cierre correctamente
            if (conn != null) {
                try {
                    conn.setAutoCommit(true); // Restaurar autocommit
                    conn.close();
                } catch (SQLException closeEx) {
                    plugin.getLogger().warning("Error cerrando conexión en updateTypeStats: " + closeEx.getMessage());
                }
            }
        }
    }

    /**
     * Registra una kill en una room específica
     */
    public void recordKill(UUID killerUUID, String roomType) {
        if (killerUUID == null) return;

        try (Connection conn = getConnection()) {
            // Primero verificar si ya existe una entrada para este jugador y tipo
            String checkSql = "SELECT * FROM " + TABLE_ROOM_TYPE_STATS +
                    " WHERE uuid = ? AND roomType = ?";

            try (PreparedStatement check = conn.prepareStatement(checkSql)) {
                check.setString(1, killerUUID.toString());
                check.setString(2, roomType);

                boolean exists = false;
                try (ResultSet rs = check.executeQuery()) {
                    exists = rs.next();
                }

                if (exists) {
                    // Actualizar entrada existente
                    String updateSql = "UPDATE " + TABLE_ROOM_TYPE_STATS +
                            " SET kills = kills + 1 WHERE uuid = ? AND roomType = ?";

                    try (PreparedStatement update = conn.prepareStatement(updateSql)) {
                        update.setString(1, killerUUID.toString());
                        update.setString(2, roomType);
                        update.executeUpdate();
                    }
                } else {
                    // Crear nueva entrada
                    String insertSql = "INSERT INTO " + TABLE_ROOM_TYPE_STATS +
                            " (uuid, roomType, kills, deaths) VALUES (?, ?, 1, 0)";

                    try (PreparedStatement insert = conn.prepareStatement(insertSql)) {
                        insert.setString(1, killerUUID.toString());
                        insert.setString(2, roomType);
                        insert.executeUpdate();
                    }
                }
            }

            // Invalidar caché
            String cacheKey = roomType + "_kills_" + killerUUID;
            playerStatsCache.remove(cacheKey);
            killsStatsCache.remove(roomType + "_" + 10);
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al registrar kill: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Registra una muerte en una room específica
     */
    public void recordDeath(UUID victimUUID, String roomType) {
        if (victimUUID == null) return;

        try (Connection conn = getConnection()) {
            // Primero verificar si ya existe una entrada para este jugador y tipo
            String checkSql = "SELECT * FROM " + TABLE_ROOM_TYPE_STATS +
                    " WHERE uuid = ? AND roomType = ?";

            try (PreparedStatement check = conn.prepareStatement(checkSql)) {
                check.setString(1, victimUUID.toString());
                check.setString(2, roomType);

                boolean exists = false;
                try (ResultSet rs = check.executeQuery()) {
                    exists = rs.next();
                }

                if (exists) {
                    // Actualizar entrada existente
                    String updateSql = "UPDATE " + TABLE_ROOM_TYPE_STATS +
                            " SET deaths = deaths + 1 WHERE uuid = ? AND roomType = ?";

                    try (PreparedStatement update = conn.prepareStatement(updateSql)) {
                        update.setString(1, victimUUID.toString());
                        update.setString(2, roomType);
                        update.executeUpdate();
                    }
                } else {
                    // Crear nueva entrada
                    String insertSql = "INSERT INTO " + TABLE_ROOM_TYPE_STATS +
                            " (uuid, roomType, kills, deaths) VALUES (?, ?, 0, 1)";

                    try (PreparedStatement insert = conn.prepareStatement(insertSql)) {
                        insert.setString(1, victimUUID.toString());
                        insert.setString(2, roomType);
                        insert.executeUpdate();
                    }
                }
            }

            // Invalidar caché
            String cacheKey = roomType + "_deaths_" + victimUUID;
            playerStatsCache.remove(cacheKey);
            cacheKey = roomType + "_10";
            deathsStatsCache.remove(cacheKey);
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al registrar muerte: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Obtiene el número de victorias de un jugador en un tipo de room
     */
    public int getWins(UUID playerUUID, String roomType) {
        if (playerUUID == null) return 0;

        String cacheKey = roomType + "_wins_" + playerUUID;
        CachedResult<Integer> cached = playerStatsCache.get(cacheKey);
        if (cached != null && !cached.isExpired()) {
            return cached.getData();
        }

        String sql = "SELECT wins FROM " + TABLE_ROOM_TYPE_STATS +
                " WHERE uuid = ? AND roomType = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, playerUUID.toString());
            ps.setString(2, roomType);

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int wins = rs.getInt("wins");
                    // Guardar en caché
                    playerStatsCache.put(cacheKey, new CachedResult<>(wins, CACHE_EXPIRATION_MS));
                    return wins;
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al obtener victorias: " + e.getMessage());
            logStackTrace(e);
        }

        return 0;
    }

    /**
     * Obtiene el número de derrotas de un jugador en un tipo de room
     */
    public int getLosses(UUID playerUUID, String roomType) {
        if (playerUUID == null) return 0;

        String sql = "SELECT losses FROM " + TABLE_ROOM_TYPE_STATS +
                " WHERE uuid = ? AND roomType = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, playerUUID.toString());
            ps.setString(2, roomType);

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("losses");
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al obtener derrotas: " + e.getMessage());
            e.printStackTrace();
        }

        return 0;
    }

    /**
     * Obtiene el número de kills de un jugador en un tipo de room
     */
    public int getKills(UUID playerUUID, String roomType) {
        if (playerUUID == null) return 0;

        String sql = "SELECT kills FROM " + TABLE_ROOM_TYPE_STATS +
                " WHERE uuid = ? AND roomType = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, playerUUID.toString());
            ps.setString(2, roomType);

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("kills");
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al obtener kills: " + e.getMessage());
            e.printStackTrace();
        }

        return 0;
    }

    /**
     * Obtiene el número de muertes de un jugador en un tipo de room
     */
    public int getDeaths(UUID playerUUID, String roomType) {
        if (playerUUID == null) return 0;

        String sql = "SELECT deaths FROM " + TABLE_ROOM_TYPE_STATS +
                " WHERE uuid = ? AND roomType = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, playerUUID.toString());
            ps.setString(2, roomType);

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("deaths");
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al obtener muertes: " + e.getMessage());
            e.printStackTrace();
        }

        return 0;
    }

    /**
     * Obtiene el ranking de victorias para un tipo específico de room
     */
    public List<Map.Entry<UUID, Integer>> getTopWins(String roomType, int limit) {
        String cacheKey = roomType + "_" + limit;
        CachedResult<List<Map.Entry<UUID, Integer>>> cached = winsStatsCache.get(cacheKey);
        if (cached != null && !cached.isExpired()) {
            return cached.getData();
        }

        List<Map.Entry<UUID, Integer>> result = new ArrayList<>();
        String sql = "SELECT uuid, wins FROM " + TABLE_ROOM_TYPE_STATS +
                " WHERE roomType = ? ORDER BY wins DESC LIMIT ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, roomType);
            ps.setInt(2, limit);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    try {
                        UUID uuid = UUID.fromString(rs.getString("uuid"));
                        int wins = rs.getInt("wins");
                        result.add(new AbstractMap.SimpleEntry<>(uuid, wins));
                    } catch (IllegalArgumentException e) {
                        plugin.getLogger().warning("UUID inválido en base de datos: " + rs.getString("uuid"));
                    }
                }
            }

            // Guardar en caché (sin usar topStatsCache)
            winsStatsCache.put(cacheKey, new CachedResult<>(result, CACHE_EXPIRATION_MS));
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al obtener ranking de victorias: " + e.getMessage());
            logStackTrace(e); // Usar el método de logging mejorado
        }

        return result;
    }

    /**
     * Obtiene el ranking de kills para un tipo específico de room
     */
    public List<Map.Entry<UUID, Integer>> getTopKills(String roomType, int limit) {
        String cacheKey = roomType + "_" + limit;
        CachedResult<List<Map.Entry<UUID, Integer>>> cached = killsStatsCache.get(cacheKey);
        if (cached != null && !cached.isExpired()) {
            return cached.getData();
        }

        List<Map.Entry<UUID, Integer>> result = new ArrayList<>();
        String sql = "SELECT uuid, kills FROM " + TABLE_ROOM_TYPE_STATS +
                " WHERE roomType = ? ORDER BY kills DESC LIMIT ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, roomType);
            ps.setInt(2, limit);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    try {
                        UUID uuid = UUID.fromString(rs.getString("uuid"));
                        int kills = rs.getInt("kills");
                        result.add(new AbstractMap.SimpleEntry<>(uuid, kills));
                    } catch (IllegalArgumentException e) {
                        plugin.getLogger().warning("UUID inválido en base de datos: " + rs.getString("uuid"));
                    }
                }
            }

            // Guardar en caché
            killsStatsCache.put(cacheKey, new CachedResult<>(result, CACHE_EXPIRATION_MS));
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al obtener ranking de kills: " + e.getMessage());
            logStackTrace(e);
        }

        return result;
    }

    /**
     * Obtiene el ranking de muertes para un tipo específico de room
     */
    public List<Map.Entry<UUID, Integer>> getTopDeaths(String roomType, int limit) {
        String cacheKey = roomType + "_" + limit;
        CachedResult<List<Map.Entry<UUID, Integer>>> cached = deathsStatsCache.get(cacheKey);
        if (cached != null && !cached.isExpired()) {
            return cached.getData();
        }

        List<Map.Entry<UUID, Integer>> result = new ArrayList<>();
        String sql = "SELECT uuid, deaths FROM " + TABLE_ROOM_TYPE_STATS +
                " WHERE roomType = ? ORDER BY deaths DESC LIMIT ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, roomType);
            ps.setInt(2, limit);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    try {
                        UUID uuid = UUID.fromString(rs.getString("uuid"));
                        int deaths = rs.getInt("deaths");
                        result.add(new AbstractMap.SimpleEntry<>(uuid, deaths));
                    } catch (IllegalArgumentException e) {
                        plugin.getLogger().warning("UUID inválido en base de datos: " + rs.getString("uuid"));
                    }
                }
            }

            // Guardar en caché
            deathsStatsCache.put(cacheKey, new CachedResult<>(result, CACHE_EXPIRATION_MS));
        } catch (SQLException e) {
            plugin.getLogger().severe("Error al obtener ranking de muertes: " + e.getMessage());
            logStackTrace(e);
        }

        return result;
    }

    //-------------------------------------------------------------------------
    // MÉTODOS DE UTILIDAD
    //-------------------------------------------------------------------------

    /**
     * Serializa un ItemStack a un string
     */
    public static String serializeItemStack(ItemStack item) {
        if (item == null) {
            return "";
        }

        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
             BukkitObjectOutputStream dataOutput = new BukkitObjectOutputStream(outputStream)) {

            dataOutput.writeObject(item);
            return Base64.getEncoder().encodeToString(outputStream.toByteArray());
        } catch (Exception e) {
            e.printStackTrace();
            return "";
        }
    }

    /**
     * Deserializa un string a un ItemStack
     */
    public static ItemStack deserializeItemStack(String serialized) {
        if (serialized == null || serialized.isEmpty()) {
            return null;
        }

        try (ByteArrayInputStream inputStream = new ByteArrayInputStream(Base64.getDecoder().decode(serialized));
             BukkitObjectInputStream dataInput = new BukkitObjectInputStream(inputStream)) {

            return (ItemStack) dataInput.readObject();
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    /**
     * Clase para almacenar resultados en caché con tiempo de expiración
     */
    private static class CachedResult<T> {
        private final T data;
        private final long expirationTime;

        public CachedResult(T data, long expirationDurationMs) {
            this.data = data;
            this.expirationTime = System.currentTimeMillis() + expirationDurationMs;
        }

        public T getData() {
            return data;
        }

        public boolean isExpired() {
            return System.currentTimeMillis() > expirationTime;
        }
    }

    /**
     * Registra el stack trace de una excepción de manera estructurada
     */
    private void logStackTrace(Exception e) {
        plugin.getLogger().severe("Stack trace completo: ");
        for (StackTraceElement element : e.getStackTrace()) {
            plugin.getLogger().severe("  " + element.toString());
        }
    }

    /**
     * BUGFIX: Método helper para manejar transacciones de manera segura
     */
    private void executeWithTransaction(TransactionCallback callback, String operationName) {
        Connection conn = null;
        try {
            conn = getConnection();
            conn.setAutoCommit(false);
            
            callback.execute(conn);
            
            conn.commit();
        } catch (SQLException e) {
            plugin.getLogger().severe("Error en " + operationName + ": " + e.getMessage());
            e.printStackTrace();
            
            if (conn != null) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackEx) {
                    plugin.getLogger().severe("Error en rollback de " + operationName + ": " + rollbackEx.getMessage());
                }
            }
        } finally {
            if (conn != null) {
                try {
                    conn.setAutoCommit(true);
                    conn.close();
                } catch (SQLException closeEx) {
                    plugin.getLogger().warning("Error cerrando conexión en " + operationName + ": " + closeEx.getMessage());
                }
            }
        }
    }

    /**
     * BUGFIX: Interface funcional para callbacks de transacciones
     */
    @FunctionalInterface
    private interface TransactionCallback {
        void execute(Connection conn) throws SQLException;
    }
}