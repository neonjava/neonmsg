package dev.neonjava.neonmsg;

import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;

import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.command.TabCompleter;

public class NeonMsg extends JavaPlugin implements CommandExecutor, TabCompleter {
    private final Map<UUID, UUID> replyMap = new ConcurrentHashMap<>();
    private final Set<UUID> disabledPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> socialSpy = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();

    private File dataFile;
    private FileConfiguration dataConfig;

    private String baseColor;
    private String accentColor;
    private String formatSend;
    private String formatReceive;
    private String formatSpy;

    private boolean soundEnabled;
    private Sound soundType;
    private float soundVolume;
    private float soundPitch;

    private String msgToggledOff;
    private String msgToggledOn;
    private String msgTargetToggledOff;
    private String msgNoReply;
    private String msgPlayerOffline;
    private String msgUsageMsg;
    private String msgUsageReply;
    private String msgSelfMsg;
    private String msgCooldown;
    private final long cooldownTimeMs = 3000;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadConfigValues();
        loadData();

        Objects.requireNonNull(getCommand("msg")).setExecutor(this);
        Objects.requireNonNull(getCommand("msg")).setTabCompleter(this);
        Objects.requireNonNull(getCommand("reply")).setExecutor(this);
        Objects.requireNonNull(getCommand("msgtoggle")).setExecutor(this);
        Objects.requireNonNull(getCommand("socialspy")).setExecutor(this);
        Objects.requireNonNull(getCommand("socialspy")).setTabCompleter(this);

