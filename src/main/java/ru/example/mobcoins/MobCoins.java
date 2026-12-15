package ru.example.mobcoins;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Warden;
import org.bukkit.entity.Wither;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerAttemptPickupItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public class MobCoins extends JavaPlugin implements Listener, CommandExecutor {

    // ── Монеты ──────────────────────────────────────────────────────────────
    private static final int SPECIAL_REWARD = 100_000;
    private static final int COINS_PER_HEART = 40;
    private static final int MAX_REGULAR_COINS = 2000;

    // ── Asur ────────────────────────────────────────────────────────────────
    private static final double ASUR_CHANCE_REGULAR = 0.05;   // 5% с обычных
    private static final double ASUR_CHANCE_BOSS    = 0.25;   // 25% с боссов
    private static final int ASUR_MIN_REGULAR = 1;
    private static final int ASUR_MAX_REGULAR = 50;
    private static final int ASUR_MIN_BOSS    = 50;
    private static final int ASUR_MAX_BOSS    = 200;

    private NamespacedKey coinsKey;
    private NamespacedKey asurKey;
    private Economy economy;
    private File asurFile;
    private YamlConfiguration asurConfig;
    private final Random random = new Random();

    @Override
    public void onEnable() {
        this.coinsKey = new NamespacedKey(this, "coins");
        this.asurKey = new NamespacedKey(this, "asur");
        if (!setupEconomy()) {
            getLogger().warning("Vault не найден! Монеты не будут зачисляться на баланс.");
        }
        loadAsurData();
        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("asur")).setExecutor(this);
        getLogger().info("MobCoins v2.2 включён: мешок с монетами + Asur!");
    }

    @Override
    public void onDisable() {
        saveAsurData();
    }

    private boolean setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) return false;
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) return false;
        economy = rsp.getProvider();
        return economy != null;
    }

    // ── Хранилище Asur (asur.yml) ──────────────────────────────────────────

    private void loadAsurData() {
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            getLogger().severe("Не удалось создать папку плагина");
            return;
        }
        asurFile = new File(getDataFolder(), "asur.yml");
        if (!asurFile.exists()) {
            try {
                asurFile.createNewFile();
            } catch (IOException e) {
                getLogger().severe("Не удалось создать asur.yml: " + e.getMessage());
            }
        }
        asurConfig = YamlConfiguration.loadConfiguration(asurFile);
    }

    private void saveAsurData() {
        if (asurConfig == null || asurFile == null) return;
        try {
            asurConfig.save(asurFile);
        } catch (IOException e) {
            getLogger().severe("Не удалось сохранить asur.yml: " + e.getMessage());
        }
    }

    public long getAsur(UUID uuid) {
        return asurConfig.getLong("players." + uuid, 0L);
    }

    public void addAsur(UUID uuid, long amount) {
        asurConfig.set("players." + uuid, getAsur(uuid) + amount);
        saveAsurData();
    }

    public void setAsur(UUID uuid, long amount) {
        asurConfig.set("players." + uuid, Math.max(0, amount));
        saveAsurData();
    }

    // ── Смерть мобов ───────────────────────────────────────────────────────

    @EventHandler
    public void onEntityDeath(EntityDeathEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity instanceof Player) return;

        boolean isBoss = entity instanceof Warden
                || entity instanceof Wither
                || entity instanceof EnderDragon;

        if (!isBoss && !(entity instanceof Mob)) return;

        // Монеты
        int coins;
        if (isBoss) {
            coins = SPECIAL_REWARD;
        } else {
            double hearts = entity.getMaxHealth() / 2.0;
            coins = (int) Math.round(hearts * COINS_PER_HEART);
            coins = Math.max(1, Math.min(coins, MAX_REGULAR_COINS));
        }

        // Asur (шанс)
        int asur = 0;
        double chance = isBoss ? ASUR_CHANCE_BOSS : ASUR_CHANCE_REGULAR;
        if (random.nextDouble() < chance) {
            asur = isBoss
                    ? ThreadLocalRandom.current().nextInt(ASUR_MIN_BOSS, ASUR_MAX_BOSS + 1)
                    : ThreadLocalRandom.current().nextInt(ASUR_MIN_REGULAR, ASUR_MAX_REGULAR + 1);
        }

        event.getDrops().add(createCoinBag(coins, asur));
    }

    // ── Мешок (Bundle) ─────────────────────────────────────────────────────

    private ItemStack createCoinBag(int coins, int asur) {
        ItemStack bag = new ItemStack(Material.BUNDLE);
        ItemMeta meta = bag.getItemMeta();
        if (meta != null) {
            meta.setDisplayName("§6Мешок с добычей");
            if (asur > 0) {
                meta.setLore(List.of(
                        "§7Содержит: §e" + coins + " §7монет",
                        "§7Содержит: §b" + asur + " §7Asur"
                ));
            } else {
                meta.setLore(List.of("§7Содержит: §e" + coins + " §7монет"));
            }
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(coinsKey, PersistentDataType.INTEGER, coins);
            pdc.set(asurKey, PersistentDataType.INTEGER, asur);
            bag.setItemMeta(meta);
        }
        return bag;
    }

    @EventHandler
    public void onPickup(PlayerAttemptPickupItemEvent event) {
        if (event.getItem() == null || !event.getItem().isValid()) return;

        ItemStack item = event.getItem().getItemStack();
        if (item.getType() != Material.BUNDLE) return;

        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        Integer coins = pdc.get(coinsKey, PersistentDataType.INTEGER);
        Integer asur = pdc.get(asurKey, PersistentDataType.INTEGER);
        if (coins == null) return; // не наш мешок

        event.setCancelled(true);
        event.getItem().remove();

        Player player = event.getPlayer();

        if (coins > 0) {
            if (economy != null) {
                economy.depositPlayer(player, coins);
                player.sendMessage("§a+ " + coins + " §6монет");
            } else {
                player.sendMessage("§cЭкономика не найдена. Монеты не зачислены.");
            }
        }

        if (asur != null && asur > 0) {
            addAsur(player.getUniqueId(), asur);
            player.sendMessage("§b+ " + asur + " Asur");
        }
    }

    // ── Команда /asur ──────────────────────────────────────────────────────

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("asur")) return false;

        // /asur — свой баланс
        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("§cТолько для игроков. Используйте: /asur balance <ник>");
                return true;
            }
            sender.sendMessage("§bВаш баланс Asur: §f" + getAsur(player.getUniqueId()));
            return true;
        }

        // /asur balance [ник]
        if (args[0].equalsIgnoreCase("balance")) {
            if (args.length < 2) {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("§cУкажите ник: /asur balance <ник>");
                    return true;
                }
                sender.sendMessage("§bВаш баланс Asur: §f" + getAsur(player.getUniqueId()));
                return true;
            }
            Player target = getServer().getPlayerExact(args[1]);
            UUID uuid = (target != null)
                    ? target.getUniqueId()
                    : getServer().getOfflinePlayer(args[1]).getUniqueId();
            sender.sendMessage("§bAsur игрока " + args[1] + ": §f" + getAsur(uuid));
            return true;
        }

        // Дальше — админ-команды
        if (!sender.hasPermission("mobcoins.admin")) {
            sender.sendMessage("§cНедостаточно прав.");
            return true;
        }

        if (args.length == 3 && (args[0].equalsIgnoreCase("give")
                || args[0].equalsIgnoreCase("take")
                || args[0].equalsIgnoreCase("set"))) {

            Player target = getServer().getPlayerExact(args[1]);
            UUID uuid;
            String name;
            if (target != null) {
                uuid = target.getUniqueId();
                name = target.getName();
            } else {
                var offline = getServer().getOfflinePlayer(args[1]);
                uuid = offline.getUniqueId();
                name = args[1];
            }

            long value;
            try {
                value = Long.parseLong(args[2]);
            } catch (NumberFormatException e) {
                sender.sendMessage("§cНекорректное число: " + args[2]);
                return true;
            }

            if (args[0].equalsIgnoreCase("give")) {
                addAsur(uuid, value);
                sender.sendMessage("§aВыдано §b" + value + " Asur §aигроку " + name
                        + " §7(баланс: " + getAsur(uuid) + ")");
            } else if (args[0].equalsIgnoreCase("take")) {
                long newBal = Math.max(0, getAsur(uuid) - value);
                setAsur(uuid, newBal);
                sender.sendMessage("§aСписано §b" + value + " Asur §aу " + name
                        + " §7(баланс: " + newBal + ")");
            } else {
                setAsur(uuid, value);
                sender.sendMessage("§aУстановлен баланс §b" + value + " Asur §aдля " + name);
            }
            return true;
        }

        sender.sendMessage("§eИспользование:");
        sender.sendMessage("§e/asur §7— свой баланс Asur");
        sender.sendMessage("§e/asur balance <ник> §7— баланс другого игрока");
        sender.sendMessage("§e/asur give <ник> <кол-во> §7— выдать (админ)");
        sender.sendMessage("§e/asur take <ник> <кол-во> §7— списать (админ)");
        sender.sendMessage("§e/asur set <ник> <кол-во> §7— установить (админ)");
        return true;
    }
}
