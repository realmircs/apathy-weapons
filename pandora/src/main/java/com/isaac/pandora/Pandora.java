package com.isaac.pandora;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Pandora: four single-use trapped chests. Place one; when anyone opens it, it vanishes (its contents spill out)
 * and every other player within 256 blocks gets its effect. Whoever placed it is immune.
 * Mining it gives the Pandora chest back. Paper port of the Fabric mod (Pandora 2.0.0).
 */
public final class Pandora extends JavaPlugin implements Listener {

    static final double RADIUS = 256.0;
    static final String[] ROMANS = {"I", "II", "III", "IV"};
    static final PotionEffectType[] EFFECTS = {
            PotionEffectType.BLINDNESS, PotionEffectType.SLOWNESS, PotionEffectType.POISON, PotionEffectType.MINING_FATIGUE};
    static final int[] DURATIONS = {12000, 300, 140, 400};
    static final int[] AMPLIFIERS = {0, 1, 0, 0};
    static final String[] LORE = {
            "Blindness · 10 minutes", "Slowness II · 15 seconds", "Poison I · 7 seconds", "Mining Fatigue I · 20 seconds"};

    private NamespacedKey modeKey;
    private NamespacedKey ownerKey;

    @Override
    public void onEnable() {
        modeKey = new NamespacedKey(this, "mode");
        ownerKey = new NamespacedKey(this, "owner");
        getServer().getPluginManager().registerEvents(this, this);
    }

    // ------------------------------------------------------------------ items

    ItemStack box(int mode) {
        ItemStack item = new ItemStack(Material.TRAPPED_CHEST);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(modeKey, PersistentDataType.INTEGER, mode);
        meta.customName(Component.text("Pandora " + ROMANS[mode - 1], NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Place, then open · Single use", NamedTextColor.GRAY),
                Component.text(LORE[mode - 1] + " · 256 blocks", NamedTextColor.GRAY)));
        item.setItemMeta(meta);
        return item;
    }

    static int valid(Integer m) {
        return m != null && m >= 1 && m <= 4 ? m : 0;
    }

    int mode(ItemStack item) {
        if (item == null || item.getType() != Material.TRAPPED_CHEST || !item.hasItemMeta()) {
            return 0;
        }
        return valid(item.getItemMeta().getPersistentDataContainer().get(modeKey, PersistentDataType.INTEGER));
    }

    int mode(BlockState state) {
        if (!(state instanceof Chest c) || state.getType() != Material.TRAPPED_CHEST) {
            return 0;
        }
        return valid(c.getPersistentDataContainer().get(modeKey, PersistentDataType.INTEGER));
    }

