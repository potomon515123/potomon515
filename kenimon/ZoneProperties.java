package mp.kenimon;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Clase que maneja las propiedades avanzadas de cada zona
 */
public class ZoneProperties {
    // Propiedades básicas
    private boolean keepInventory = false;
    private boolean combatLog = false;
    private Material barrierMaterial = Material.GLASS;

    // Efectos de poción
    private List<PotionEffectData> potionEffects = new ArrayList<>();

    /**
     * Constructor por defecto con valores predeterminados
     */
    public ZoneProperties() {
        // Valores por defecto definidos en las variables de instancia
    }

    /**
     * Carga propiedades desde la sección de configuración
     */
    public static ZoneProperties fromConfig(ConfigurationSection section) {
        ZoneProperties properties = new ZoneProperties();

        if (section == null) return properties;

        // Cargar propiedades básicas
        properties.setKeepInventory(section.getBoolean("keepInventory", false));
        properties.setCombatLog(section.getBoolean("combatLog", false));

        // Cargar propiedad de no bloques
        properties.setPreventBlockPlacement(section.getBoolean("preventBlockPlacement", false));

        // Cargar material de barrera
        String materialName = section.getString("barrierMaterial", "GLASS");
        try {
            Material material = Material.valueOf(materialName.toUpperCase());
            properties.setBarrierMaterial(material);
        } catch (IllegalArgumentException e) {
            // Material inválido, mantener el valor por defecto
        }

        // Cargar efectos de poción
        ConfigurationSection effectsSection = section.getConfigurationSection("effects");
        if (effectsSection != null) {
            for (String key : effectsSection.getKeys(false)) {
                try {
                    PotionEffectType type = PotionEffectType.getByName(key.toUpperCase());
                    if (type != null) {
                        int level = effectsSection.getInt(key + ".level", 1);
                        boolean ambient = effectsSection.getBoolean(key + ".ambient", true);
                        boolean particles = effectsSection.getBoolean(key + ".particles", true);
                        boolean icon = effectsSection.getBoolean(key + ".icon", true);

                        properties.addPotionEffect(new PotionEffectData(
                                type, level, ambient, particles, icon
                        ));
                    }
                } catch (Exception e) {
                    // Ignorar efecto inválido
                }
            }
        }

        return properties;
    }

    /**
     * Guarda las propiedades en la configuración
     */
    public void saveToConfig(ConfigurationSection section) {
        if (section == null) return;

        // Guardar propiedades básicas
        section.set("keepInventory", keepInventory);
        section.set("combatLog", combatLog);
        section.set("barrierMaterial", barrierMaterial.toString());
        section.set("preventBlockPlacement", preventBlockPlacement);

        // Guardar efectos de poción
        ConfigurationSection effectsSection = section.createSection("effects");
        for (PotionEffectData effect : potionEffects) {
            String key = effect.getType().getName().toLowerCase();
            effectsSection.set(key + ".level", effect.getAmplifier() + 1);
            effectsSection.set(key + ".ambient", effect.isAmbient());
            effectsSection.set(key + ".particles", effect.hasParticles());
            effectsSection.set(key + ".icon", effect.hasIcon());
        }
    }

    /**
     * Crea una copia de estas propiedades
     */
    public ZoneProperties copy() {
        ZoneProperties copy = new ZoneProperties();
        copy.setKeepInventory(this.keepInventory);
        copy.setCombatLog(this.combatLog);
        copy.setBarrierMaterial(this.barrierMaterial);

        for (PotionEffectData effect : this.potionEffects) {
            copy.addPotionEffect(new PotionEffectData(
                    effect.getType(),
                    effect.getAmplifier(),
                    effect.isAmbient(),
                    effect.hasParticles(),
                    effect.hasIcon()
            ));
        }

        return copy;
    }

    // Getters y Setters

    public boolean isKeepInventory() {
        return keepInventory;
    }

    public void setKeepInventory(boolean keepInventory) {
        this.keepInventory = keepInventory;
    }

    public boolean isCombatLog() {
        return combatLog;
    }

    public void setCombatLog(boolean combatLog) {
        this.combatLog = combatLog;
        // Validar compatibilidad: si combatLog está activo, keepInventory no puede estarlo
        if (combatLog && keepInventory) {
            keepInventory = false;
        }
    }

    public Material getBarrierMaterial() {
        return barrierMaterial;
    }

    public void setBarrierMaterial(Material barrierMaterial) {
        if (barrierMaterial != null && barrierMaterial.isBlock()) {
            this.barrierMaterial = barrierMaterial;
        }
    }

    public List<PotionEffectData> getPotionEffects() {
        return new ArrayList<>(potionEffects);
    }

    public void addPotionEffect(PotionEffectData effect) {
        // Remover efecto existente del mismo tipo si existe
        potionEffects.removeIf(e -> e.getType().equals(effect.getType()));
        potionEffects.add(effect);
    }

    public void removePotionEffect(PotionEffectType type) {
        potionEffects.removeIf(e -> e.getType().equals(type));
    }

    public void clearPotionEffects() {
        potionEffects.clear();
    }

    /**
     * Obtiene todos los efectos como PotionEffect para aplicar a jugadores
     */
    public List<PotionEffect> createPotionEffects() {
        List<PotionEffect> effects = new ArrayList<>();
        for (PotionEffectData data : potionEffects) {
            effects.add(new PotionEffect(
                    data.getType(),
                    Integer.MAX_VALUE, // Duración infinita mientras esté en la zona
                    data.getAmplifier(),
                    data.isAmbient(),
                    data.hasParticles(),
                    data.hasIcon()
            ));
        }
        return effects;
    }

    /**
     * Clase para almacenar datos de efectos de poción
     */
    public static class PotionEffectData {
        private final PotionEffectType type;
        private final int amplifier;
        private final boolean ambient;
        private final boolean particles;
        private final boolean icon;

        public PotionEffectData(PotionEffectType type, int level, boolean ambient, boolean particles, boolean icon) {
            this.type = type;
            this.amplifier = level - 1; // Convertir nivel a amplifier (nivel 1 = amplifier 0)
            this.ambient = ambient;
            this.particles = particles;
            this.icon = icon;
        }

        public PotionEffectType getType() {
            return type;
        }

        public int getAmplifier() {
            return amplifier;
        }

        public boolean isAmbient() {
            return ambient;
        }

        public boolean hasParticles() {
            return particles;
        }

        public boolean hasIcon() {
            return icon;
        }
    }

    private boolean preventBlockPlacement = false;

    public boolean isPreventBlockPlacement() {
        return preventBlockPlacement;
    }

    public void setPreventBlockPlacement(boolean preventBlockPlacement) {
        this.preventBlockPlacement = preventBlockPlacement;
    }
}