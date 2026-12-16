package me.veyndral.abilities;

import org.bukkit.*;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.*;

public final class VeyndralAbilities extends JavaPlugin implements Listener {

    private NamespacedKey relicKey;
    private NamespacedKey luckKey;
    private NamespacedKey assignedKey;

    private final Set<UUID> rolling = new HashSet<>();
    private final Map<UUID, Float> oldSpeed = new HashMap<>();
    private final Random random = new Random();

    enum Rarity {
        RARE(ChatColor.BLUE),
        EPIC(ChatColor.DARK_PURPLE),
        LEGENDARY(ChatColor.GOLD),
        MYTHIC(ChatColor.RED);

        final ChatColor color;
        Rarity(ChatColor color) { this.color = color; }
    }

    record Relic(String name, Rarity rarity, Material icon) {}

    private final List<Relic> relics = List.of(
        new Relic("Bloodbound Heart", Rarity.RARE, Material.REDSTONE),
        new Relic("Voidwalker", Rarity.RARE, Material.ENDER_EYE),
        new Relic("Cinderheart", Rarity.RARE, Material.MAGMA_CREAM),
        new Relic("Umbracrown", Rarity.EPIC, Material.WITHER_SKELETON_SKULL),
        new Relic("Stormcall", Rarity.EPIC, Material.LIGHTNING_ROD),
        new Relic("Verdant Oath", Rarity.EPIC, Material.EMERALD),
        new Relic("Frostwake", Rarity.LEGENDARY, Material.PACKED_ICE),
        new Relic("Tempest Core", Rarity.LEGENDARY, Material.HEART_OF_THE_SEA),
        new Relic("Dawnspire", Rarity.LEGENDARY, Material.NETHER_STAR),
        new Relic("Chronoshard", Rarity.MYTHIC, Material.AMETHYST_SHARD)
    );

