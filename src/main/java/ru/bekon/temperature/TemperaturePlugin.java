package ru.bekon.temperature;

import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

public final class TemperaturePlugin extends JavaPlugin {

    private TemperatureConfig config;
    private TemperatureManager manager;
    private BukkitTask updateTask;
    private BukkitTask displayTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadConfig();

        manager = new TemperatureManager(this);
        TemperatureCommand command = new TemperatureCommand(this);
        PluginCommand pluginCommand = getCommand("temperature");
        if (pluginCommand != null) {
            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);
        }
        getServer().getPluginManager().registerEvents(new PlayerListener(manager), this);

        startTasks();
        getLogger().info("TemperaturePlugin enabled.");
    }

    @Override
    public void onDisable() {
        stopTasks();
    }

    public TemperatureConfig config() {
        return config;
    }

    public TemperatureManager manager() {
        return manager;
    }

    /** Reloads config.yml from disk and restarts tasks with the new intervals. */
    public void reloadPlugin() {
        reloadConfig();
        loadConfig();
        startTasks();
    }

    private void loadConfig() {
        FileConfiguration file = getConfig();
        InputStream defaults = getResource("config.yml");
        if (defaults != null) {
            try (InputStreamReader reader = new InputStreamReader(defaults, StandardCharsets.UTF_8)) {
                file.setDefaults(YamlConfiguration.loadConfiguration(reader));
            } catch (IOException exception) {
                getLogger().warning("Could not read bundled config.yml defaults: " + exception.getMessage());
            }
        }
        config = new TemperatureConfig(file);
    }

    private void startTasks() {
        stopTasks();
        TemperatureConfig cfg = config;
        updateTask = getServer().getScheduler().runTaskTimer(this, manager::tick,
                cfg.updateIntervalTicks, cfg.updateIntervalTicks);
        int displayInterval = cfg.displayIntervalTicks > 0 ? cfg.displayIntervalTicks : cfg.updateIntervalTicks;
        displayTask = getServer().getScheduler().runTaskTimer(this, manager::displayTick,
                displayInterval, displayInterval);
    }

    private void stopTasks() {
        if (updateTask != null) {
            updateTask.cancel();
            updateTask = null;
        }
        if (displayTask != null) {
            displayTask.cancel();
            displayTask = null;
        }
    }

    // ------------------------------------------------------------------ messages

    /** Sends a message from messages.<key> with the configured prefix and placeholders. */
    public void send(CommandSender sender, String key, String... placeholders) {
        String body = config.messages.getOrDefault(key, "&cMissing message: " + key);
        sender.sendMessage(colorize(config.msgPrefix + fill(body, placeholders)));
    }

    public void sendRaw(CommandSender sender, String raw, String... placeholders) {
        sender.sendMessage(colorize(config.msgPrefix + fill(raw, placeholders)));
    }

    public String fill(String template, String... placeholders) {
        String out = template == null ? "" : template;
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            out = out.replace("%" + placeholders[i] + "%", placeholders[i + 1]);
        }
        return out;
    }

    /** Translates & color codes to section sign codes. */
    public static String colorize(String text) {
        if (text == null || text.isEmpty()) return "";
        char[] chars = text.toCharArray();
        for (int i = 0; i < chars.length - 1; i++) {
            if (chars[i] == '&' && "0123456789AaBbCcDdEeFfKkLlMmNnOoRrXx".indexOf(chars[i + 1]) >= 0) {
                chars[i] = '\u00A7';
                chars[i + 1] = Character.toLowerCase(chars[i + 1]);
            }
        }
        return new String(chars);
    }
}
