package ru.bekon.temperature;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class TemperatureCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of(
            "help", "info", "get", "set", "add", "reset", "bypass", "reload");

    private final TemperaturePlugin plugin;

    public TemperatureCommand(TemperaturePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "info" : args[0].toLowerCase(Locale.ROOT);

        switch (sub) {
            case "help" -> sendHelp(sender);
            case "info", "get" -> handleInfo(sender, args);
            case "set" -> handleSet(sender, args);
            case "add" -> handleAdd(sender, args);
            case "reset" -> handleReset(sender, args);
            case "bypass" -> handleBypass(sender, args);
            case "reload" -> handleReload(sender);
            default -> sendHelp(sender);
        }
        return true;
    }

    private void sendHelp(CommandSender sender) {
        plugin.send(sender, "help-header");
        for (String line : plugin.config().helpLines) {
            plugin.sendRaw(sender, line);
        }
    }

    private void handleInfo(CommandSender sender, String[] args) {
        Player target;
        if (args.length >= 2) {
            if (!sender.hasPermission("temperature.admin")) {
                plugin.send(sender, "no-permission");
                return;
            }
            target = plugin.getServer().getPlayerExact(args[1]);
            if (target == null) {
                plugin.send(sender, "player-not-found", "player", args[1]);
                return;
            }
        } else {
            if (!(sender instanceof Player player)) {
                plugin.send(sender, "only-players");
                return;
            }
            if (!sender.hasPermission("temperature.use")) {
                plugin.send(sender, "no-permission");
                return;
            }
            target = player;
        }
        showInfo(sender, target);
    }

    private void showInfo(CommandSender sender, Player target) {
        TemperatureConfig cfg = plugin.config();
        double temp = plugin.manager().getTemperature(target);
        TemperatureManager.TempState state = plugin.manager().stateOf(temp);
        TemperatureConfig.StateDisplay display = cfg.stateDisplay.get(state.key());
        String bypass = plugin.manager().isBypassed(target.getUniqueId())
                ? cfg.messages.getOrDefault("bypass-note", " [bypass]")
                : "";
        plugin.send(sender, "temperature-info",
                "player", target.getName(),
                "temp", TemperatureManager.formatTemperature(temp, cfg.displayDecimals),
                "state", state.key(),
                "state_color", display.color(),
                "state_text", display.text(),
                "bypass", bypass);
    }

    private void handleSet(CommandSender sender, String[] args) {
        if (!sender.hasPermission("temperature.admin")) {
            plugin.send(sender, "no-permission");
            return;
        }
        if (args.length < 3) {
            plugin.sendRaw(sender, "&f/temperature set <игрок> <градусы>");
            return;
        }
        Player target = plugin.getServer().getPlayerExact(args[1]);
        if (target == null) {
            plugin.send(sender, "player-not-found", "player", args[1]);
            return;
        }
        Double value = parseDouble(args[2]);
        if (value == null) {
            plugin.send(sender, "invalid-number", "value", args[2]);
            return;
        }
        plugin.manager().setTemperature(target, value);
        temperatureChanged(target, value);
        plugin.send(sender, "set-done",
                "player", target.getName(),
                "value", TemperatureManager.formatTemperature(plugin.manager().getTemperature(target), plugin.config().displayDecimals));
    }

    private void handleAdd(CommandSender sender, String[] args) {
        if (!sender.hasPermission("temperature.admin")) {
            plugin.send(sender, "no-permission");
            return;
        }
        if (args.length < 3) {
            plugin.sendRaw(sender, "&f/temperature add <игрок> <градусы>");
            return;
        }
        Player target = plugin.getServer().getPlayerExact(args[1]);
        if (target == null) {
            plugin.send(sender, "player-not-found", "player", args[1]);
            return;
        }
        Double delta = parseDouble(args[2]);
        if (delta == null) {
            plugin.send(sender, "invalid-number", "value", args[2]);
            return;
        }
        plugin.manager().addTemperature(target, delta);
        temperatureChanged(target, 0);
        plugin.send(sender, "add-done",
                "player", target.getName(),
                "delta", TemperatureManager.formatTemperature(delta, plugin.config().displayDecimals),
                "value", TemperatureManager.formatTemperature(plugin.manager().getTemperature(target), plugin.config().displayDecimals));
    }

    private void handleReset(CommandSender sender, String[] args) {
        if (!sender.hasPermission("temperature.admin")) {
            plugin.send(sender, "no-permission");
            return;
        }
        if (args.length < 2) {
            plugin.sendRaw(sender, "&f/temperature reset <игрок>");
            return;
        }
        Player target = plugin.getServer().getPlayerExact(args[1]);
        if (target == null) {
            plugin.send(sender, "player-not-found", "player", args[1]);
            return;
        }
        plugin.manager().resetTemperature(target);
        temperatureChanged(target, 0);
        plugin.send(sender, "reset-done",
                "player", target.getName(),
                "value", TemperatureManager.formatTemperature(plugin.manager().getTemperature(target), plugin.config().displayDecimals));
    }

    private void handleBypass(CommandSender sender, String[] args) {
        if (!sender.hasPermission("temperature.admin")) {
            plugin.send(sender, "no-permission");
            return;
        }
        Player target;
        if (args.length >= 2) {
            target = plugin.getServer().getPlayerExact(args[1]);
            if (target == null) {
                plugin.send(sender, "player-not-found", "player", args[1]);
                return;
            }
        } else {
            if (!(sender instanceof Player player)) {
                plugin.send(sender, "only-players");
                return;
            }
            target = player;
        }
        boolean nowDisabled = plugin.manager().toggleBypass(target.getUniqueId());
        if (target == sender) {
            plugin.send(sender, nowDisabled ? "bypass-self-on" : "bypass-self-off");
        } else {
            plugin.send(sender, nowDisabled ? "bypass-on" : "bypass-off", "player", target.getName());
        }
    }

    private void handleReload(CommandSender sender) {
        if (!sender.hasPermission("temperature.admin")) {
            plugin.send(sender, "no-permission");
            return;
        }
        plugin.reloadPlugin();
        plugin.send(sender, "reloaded");
    }

    private void temperatureChanged(Player target, double unused) {
        // Immediately refresh the action bar so the new value is visible.
        plugin.manager().displayTick();
    }

    private static Double parseDouble(String raw) {
        try {
            double value = Double.parseDouble(raw.replace(',', '.'));
            return Double.isFinite(value) ? value : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    // ------------------------------------------------------------------ tab completion

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> result = new ArrayList<>();
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            for (String sub : SUBCOMMANDS) {
                if (!sub.startsWith(prefix)) continue;
                if (needsAdmin(sub) && !sender.hasPermission("temperature.admin")) continue;
                if (sub.equals("info") && !sender.hasPermission("temperature.use")
                        && !sender.hasPermission("temperature.admin")) continue;
                result.add(sub);
            }
            return result;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && List.of("info", "get", "set", "add", "reset", "bypass").contains(sub)) {
            if (sub.equals("info") || sub.equals("get")) {
                if (!sender.hasPermission("temperature.admin")) return result;
            }
            String prefix = args[1].toLowerCase(Locale.ROOT);
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                if (player.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    result.add(player.getName());
                }
            }
            return result;
        }

        if (args.length == 3 && (sub.equals("set") || sub.equals("add"))) {
            String temp = TemperatureManager.formatTemperature(plugin.config().normalTemperature, plugin.config().displayDecimals);
            if (temp.startsWith(args[2])) result.add(temp);
        }
        return result;
    }

    private static boolean needsAdmin(String sub) {
        return switch (sub) {
            case "set", "add", "reset", "bypass", "reload" -> true;
            default -> false;
        };
    }
}
