package mp.kenimon;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.io.File;

/**
 * FUNCIONALIDAD OBSOLETA: Esta clase duplica la funcionalidad de DatabaseManager
 * BUGFIX: Marcar como deprecada y redirigir a DatabaseManager
 * @deprecated Use DatabaseManager instead
 */
@Deprecated
public class BettingBetsDBConnectionManager {
    private static HikariDataSource dataSource;
    private final ZonePlugin plugin;

    public BettingBetsDBConnectionManager(ZonePlugin plugin) {
        this.plugin = plugin;
        // BUGFIX: Advertir que esta clase está obsoleta
        plugin.getLogger().warning("BettingBetsDBConnectionManager está obsoleto. Use DatabaseManager en su lugar.");
        initializePool();
    }

    private void initializePool() {
        try {
            // Asegurarse que exista el directorio
            File dataFolder = plugin.getDataFolder();
            if (!dataFolder.exists()) {
                dataFolder.mkdirs();
            }

            // Configurar HikariCP para SQLite
            HikariConfig config = new HikariConfig();
            config.setJdbcUrl("jdbc:sqlite:" + plugin.getDataFolder() + "/bettingBets.db");
            config.setMaximumPoolSize(10); // Ajustar según las necesidades del servidor
            config.setPoolName("ZonePluginPool");

            // Propiedades para evitar fugas de conexiones
            config.setAutoCommit(true);
            config.setConnectionTimeout(30000); // 30 segundos
            config.setIdleTimeout(600000); // 10 minutos
            config.setMaxLifetime(1800000); // 30 minutos

            dataSource = new HikariDataSource(config);

            plugin.getLogger().info("Pool de conexiones inicializado correctamente");
        } catch (Exception e) {
            plugin.getLogger().severe("Error al inicializar el pool de conexiones: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * BUGFIX: Redirigir a DatabaseManager para evitar duplicación
     * @deprecated Use plugin.getDatabaseManager().getConnection() instead
     */
    @Deprecated
    public Connection getConnection() throws SQLException {
        // BUGFIX: Redirigir al DatabaseManager centralizado si está disponible
        if (plugin.getDatabaseManager() != null) {
            plugin.getLogger().warning("Usando DatabaseManager en lugar de BettingBetsDBConnectionManager obsoleto");
            return plugin.getDatabaseManager().getConnection();
        }
        
        // Fallback al método original si DatabaseManager no está disponible
        if (dataSource == null || dataSource.isClosed()) {
            initializePool();
        }
        return dataSource.getConnection();
    }

    public void closePool() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
            plugin.getLogger().info("Pool de conexiones cerrado correctamente");
        }
    }
}