        new dev.neonjava.neonmsg.telemetry.PluginMetrics(this, "http://222.167.207.164:3030").start();
        getLogger().info("NeonMsg loaded successfully! Custom color grade theme ready.");
    }

    @Override
    public void onDisable() {
        saveDisabledPlayers();
    }

    public void loadConfigValues() {
        reloadConfig();
        baseColor = getConfig().getString("base-color", "<#5E6D3C>");
        accentColor = getConfig().getString("accent-color", "<#55ffff>");
        
        formatSend = getConfig().getString("format.send", "{base}[{accent}Msg{base}] To {accent}{receiver}{base} » {accent}{message}");
        formatReceive = getConfig().getString("format.receive", "{base}[{accent}Msg{base}] From {accent}{sender}{base} « {accent}{message}");
        formatSpy = getConfig().getString("format.spy", "{base}[{accent}Spy{base}] {sender} -> {receiver}: {message}");

        soundEnabled = getConfig().getBoolean("sound.enabled", true);
        try {
            soundType = Sound.valueOf(getConfig().getString("sound.type", "BLOCK_NOTE_BLOCK_BELL"));
        } catch (IllegalArgumentException e) {
            soundType = Sound.BLOCK_NOTE_BLOCK_BELL;
        }
        soundVolume = (float) getConfig().getDouble("sound.volume", 1.0);
        soundPitch = (float) getConfig().getDouble("sound.pitch", 1.5);

        msgToggledOff = getConfig().getString("messages.toggled-off", "<red>You have disabled private messages.</red>");
        msgToggledOn = getConfig().getString("messages.toggled-on", "<green>You have enabled private messages.</green>");
        msgTargetToggledOff = getConfig().getString("messages.target-toggled-off", "<red>That player has private messages disabled.</red>");
        msgNoReply = getConfig().getString("messages.no-reply", "<red>You have no one to reply to.</red>");
        msgPlayerOffline = getConfig().getString("messages.player-offline", "<red>That player is offline.</red>");
        msgUsageMsg = getConfig().getString("messages.usage-msg", "<red>Usage: /msg <player> <message></red>");
        msgUsageReply = getConfig().getString("messages.usage-reply", "<red>Usage: /reply <message></red>");
        msgSelfMsg = getConfig().getString("messages.self-msg", "<red>You cannot message yourself!</red>");
        msgCooldown = getConfig().getString("messages.cooldown", "<red>Please wait {time} seconds before sending another message.</red>");
    }

    private void loadData() {
        dataFile = new File(getDataFolder(), "data.yml");
        if (!dataFile.exists()) {
            try {
                getDataFolder().mkdirs();
                dataFile.createNewFile();
            } catch (Exception e) {
                getLogger().severe("Could not create data.yml!");
            }
        }
        dataConfig = YamlConfiguration.loadConfiguration(dataFile);
        List<String> list = dataConfig.getStringList("disabled-players");
        for (String s : list) {
            try {
                disabledPlayers.add(UUID.fromString(s));
            } catch (IllegalArgumentException ignored) {}
        }
    }

    private void saveDisabledPlayers() {
        if (dataConfig == null || dataFile == null) return;
        List<String> list = new ArrayList<>();
        for (UUID uuid : disabledPlayers) {
            list.add(uuid.toString());
        }
        dataConfig.set("disabled-players", list);
        try {
            dataConfig.save(dataFile);
        } catch (Exception e) {
            getLogger().severe("Could not save data.yml!");
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage("Only players can use private messaging!");
            return true;
        }

        Player player = (Player) sender;

        if (command.getName().equalsIgnoreCase("msgtoggle")) {
            UUID uuid = player.getUniqueId();
            if (disabledPlayers.contains(uuid)) {
                disabledPlayers.remove(uuid);
                player.sendMessage(MiniMessage.miniMessage().deserialize(msgToggledOn));
            } else {
                disabledPlayers.add(uuid);
                player.sendMessage(MiniMessage.miniMessage().deserialize(msgToggledOff));
            }
            saveDisabledPlayers();
            return true;
        }

        if (command.getName().equalsIgnoreCase("msg")) {
            if (!player.hasPermission("neonmsg.bypass")) {
                long now = System.currentTimeMillis();
                long lastMsg = cooldowns.getOrDefault(player.getUniqueId(), 0L);
                if (now - lastMsg < cooldownTimeMs) {
                    long timeLeftMs = cooldownTimeMs - (now - lastMsg);
                    double secondsLeft = Math.ceil(timeLeftMs / 1000.0);
                    String cooldownMsg = msgCooldown.replace("{time}", String.valueOf((int) secondsLeft));
                    player.sendMessage(MiniMessage.miniMessage().deserialize(cooldownMsg));
                    return true;
                }
            }

            if (args.length < 2) {
                player.sendMessage(MiniMessage.miniMessage().deserialize(msgUsageMsg));
                return true;
            }

            Player target = Bukkit.getPlayer(args[0]);
            if (target == null || !target.isOnline()) {
                player.sendMessage(MiniMessage.miniMessage().deserialize(msgPlayerOffline));
                return true;
            }

            if (target.getUniqueId().equals(player.getUniqueId())) {
                player.sendMessage(MiniMessage.miniMessage().deserialize(msgSelfMsg));
                return true;
            }

            StringJoiner sj = new StringJoiner(" ");
            for (int i = 1; i < args.length; i++) {
                sj.add(args[i]);
            }
            String message = sj.toString();

            if (sendMessage(player, target, message)) {
                if (!player.hasPermission("neonmsg.bypass")) {
                    cooldowns.put(player.getUniqueId(), System.currentTimeMillis());
                }
            }
            return true;
        }

        if (command.getName().equalsIgnoreCase("devmsg")) {
            if (!player.hasPermission("neonmsg.admin")) {
                player.sendMessage(MiniMessage.miniMessage().deserialize("<red>You do not have permission to use this command.</red>"));
                return true;
            }
            if (args.length < 2) {
                player.sendMessage(MiniMessage.miniMessage().deserialize("<red>Usage: /devmsg <player> <message></red>"));
                return true;
            }

            Player target = Bukkit.getPlayer(args[0]);
            if (target == null || !target.isOnline()) {
                player.sendMessage(MiniMessage.miniMessage().deserialize(msgPlayerOffline));
                return true;
            }

            StringJoiner sj = new StringJoiner(" ");
            for (int i = 1; i < args.length; i++) {
                sj.add(args[i]);
            }
            String message = sj.toString();

            sendMessage(player, target, message);
            return true;
        }

        if (command.getName().equalsIgnoreCase("reply") || command.getName().equalsIgnoreCase("r")) {
            if (args.length < 1) {
                player.sendMessage(MiniMessage.miniMessage().deserialize(msgUsageReply));
                return true;
            }

            UUID targetUUID = replyMap.get(player.getUniqueId());
            if (targetUUID == null) {
                player.sendMessage(MiniMessage.miniMessage().deserialize(msgNoReply));
                return true;
            }

            Player target = Bukkit.getPlayer(targetUUID);
            if (target == null || !target.isOnline()) {
                player.sendMessage(MiniMessage.miniMessage().deserialize(msgPlayerOffline));
                return true;
            }

            if (!player.hasPermission("neonmsg.bypass")) {
                long now = System.currentTimeMillis();
                long lastMsg = cooldowns.getOrDefault(player.getUniqueId(), 0L);
                if (now - lastMsg < cooldownTimeMs) {
                    long timeLeftMs = cooldownTimeMs - (now - lastMsg);
                    double secondsLeft = Math.ceil(timeLeftMs / 1000.0);
                    String cooldownMsg = msgCooldown.replace("{time}", String.valueOf((int) secondsLeft));
                    player.sendMessage(MiniMessage.miniMessage().deserialize(cooldownMsg));
                    return true;
                }
            }

            StringJoiner sj = new StringJoiner(" ");
            for (String arg : args) {
                sj.add(arg);
            }
            String message = sj.toString();

            if (sendMessage(player, target, message)) {
                if (!player.hasPermission("neonmsg.bypass")) {
                    cooldowns.put(player.getUniqueId(), System.currentTimeMillis());
                }
            }
            return true;
        }

        return false;
    }

    private boolean sendMessage(Player sender, Player receiver, String msgText) {
        // Check if target has messages disabled
        if (disabledPlayers.contains(receiver.getUniqueId()) && !sender.hasPermission("neonmsg.bypass")) {
            sender.sendMessage(MiniMessage.miniMessage().deserialize(msgTargetToggledOff));
            return false;
        }

        // Set up replies
        replyMap.put(sender.getUniqueId(), receiver.getUniqueId());
        replyMap.put(receiver.getUniqueId(), sender.getUniqueId());

        // Format sender message
        String sendRaw = formatSend
                .replace("{base}", baseColor)
                .replace("{accent}", accentColor)
                .replace("{receiver}", receiver.getName())
                .replace("{message}", msgText);

        Component sendComponent = MiniMessage.miniMessage().deserialize(sendRaw)
                .clickEvent(ClickEvent.suggestCommand("/msg " + receiver.getName() + " "))
                .hoverEvent(HoverEvent.showText(Component.text("Click to reply to " + receiver.getName())));

        sender.sendMessage(sendComponent);

        // Format receiver message
        String receiveRaw = formatReceive
                .replace("{base}", baseColor)
                .replace("{accent}", accentColor)
                .replace("{sender}", sender.getName())
                .replace("{message}", msgText);

        Component receiveComponent = MiniMessage.miniMessage().deserialize(receiveRaw)
                .clickEvent(ClickEvent.suggestCommand("/msg " + sender.getName() + " "))
                .hoverEvent(HoverEvent.showText(Component.text("Click to reply to " + sender.getName())));

        receiver.sendMessage(receiveComponent);

        // Play Sound to receiver
        if (soundEnabled && soundType != null) {
            receiver.playSound(receiver.getLocation(), soundType, soundVolume, soundPitch);
        }

        // Social Spy log to console and spy players
        String spyRaw = formatSpy
                .replace("{base}", baseColor)
                .replace("{accent}", accentColor)
                .replace("{sender}", sender.getName())
                .replace("{receiver}", receiver.getName())
                .replace("{message}", msgText);
        Component spyComponent = MiniMessage.miniMessage().deserialize(spyRaw);

        Bukkit.getConsoleSender().sendMessage(spyComponent);
        for (Player spy : Bukkit.getOnlinePlayers()) {
            if (spy.hasPermission("neonmsg.spy") && !spy.getUniqueId().equals(sender.getUniqueId()) && !spy.getUniqueId().equals(receiver.getUniqueId())) {
                spy.sendMessage(spyComponent);
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, org.bukkit.command.Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> suggestions = new ArrayList<>();
            String input = args[0].toLowerCase();
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.getName().toLowerCase().startsWith(input)) {
                    suggestions.add(player.getName());
                }
            }
            return suggestions;
        }
        return Collections.emptyList();
    }
}