    // ------------------------------------------------------------------ command

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Only players can be given Pandora.");
            return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("all")) {
            for (int m = 1; m <= 4; m++) {
                for (ItemStack left : p.getInventory().addItem(box(m)).values()) {
                    p.getWorld().dropItem(p.getLocation(), left);
                }
            }
            return true;
        }
        int mode = 1;
        int count = 1;
        if (args.length >= 1) {
            mode = parseMode(args[0]);
            if (mode == 0) {
                p.sendMessage(Component.text("/pandora [I|II|III|IV] [count 1-64]   /pandora all", NamedTextColor.GOLD));
                return true;
            }
        }
        if (args.length >= 2) {
            try {
                count = Integer.parseInt(args[1]);
            } catch (NumberFormatException e) {
                count = 0;
            }
            if (count < 1 || count > 64) {
                p.sendMessage(Component.text("Count must be 1 to 64.", NamedTextColor.RED));
                return true;
            }
        }
        ItemStack item = box(mode);
        item.setAmount(count);
        for (ItemStack left : p.getInventory().addItem(item).values()) {
            p.getWorld().dropItem(p.getLocation(), left);
        }
        return true;
    }

    static int parseMode(String s) {
        String a = s.toUpperCase(Locale.ROOT);
        for (int i = 0; i < 4; i++) {
            if (a.equals(ROMANS[i]) || a.equals(String.valueOf(i + 1))) {
                return i + 1;
            }
        }
        return 0;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("all", "I", "II", "III", "IV").stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        }
        return List.of();
    }

    // ------------------------------------------------------------------ placing arms the chest

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        int mode = mode(e.getItemInHand());
        if (mode == 0 || e.getBlockPlaced().getType() != Material.TRAPPED_CHEST) {
            return;
        }
        if (e.getBlockPlaced().getState() instanceof Chest c) {
            PersistentDataContainer pdc = c.getPersistentDataContainer();
            pdc.set(modeKey, PersistentDataType.INTEGER, mode);
            pdc.set(ownerKey, PersistentDataType.STRING, e.getPlayer().getUniqueId().toString());
            c.update();
        }
        // single use even in creative
        if (e.getPlayer().getGameMode() == GameMode.CREATIVE) {
            ItemStack hand = e.getPlayer().getInventory().getItem(e.getHand());
            if (mode(hand) == mode) {
                hand.setAmount(hand.getAmount() - 1);
                e.getPlayer().getInventory().setItem(e.getHand(), hand.getAmount() > 0 ? hand : null);
            }
        }
    }

    // ------------------------------------------------------------------ opening sets it off

    @EventHandler(priority = EventPriority.HIGH)
    public void onOpen(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null
                || e.getClickedBlock().getType() != Material.TRAPPED_CHEST) {
            return;
        }
        if (e.useInteractedBlock() == Event.Result.DENY) {
            return; // a protection plugin said no
        }
        Player p = e.getPlayer();
        if (p.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        // like vanilla: crouching with something in hand places/uses the item instead of opening
        if (p.isSneaking() && (!p.getInventory().getItemInMainHand().getType().isAir()
                || !p.getInventory().getItemInOffHand().getType().isAir())) {
            return;
        }
        if (!(e.getClickedBlock().getState() instanceof Chest chest)) {
            return;
        }
        List<Block> halves = halves(chest);
        boolean armed = false;
        for (Block b : halves) {
            armed |= mode(b.getState()) > 0;
        }
        if (!armed || chest.isBlocked()) {
            return;
        }
        e.setCancelled(true);
        for (Block b : halves) {
            detonate(b, p);
        }
    }

    List<Block> halves(Chest chest) {
        List<Block> out = new ArrayList<>();
        out.add(chest.getBlock());
        InventoryHolder holder = chest.getInventory().getHolder();
        if (holder instanceof DoubleChest dc) {
            for (InventoryHolder side : new InventoryHolder[]{dc.getLeftSide(), dc.getRightSide()}) {
                if (side instanceof Chest c && !c.getBlock().equals(chest.getBlock())) {
                    out.add(c.getBlock());
                }
            }
        }
        return out;
    }

    void detonate(Block block, Player opener) {
        BlockState state = block.getState();
        int mode = mode(state);
        if (mode == 0) {
            return;
        }
        UUID owner;
        try {
            owner = UUID.fromString(((Chest) state).getPersistentDataContainer().getOrDefault(ownerKey, PersistentDataType.STRING, ""));
        } catch (IllegalArgumentException ex) {
            return;
        }
        World w = block.getWorld();
        Location center = block.getLocation().add(0.5, 0.5, 0.5);
        spill(((Chest) state).getBlockInventory(), center);
        block.setType(Material.AIR, true);
        int hit = unleash(owner, w, center, mode);
        w.playSound(center, Sound.BLOCK_CHEST_OPEN, SoundCategory.BLOCKS, 1.5f, 0.5f);
        w.spawnParticle(Particle.SMOKE, center, 70, 1.5, 0.8, 1.5, 0.03, null, true);
        if (opener != null) {
            opener.sendActionBar(Component.text("Pandora " + ROMANS[mode - 1] + " opened — " + hit + " player" + (hit == 1 ? "" : "s") + " affected."));
        }
    }

    static void spill(Inventory inv, Location at) {
        for (ItemStack it : inv.getContents()) {
            if (it != null && !it.getType().isAir()) {
                at.getWorld().dropItemNaturally(at, it);
            }
        }
        inv.clear();
    }

    int unleash(UUID owner, World w, Location center, int mode) {
        int count = 0;
        for (Player p : w.getPlayers()) {
            if (p.getUniqueId().equals(owner) || p.isDead() || p.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            if (p.getLocation().distanceSquared(center) > RADIUS * RADIUS) {
                continue;
            }
            p.addPotionEffect(new PotionEffect(EFFECTS[mode - 1], DURATIONS[mode - 1], AMPLIFIERS[mode - 1], false, true, true));
            if (mode == 1) {
                p.setSprinting(false);
            }
            count++;
        }
        return count;
    }

    // ------------------------------------------------------------------ breaking gives the Pandora chest back

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(BlockDropItemEvent e) {
        int mode = mode(e.getBlockState());
        if (mode == 0) {
            return;
        }
        for (Item drop : e.getItems()) {
            ItemStack it = drop.getItemStack();
            if (it.getType() == Material.TRAPPED_CHEST && mode(it) == 0) {
                ItemStack back = box(mode);
                back.setAmount(it.getAmount());
                drop.setItemStack(back);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        exploded(e.blockList());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        exploded(e.blockList());
    }

    /** An explosion does not set a Pandora chest off: it breaks it and drops the chest (and contents) instead. */
    void exploded(List<Block> blocks) {
        Iterator<Block> it = blocks.iterator();
        while (it.hasNext()) {
            Block b = it.next();
            if (b.getType() != Material.TRAPPED_CHEST) {
                continue;
            }
            BlockState state = b.getState();
            int mode = mode(state);
            if (mode == 0) {
                continue;
            }
            it.remove();
            Location at = b.getLocation().add(0.5, 0.5, 0.5);
            spill(((Chest) state).getBlockInventory(), at);
            b.setType(Material.AIR, true);
            b.getWorld().dropItemNaturally(at, box(mode));
        }
    }
}
