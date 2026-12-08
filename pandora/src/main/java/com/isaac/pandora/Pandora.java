package com.isaac.pandora;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerToggleSprintEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.UseCooldownComponent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Pandora: a box that blinds every other player within 64 blocks for 30 seconds and stops them sprinting.
 * Paper port of the Fabric mod (Pandora 1.0.0).
 */
public final class Pandora extends JavaPlugin implements Listener {

    static final double RANGE = 64;
    static final int DURATION_TICKS = 600;
    static final int COOLDOWN_SECONDS = 30;

    private NamespacedKey key;
    private NamespacedKey cooldownGroup;
    /** Player -> server tick when the effect ends. */
    private final Map<UUID, Integer> affected = new HashMap<>();

    @Override
    public void onEnable() {
        key = new NamespacedKey(this, "box");
        cooldownGroup = new NamespacedKey("pandora", "box");
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 1L, 1L);
    }

    @Override
    public void onDisable() {
        affected.clear();
    }

    ItemStack box() {
        ItemStack item = new ItemStack(Material.TRAPPED_CHEST);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        meta.customName(Component.text("Pandora").decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Right-click to unleash blindness", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("64 blocks · 30 seconds · No sprinting", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        UseCooldownComponent cd = meta.getUseCooldown();
        cd.setCooldownSeconds(COOLDOWN_SECONDS);
        cd.setCooldownGroup(cooldownGroup);
        meta.setUseCooldown(cd);
        item.setItemMeta(meta);
        return item;
    }

    boolean isBox(ItemStack item) {
        return item != null && item.getType() == Material.TRAPPED_CHEST && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Only players can be given Pandora.");
            return true;
        }
        for (ItemStack left : p.getInventory().addItem(box()).values()) {
            p.getWorld().dropItem(p.getLocation(), left);
        }
        p.sendActionBar(Component.text("Pandora ready."));
        return true;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (e.getHand() == null || !isBox(e.getItem())) {
            return;
        }
        e.setCancelled(true);
        open(e.getPlayer(), e.getHand());
    }

    /** The box is never placed as a chest. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlace(BlockPlaceEvent e) {
        if (isBox(e.getItemInHand())) {
            e.setCancelled(true);
        }
    }

    void open(Player p, EquipmentSlot hand) {
        ItemStack item = p.getInventory().getItem(hand);
        if (p.getGameMode() == GameMode.SPECTATOR || p.hasCooldown(item)) {
            return;
        }
        int until = Bukkit.getCurrentTick() + DURATION_TICKS;
        int count = 0;
        for (Player other : p.getWorld().getPlayers()) {
            if (other == p || other.isDead() || other.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            if (other.getLocation().distanceSquared(p.getLocation()) > RANGE * RANGE) {
                continue;
            }
            affected.merge(other.getUniqueId(), until, Math::max);
            apply(other, DURATION_TICKS);
            count++;
        }
        p.setCooldown(item, COOLDOWN_SECONDS * 20);
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_CHEST_OPEN, SoundCategory.PLAYERS, 1.5f, 0.5f);
        p.getWorld().spawnParticle(Particle.SMOKE, p.getLocation().add(0, 1, 0), 70, 0.6, 0.6, 0.6, 0.02);
        p.sendActionBar(Component.text("Pandora opened — " + count + " player(s) affected."));
        p.swingHand(hand);
    }

    void apply(Player p, int ticks) {
        PotionEffect cur = p.getPotionEffect(PotionEffectType.BLINDNESS);
        if (cur == null || (cur.getDuration() >= 0 && cur.getDuration() < ticks - 20)) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, ticks, 0, false, false, true));
        }
        if (p.isSprinting()) {
            p.setSprinting(false);
        }
    }

    void tick() {
        int now = Bukkit.getCurrentTick();
        Iterator<Map.Entry<UUID, Integer>> it = affected.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Integer> en = it.next();
            int left = en.getValue() - now;
            if (left <= 0) {
                it.remove();
                continue;
            }
            Player p = Bukkit.getPlayer(en.getKey());
            if (p != null && !p.isDead()) {
                apply(p, left);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSprint(PlayerToggleSprintEvent e) {
        if (e.isSprinting() && affected.containsKey(e.getPlayer().getUniqueId())) {
            e.setCancelled(true);
        }
    }
}
