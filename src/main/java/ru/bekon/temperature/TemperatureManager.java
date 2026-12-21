package ru.bekon.temperature;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Core body temperature logic: cooling, warming, armor, water, debuffs, damage and display.
 */
public final class TemperatureManager {

    public enum TempState {
        NORMAL("normal"), COLD("cold"), FREEZING("freezing");

        private final String key;

        TempState(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }
    }

    private static final String[] ARMOR_SUFFIXES = {"_HELMET", "_CHESTPLATE", "_LEGGINGS", "_BOOTS"};

    private final TemperaturePlugin plugin;
    private final Map<UUID, Double> temperatures = new HashMap<>();
    private final Set<UUID> bypassed = new HashSet<>();
    private final Map<UUID, Long> nextDamageAt = new HashMap<>();
    private final Set<String> warnedEffects = new HashSet<>();

    public TemperatureManager(TemperaturePlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ state

    public double getTemperature(Player player) {
        return temperatures.computeIfAbsent(player.getUniqueId(), id -> plugin.config().startTemperature);
    }

    public void setTemperature(Player player, double value) {
        TemperatureConfig cfg = plugin.config();
        temperatures.put(player.getUniqueId(), clamp(value, cfg.minTemperature, cfg.maxTemperature));
        nextDamageAt.remove(player.getUniqueId());
    }

    public void addTemperature(Player player, double delta) {
        setTemperature(player, getTemperature(player) + delta);
    }

    public void resetTemperature(Player player) {
        temperatures.put(player.getUniqueId(), plugin.config().startTemperature);
        nextDamageAt.remove(player.getUniqueId());
    }

    public boolean isBypassed(UUID id) {
        return bypassed.contains(id);
    }

    /** Toggles bypass. Returns the new state (true = freeze disabled). */
    public boolean toggleBypass(UUID id) {
        if (bypassed.remove(id)) return false;
        bypassed.add(id);
        return true;
    }

    public TempState stateOf(double temp) {
        TemperatureConfig cfg = plugin.config();
        if (temp < cfg.freezingBelow) return TempState.FREEZING;
        if (temp < cfg.coldBelow) return TempState.COLD;
        return TempState.NORMAL;
    }

    public void removePlayer(UUID id) {
        temperatures.remove(id);
        bypassed.remove(id);
        nextDamageAt.remove(id);
    }

    /** True if the temperature system must not touch this player. */
    public boolean isIgnored(Player player) {
        TemperatureConfig cfg = plugin.config();
        if (bypassed.contains(player.getUniqueId())) return true;
        if (cfg.disabledWorlds.contains(player.getWorld().getName().toLowerCase(Locale.ROOT))) return true;
        if (cfg.ignoreCreative && player.getGameMode() == GameMode.CREATIVE) return true;
        if (cfg.ignoreSpectator && player.getGameMode() == GameMode.SPECTATOR) return true;
        return !cfg.ignorePermission.isEmpty() && player.hasPermission(cfg.ignorePermission);
    }

    // ------------------------------------------------------------------ tick

    /** Main update: cools or warms every online player, applies debuffs, damage and death. */
    public void tick() {
        TemperatureConfig cfg = plugin.config();
        double seconds = cfg.updateIntervalTicks / 20.0;
        long now = System.currentTimeMillis();

        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (isIgnored(player)) continue;

            UUID id = player.getUniqueId();
            double temp = getTemperature(player);
            double warmth = findWarmth(player, cfg);

            if (warmth > 0) {
                // Warm up towards the normal temperature, never above it.
                if (temp < cfg.normalTemperature) {
                    temp = Math.min(cfg.normalTemperature, temp + cfg.warmingPerSecond * warmth * seconds);
                }
            } else {
                double rate = cfg.coolingPerSecond * armorMultiplier(player, cfg) * environmentMultiplier(player, cfg);
                if (cfg.freezingEffectPerLevel > 0) {
                    PotionEffect freezing = player.getPotionEffect(PotionEffectType.FREEZING);
                    if (freezing != null) {
                        rate += (freezing.getAmplifier() + 1) * cfg.freezingEffectPerLevel;
                    }
                }
                temp -= rate * seconds;
            }

            temp = clamp(temp, cfg.minTemperature, cfg.maxTemperature);
            temperatures.put(id, temp);

            if (temp <= cfg.minTemperature && cfg.deathEnabled) {
                player.setHealth(0.0);
                nextDamageAt.remove(id);
                continue;
            }

            applyEffects(player, temp, cfg);

            if (cfg.damageEnabled && temp < cfg.damageBelow) {
                long next = nextDamageAt.getOrDefault(id, 0L);
                if (now >= next) {
                    player.damage(cfg.damageAmount);
                    nextDamageAt.put(id, now + cfg.damageIntervalSeconds * 1000L);
                }
            } else {
                nextDamageAt.remove(id);
            }
        }
    }