    @Override
    public void onEnable() {
        relicKey = new NamespacedKey(this, "relic");
        luckKey = new NamespacedKey(this, "luck");
        assignedKey = new NamespacedKey(this, "assigned");
        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("relic")).setExecutor(this);
        getLogger().info("VeyndralAbilities enabled.");
    }

    @Override
    public void onDisable() {
        for (UUID id : new HashSet<>(rolling)) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) cleanup(player);
        }
    }

    @EventHandler
    public void onFirstJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.getPersistentDataContainer().has(assignedKey, PersistentDataType.BYTE)) return;

        int luck = random.nextInt(101);
        player.getPersistentDataContainer().set(luckKey, PersistentDataType.INTEGER, luck);
        player.sendMessage(ChatColor.GOLD + "Your Veyndral Luck: " + ChatColor.YELLOW + "+" + luck + "%");

        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (player.isOnline()) startRoll(player);
        }, 40L);
    }

    private void startRoll(Player player) {
        UUID id = player.getUniqueId();
        if (!rolling.add(id)) return;

        oldSpeed.put(id, player.getWalkSpeed());
        player.setWalkSpeed(0f);
        player.sendTitle(ChatColor.GOLD + "RELIC AWAKENING",
            ChatColor.GRAY + "Your fate is being decided...", 10, 40, 10);

        new BukkitRunnable() {
            int step = 0;
            int total = 30;

            @Override
            public void run() {
                if (!player.isOnline()) {
                    cleanup(player);
                    cancel();
                    return;
                }

                Relic shown = relics.get(step % relics.size());
                player.sendTitle(shown.rarity().color + shown.name(),
                    ChatColor.GRAY + "Selecting your relic...", 0, 5, 0);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f,
                    Math.min(2f, 0.8f + step * 0.035f));

                step++;
                if (step >= total) {
                    cancel();
                    Relic selected = rollRelic(player);
                    giveRelic(player, selected);
                    player.getPersistentDataContainer().set(assignedKey, PersistentDataType.BYTE, (byte) 1);
                    finishRoll(player, selected);
                }
            }
        }.runTaskTimer(this, 0L, 4L);
    }

    // Rare is the minimum guaranteed rarity. Luck shifts weight toward higher tiers.
    private Relic rollRelic(Player player) {
        int luck = player.getPersistentDataContainer().getOrDefault(
            luckKey, PersistentDataType.INTEGER, 0);

        double bonus = luck / 100.0;
        double[] weights = {
            60.0 * (1.0 - bonus * 0.70),  // Rare
            25.0 * (1.0 - bonus * 0.35),  // Epic
            10.0 * (1.0 + bonus * 1.50),  // Legendary
            5.0  * (1.0 + bonus * 2.00)   // Mythic
        };

        double roll = random.nextDouble() * Arrays.stream(weights).sum();
        int tier = weights.length - 1;
        for (int i = 0; i < weights.length; i++) {
            roll -= weights[i];
            if (roll < 0) {
                tier = i;
                break;
            }
        }

        Rarity rarity = Rarity.values()[tier];
        List<Relic> choices = relics.stream().filter(r -> r.rarity() == rarity).toList();
        return choices.get(random.nextInt(choices.size()));
    }

    private void giveRelic(Player player, Relic relic) {
        player.getPersistentDataContainer().set(relicKey, PersistentDataType.STRING, relic.name());

        ItemStack item = new ItemStack(relic.icon());
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(relic.rarity().color + "" + ChatColor.BOLD + relic.name());
        meta.setLore(List.of(
            ChatColor.GRAY + "Veyndral Relic",
            ChatColor.GRAY + "Rarity: " + relic.rarity().color + relic.rarity().name(),
            ChatColor.GRAY + "Soulbound"
        ));
        meta.getPersistentDataContainer().set(relicKey, PersistentDataType.STRING, relic.name());
        item.setItemMeta(meta);
        player.getInventory().addItem(item);
    }

    private void finishRoll(Player player, Relic relic) {
        cleanup(player);
        player.sendTitle(relic.rarity().color + "" + ChatColor.BOLD + relic.name(),
            ChatColor.GRAY + "Your relic has awakened!", 10, 80, 20);
        player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);

        if (relic.rarity().ordinal() >= Rarity.EPIC.ordinal()) {
            ChatColor color = relic.rarity().color;
            Bukkit.broadcastMessage(ChatColor.DARK_RED + "[VEY NDRAL] " +
                ChatColor.YELLOW + player.getName() + ChatColor.GRAY + " awakened " +
                color + relic.name() + ChatColor.GRAY + "!");
            for (Player online : Bukkit.getOnlinePlayers()) {
                online.playSound(online.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.5f, 1f);
            }
        }
        player.sendMessage(ChatColor.GREEN + "Your relic has been permanently assigned.");
    }

    private void cleanup(Player player) {
        UUID id = player.getUniqueId();
        rolling.remove(id);
        player.setWalkSpeed(oldSpeed.getOrDefault(id, 0.2f));
        oldSpeed.remove(id);
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (!rolling.contains(event.getPlayer().getUniqueId()) || event.getTo() == null) return;
        if (event.getFrom().getX() != event.getTo().getX()
            || event.getFrom().getY() != event.getTo().getY()
            || event.getFrom().getZ() != event.getTo().getZ()) {
            event.setTo(event.getFrom());
        }
    }

    @EventHandler
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player p && rolling.contains(p.getUniqueId())) event.setCancelled(true);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player p && rolling.contains(p.getUniqueId())) event.setCancelled(true);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        if (rolling.contains(event.getPlayer().getUniqueId()) || isRelic(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player p && rolling.contains(p.getUniqueId())) event.setCancelled(true);
    }

    private boolean isRelic(ItemStack item) {
        return item != null && item.hasItemMeta()
            && item.getItemMeta().getPersistentDataContainer().has(relicKey, PersistentDataType.STRING);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("This command can only be used in-game.");
            return true;
        }
        if (rolling.contains(player.getUniqueId())) return true;

        String name = player.getPersistentDataContainer().get(relicKey, PersistentDataType.STRING);
        int luck = player.getPersistentDataContainer().getOrDefault(luckKey, PersistentDataType.INTEGER, 0);

        Inventory menu = Bukkit.createInventory(null, 27, ChatColor.DARK_RED + "Your Relic");

        ItemStack luckItem = new ItemStack(Material.GOLD_NUGGET);
        ItemMeta luckMeta = luckItem.getItemMeta();
        luckMeta.setDisplayName(ChatColor.YELLOW + "Luck: +" + luck + "%");
        luckMeta.setLore(List.of(ChatColor.GRAY + "Maximum Luck: 100%",
            ChatColor.GRAY + "Luck affected your initial relic roll."));
        luckItem.setItemMeta(luckMeta);
        menu.setItem(13, luckItem);

        if (name != null) {
            Relic relic = relics.stream().filter(r -> r.name().equals(name)).findFirst().orElse(null);
            if (relic != null) {
                ItemStack icon = new ItemStack(relic.icon());
                ItemMeta meta = icon.getItemMeta();
                meta.setDisplayName(relic.rarity().color + relic.name());
                meta.setLore(List.of(ChatColor.GRAY + "Rarity: " + relic.rarity().name(),
                    ChatColor.GRAY + "Your permanent relic."));
                icon.setItemMeta(meta);
                menu.setItem(11, icon);
            }
        }
        player.openInventory(menu);
        return true;
    }
}
