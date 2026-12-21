package ru.bekon.temperature;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Parsed snapshot of config.yml. Every value is editable in the config file.
 */
public final class TemperatureConfig {

    public record HeatSource(String name, boolean enabled, double radius, double warmth,
                             Set<Material> blocks, boolean mustBeLit) {
    }

    public record EffectRule(double below, String effect, int amplifier) {
    }

    public record StateDisplay(String color, String text) {
    }

    // settings
    public final int updateIntervalTicks;
    public final boolean ignoreCreative;
    public final boolean ignoreSpectator;
    public final String ignorePermission;
    public final Set<String> disabledWorlds;

    // temperature
    public final double startTemperature;
    public final double normalTemperature;
    public final double minTemperature;
    public final double maxTemperature;

    // cooling
    public final double coolingPerSecond;
    public final double waterMultiplier;
    public final double powderSnowMultiplier;
    public final double rainMultiplier;
    public final double nightMultiplier;
    public final double freezingEffectPerLevel;
    public final boolean biomeEnabled;
    public final double biomeColdBelow;
    public final double biomeColdMultiplier;
    public final double biomeTemperateMultiplier;
    public final double biomeHotAbove;
    public final double biomeHotMultiplier;
    public final Map<String, Double> biomeCustom;

    // warming
    public final double warmingPerSecond;
    public final List<HeatSource> heatSources;

    // armor
    public final boolean armorEnabled;
    public final Map<String, Double> armorMultipliers;

    // states
    public final double coldBelow;
    public final double freezingBelow;

    // effects
    public final int effectsDurationTicks;
    public final List<EffectRule> effectRules;

    // damage
    public final boolean damageEnabled;
    public final double damageBelow;
    public final double damageAmount;
    public final int damageIntervalSeconds;

    // death
    public final boolean deathEnabled;

    // display
    public final boolean displayEnabled;
    public final int displayIntervalTicks;
    public final int displayDecimals;
    public final String displayFormat;
    public final Map<String, StateDisplay> stateDisplay;

    // messages
    public final String msgPrefix;
    public final Map<String, String> messages;
    public final List<String> helpLines;