    /** Sends the action bar text to every tracked player. */
    public void displayTick() {
        TemperatureConfig cfg = plugin.config();
        if (!cfg.displayEnabled) return;

        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (isIgnored(player)) continue;
            double temp = getTemperature(player);
            TempState state = stateOf(temp);
            TemperatureConfig.StateDisplay display = cfg.stateDisplay.get(state.key());
            String text = cfg.displayFormat
                    .replace("%temp%", formatTemperature(temp, cfg.displayDecimals))
                    .replace("%state%", state.key())
                    .replace("%state_color%", display.color())
                    .replace("%state_text%", display.text())
                    .replace("%player%", player.getName());
            player.sendActionBar(TemperaturePlugin.colorize(text));
        }
    }

    // ------------------------------------------------------------------ calculations

    private double findWarmth(Player player, TemperatureConfig cfg) {
        if (cfg.heatSources.isEmpty()) return 0.0;

        Location loc = player.getLocation();
        World world = loc.getWorld();
        if (world == null) return 0.0;

        int px = loc.getBlockX();
        int py = loc.getBlockY();
        int pz = loc.getBlockZ();
        int minY = world.getMinHeight();
        int maxY = world.getMaxHeight() - 1;
        double best = 0.0;

        for (TemperatureConfig.HeatSource source : cfg.heatSources) {
            if (!source.enabled() || source.radius() <= 0) continue;
            int r = (int) Math.ceil(source.radius());
            double radiusSq = source.radius() * source.radius() + 0.0001;
            boolean found = false;

            search:
            for (int x = px - r; x <= px + r; x++) {
                for (int y = Math.max(minY, py - r); y <= Math.min(maxY, py + r); y++) {
                    for (int z = pz - r; z <= pz + r; z++) {
                        Block block = world.getBlockAt(x, y, z);
                        if (!source.blocks().contains(block.getType())) continue;
                        if (source.mustBeLit()) {
                            BlockData data = block.getBlockData();
                            if (!(data instanceof Lightable lightable) || !lightable.isLit()) continue;
                        }
                        double dx = x + 0.5 - loc.getX();
                        double dy = y + 0.5 - loc.getY();
                        double dz = z + 0.5 - loc.getZ();
                        if (dx * dx + dy * dy + dz * dz <= radiusSq) {
                            found = true;
                            break search;
                        }
                    }
                }
            }

            if (found) {
                best = Math.max(best, source.warmth());
            }
        }
        return best;
    }

    private double armorMultiplier(Player player, TemperatureConfig cfg) {
        if (!cfg.armorEnabled || cfg.armorMultipliers.isEmpty()) return 1.0;

        double multiplier = 1.0;
        for (ItemStack item : player.getInventory().getArmorContents()) {
            if (item == null || item.getType().isAir()) continue;
            String name = item.getType().name();
            boolean armorPiece = false;
            for (String suffix : ARMOR_SUFFIXES) {
                if (name.endsWith(suffix)) {
                    armorPiece = true;
                    break;
                }
            }
            if (!armorPiece) continue;

            String bestKey = null;
            for (String key : cfg.armorMultipliers.keySet()) {
                if (name.equals(key) || name.startsWith(key + "_")) {
                    if (bestKey == null || key.length() > bestKey.length()) {
                        bestKey = key;
                    }
                }
            }
            if (bestKey != null) {
                multiplier *= cfg.armorMultipliers.get(bestKey);
            }
        }
        return multiplier;
    }

    private double environmentMultiplier(Player player, TemperatureConfig cfg) {
        double multiplier = 1.0;
        Location loc = player.getLocation();
        World world = player.getWorld();

        if (player.isInWater()) {
            multiplier *= cfg.waterMultiplier;
        }
        if (isPowderSnow(world, loc)) {
            multiplier *= cfg.powderSnowMultiplier;
        }
        if (world.hasStorm() && world.getHighestBlockYAt(loc) <= loc.getBlockY()) {
            multiplier *= cfg.rainMultiplier;
        }

        long time = world.getTime() % 24000L;
        if (time >= 13000L && time <= 23000L) {
            multiplier *= cfg.nightMultiplier;
        }

        if (cfg.biomeEnabled) {
            Biome biome = world.getBiome(loc);
            NamespacedKey key = Registry.BIOME.getKey(biome);
            Double custom = null;
            if (key != null) {
                custom = cfg.biomeCustom.get(key.toString());
                if (custom == null) {
                    custom = cfg.biomeCustom.get(key.getKey());
                }
            }
            if (custom != null) {
                multiplier *= custom;
            } else {
                double biomeTemperature = world.getTemperature(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
                if (biomeTemperature < cfg.biomeColdBelow) {
                    multiplier *= cfg.biomeColdMultiplier;
                } else if (biomeTemperature > cfg.biomeHotAbove) {
                    multiplier *= cfg.biomeHotMultiplier;
                } else {
                    multiplier *= cfg.biomeTemperateMultiplier;
                }
            }
        }
        return multiplier;
    }

    private boolean isPowderSnow(World world, Location loc) {
        if (loc.getBlock().getType() == Material.POWDER_SNOW) return true;
        Location eye = loc.clone().add(0, 1.0, 0);
        return eye.getBlock().getType() == Material.POWDER_SNOW;
    }

    private void applyEffects(Player player, double temp, TemperatureConfig cfg) {
        for (TemperatureConfig.EffectRule rule : cfg.effectRules) {
            if (temp >= rule.below()) continue;
            PotionEffectType type = resolveEffect(rule.effect());
            if (type == null) continue;
            player.addPotionEffect(new PotionEffect(type, cfg.effectsDurationTicks, rule.amplifier(), true, false, true));
        }
    }

    private PotionEffectType resolveEffect(String id) {
        String normalized = id.toLowerCase(Locale.ROOT).replace(' ', '_');
        NamespacedKey key = NamespacedKey.fromString(normalized.contains(":") ? normalized : "minecraft:" + normalized);
        PotionEffectType type = key == null ? null : Registry.EFFECT.get(key);
        if (type == null && warnedEffects.add(normalized)) {
            plugin.getLogger().log(Level.WARNING, "Unknown potion effect in config: " + id);
        }
        return type;
    }

    public static String formatTemperature(double temp, int decimals) {
        return String.format(Locale.US, "%." + decimals + "f", temp);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
