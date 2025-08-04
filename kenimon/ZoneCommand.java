package mp.kenimon;

import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;

public class ZoneCommand implements CommandExecutor {
    private final ZonePlugin plugin;

    public ZoneCommand(ZonePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        // BUGFIX: Validaciones NPE y permisos
        if (sender == null || command == null || args == null) {
            return true;
        }
        
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            // BUGFIX: Verificar permisos antes de recargar
            if (!sender.hasPermission("zoneplugin.admin")) {
                sender.sendMessage(ChatColor.RED + "No tienes permisos para ejecutar este comando.");
                return true;
            }
            
            try {
                plugin.reloadPluginConfig();
                sender.sendMessage(ChatColor.GREEN + "Configuración recargada correctamente.");
            } catch (Exception e) {
                sender.sendMessage(ChatColor.RED + "Error recargando configuración: " + e.getMessage());
                if (plugin != null) {
                    plugin.getLogger().warning("Error en reload: " + e.getMessage());
                }
            }
            return true;
        }
        
        // BUGFIX: Mostrar ayuda con información de permisos
        sender.sendMessage(ChatColor.YELLOW + "Uso: /zoneplugin reload");
        if (!sender.hasPermission("zoneplugin.admin")) {
            sender.sendMessage(ChatColor.RED + "Requiere permiso: zoneplugin.admin");
        }
        return true;
    }
}