    public TemperatureConfig(FileConfiguration c) {
        // settings
        updateIntervalTicks = Math.max(1, c.getInt("settings.update-interval-ticks", 20));
        ignoreCreative = c.getBoolean("settings.ignore-creative", true);
        ignoreSpectator = c.getBoolean("settings.ignore-spectator", true);
        ignorePermission = c.getString("settings.ignore-permission", "temperature.bypass");
        Set<String> worlds = new HashSet<>();
        for (String w : c.getStringList("settings.disabled-worlds")) {
            worlds.add(w.toLowerCase(Locale.ROOT));
        }
        disabledWorlds = Collections.unmodifiableSet(worlds);

        // temperature
        startTemperature = c.getDouble("temperature.start", 36.6);
        normalTemperature = c.getDouble("temperature.normal", 36.6);
        minTemperature = c.getDouble("temperature.min", 20.0);
        maxTemperature = c.getDouble("temperature.max", 38.0);

        // cooling
        coolingPerSecond = c.getDouble("cooling.per-second", 0.10);
        waterMultiplier = c.getDouble("cooling.water-multiplier", 3.0);
        powderSnowMultiplier = c.getDouble("cooling.powder-snow-multiplier", 2.0);
        rainMultiplier = c.getDouble("cooling.rain-multiplier", 1.5);
        nightMultiplier = c.getDouble("cooling.night-multiplier", 1.3);
        freezingEffectPerLevel = c.getDouble("cooling.freezing-effect-per-level", 0.15);
        biomeEnabled = c.getBoolean("cooling.biome.enabled", true);
        biomeColdBelow = c.getDouble("cooling.biome.cold-below", 0.15);
        biomeColdMultiplier = c.getDouble("cooling.biome.cold-multiplier", 2.0);
        biomeTemperateMultiplier = c.getDouble("cooling.biome.temperate-multiplier", 1.0);
        biomeHotAbove = c.getDouble("cooling.biome.hot-above", 1.0);
        biomeHotMultiplier = c.getDouble("cooling.biome.hot-multiplier", 0.5);
        Map<String, Double> custom = new HashMap<>();
        ConfigurationSection customSection = c.getConfigurationSection("cooling.biome.custom");
        if (customSection != null) {
            for (String key : customSection.getKeys(false)) {
                custom.put(key.toLowerCase(Locale.ROOT), customSection.getDouble(key, 1.0));
            }
        }
        biomeCustom = Collections.unmodifiableMap(custom);

        // warming + heat sources
        warmingPerSecond = c.getDouble("warming.per-second", 1.0);
        List<HeatSource> sources = new ArrayList<>();
        ConfigurationSection heatSection = c.getConfigurationSection("heat-sources");
        if (heatSection != null) {
            for (String key : heatSection.getKeys(false)) {
                ConfigurationSection s = heatSection.getConfigurationSection(key);
                if (s == null) continue;
                Set<Material> blocks = EnumSet.noneOf(Material.class);
                for (String blockName : s.getStringList("blocks")) {
                    Material material = Material.matchMaterial(blockName);
                    if (material != null && material.isBlock()) {
                        blocks.add(material);
                    }
                }
                if (blocks.isEmpty()) continue;
                sources.add(new HeatSource(
                        key,
                        s.getBoolean("enabled", true),
                        s.getDouble("radius", 5.0),
                        s.getDouble("warmth", 1.0),
                        Collections.unmodifiableSet(blocks),
                        s.getBoolean("must-be-lit", false)));
            }
        }
        heatSources = Collections.unmodifiableList(sources);

        // armor
        armorEnabled = c.getBoolean("armor.enabled", true);
        Map<String, Double> armor = new HashMap<>();
        ConfigurationSection armorSection = c.getConfigurationSection("armor.multipliers");
        if (armorSection != null) {
            for (String key : armorSection.getKeys(false)) {
                armor.put(key.toUpperCase(Locale.ROOT), armorSection.getDouble(key, 1.0));
            }
        }
        armorMultipliers = Collections.unmodifiableMap(armor);

        // states
        coldBelow = c.getDouble("states.cold-below", 36.0);
        freezingBelow = c.getDouble("states.freezing-below", 34.0);

        // effects
        effectsDurationTicks = Math.max(1, c.getInt("effects.duration-ticks", 60));
        List<EffectRule> rules = new ArrayList<>();
        for (Map<?, ?> map : c.getMapList("effects.list")) {
            Object below = map.get("below");
            Object effect = map.get("effect");
            Object amplifier = map.get("amplifier");
            if (!(below instanceof Number) || !(effect instanceof String)) continue;
            int amp = amplifier instanceof Number number ? Math.max(0, number.intValue()) : 0;
            rules.add(new EffectRule(((Number) below).doubleValue(), ((String) effect).trim().toLowerCase(Locale.ROOT), amp));
        }
        // Ascending amplifier so the strongest rule is applied last and overrides weaker ones.
        rules.sort(Comparator.comparingInt(EffectRule::amplifier));
        effectRules = Collections.unmodifiableList(rules);

        // damage
        damageEnabled = c.getBoolean("damage.enabled", true);
        damageBelow = c.getDouble("damage.below", 33.0);
        damageAmount = c.getDouble("damage.amount", 1.0);
        damageIntervalSeconds = Math.max(1, c.getInt("damage.interval-seconds", 4));

        // death
        deathEnabled = c.getBoolean("death.enabled", true);

        // display
        displayEnabled = c.getBoolean("display.enabled", true);
        displayIntervalTicks = Math.max(0, c.getInt("display.action-bar-interval-ticks", 10));
        displayDecimals = Math.max(0, Math.min(4, c.getInt("display.decimals", 1)));
        displayFormat = c.getString("display.format", "%state_color%%temp%°C");
        Map<String, StateDisplay> states = new HashMap<>();
        for (String key : new String[]{"normal", "cold", "freezing"}) {
            String color = c.getString("display.states." + key + ".color", "&f");
            String text = c.getString("display.states." + key + ".text", key);
            states.put(key, new StateDisplay(color, text));
        }
        stateDisplay = Collections.unmodifiableMap(states);

        // messages
        msgPrefix = c.getString("messages.prefix", "&8[&bТемпература&8] &r");
        Map<String, String> msgs = new HashMap<>();
        ConfigurationSection msgSection = c.getConfigurationSection("messages");
        if (msgSection != null) {
            for (String key : msgSection.getKeys(false)) {
                String value = msgSection.getString(key);
                if (value != null) msgs.put(key, value);
            }
        }
        messages = Collections.unmodifiableMap(msgs);
        helpLines = Collections.unmodifiableList(new ArrayList<>(c.getStringList("messages.help")));
    }
}
