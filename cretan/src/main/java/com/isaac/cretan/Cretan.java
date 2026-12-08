package com.isaac.cretan;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/**
 * Cretan: the Crossbow of Destruction. A normal Cretan fires one explosive bolt (breaks after 2 shots);
 * Cretan Barrage fires one bolt that sets off rings of blasts out to 64 blocks (breaks after 1 shot).
 * Based on Cretan-Paper 1.5.1.
 */
public final class Cretan extends JavaPlugin implements Listener {

    static final int STEP = 12;          // blocks between barrage rings
    static final int OUTER_CENTER = 48;  // last ring radius (blasts reach 64 blocks)
    static final int RING_TICKS = 6;     // ticks between rings
    static final int MAX_BARRAGES = 4;
    static final float BLAST_POWER = 8.0f;

    private NamespacedKey marker;
    private NamespacedKey barrageKey;
    private NamespacedKey powerKey;
    private NamespacedKey chargeKey;
    private final List<Sequence> sequences = new ArrayList<>();
    private long clock;
    /** Set while our own terrain explosion runs: it pushes people but does no damage of its own. */
    private Location terrainBlast;

    record Shot(Location location, long tick) {}

    static final class Sequence {
        final UUID worldId;
        final UUID owner;
        final List<Shot> shots;
        final float charge;
        final int power;
        int index;

        Sequence(UUID worldId, UUID owner, List<Shot> shots, float charge, int power) {
            this.worldId = worldId;
            this.owner = owner;
            this.shots = shots;
            this.charge = charge;
            this.power = power;
        }
    }

    @Override
    public void onEnable() {
        marker = new NamespacedKey(this, "cretan");
        barrageKey = new NamespacedKey(this, "barrage");
        powerKey = new NamespacedKey(this, "power");
        chargeKey = new NamespacedKey(this, "charge");
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 1L, 1L);
        getLogger().info("Cretan ready: 64-block barrage, explosion power 8, knockback on.");
    }

    @Override
    public void onDisable() {
        sequences.clear();
        terrainBlast = null;
    }

    void tick() {
        clock++;
        Iterator<Sequence> it = sequences.iterator();
        while (it.hasNext()) {
            Sequence s = it.next();
            if (Bukkit.getWorld(s.worldId) == null) {
                it.remove();
                continue;
            }
            while (s.index < s.shots.size() && s.shots.get(s.index).tick() <= clock) {
                Shot shot = s.shots.get(s.index++);
                blast(shot.location(), Bukkit.getEntity(s.owner == null ? new UUID(0, 0) : s.owner), null, s.charge, s.power, true);
            }
            if (s.index >= s.shots.size()) {
                it.remove();
            }
        }
    }

    // ------------------------------------------------------------------ item and command

    static Component line(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    ItemStack bow(boolean barrage) {
        ItemStack item = new ItemStack(Material.CROSSBOW);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(marker, PersistentDataType.BYTE, (byte) 1);
        meta.getPersistentDataContainer().set(barrageKey, PersistentDataType.BYTE, (byte) (barrage ? 1 : 0));
        meta.displayName(line(barrage ? "Cretan Barrage" : "Cretan", NamedTextColor.GOLD));
        meta.lore(List.of(
                line("Crossbow of Destruction", NamedTextColor.GRAY),
                line(barrage ? "Explodes within a 64 block radius" : "One explosive shot", NamedTextColor.GRAY),
                line(barrage ? "Breaks after 1 shot" : "Breaks after 2 shots", NamedTextColor.RED)));
        ((Damageable) meta).setDamage(Material.CROSSBOW.getMaxDurability() - (barrage ? 1 : 2));
        if (barrage) {
            meta.addEnchant(Enchantment.POWER, 5, true);
        }
        item.setItemMeta(meta);
        return item;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Run this command as a player.");
            return true;
        }
        if (args.length > 1 || (args.length == 1 && !args[0].equalsIgnoreCase("normal") && !args[0].equalsIgnoreCase("barrage"))) {
            return false;
        }
        boolean barrage = args.length == 1 && args[0].equalsIgnoreCase("barrage");
        for (ItemStack left : p.getInventory().addItem(bow(barrage)).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
        p.sendMessage("Given: " + (barrage ? "Cretan Barrage" : "Cretan") + " crossbow. Load an arrow and fire.");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("normal", "barrage").stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        }
        return List.of();
    }

    // ------------------------------------------------------------------ shooting

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        ItemStack bow = e.getBow();
        if (bow == null || bow.getType() != Material.CROSSBOW || !bow.hasItemMeta() || !(e.getProjectile() instanceof AbstractArrow arrow)) {
            return;
        }
        PersistentDataContainer bowData = bow.getItemMeta().getPersistentDataContainer();
        if (bowData.getOrDefault(marker, PersistentDataType.BYTE, (byte) 0) != 1) {
            return;
        }
        float charge = (float) Math.clamp(arrow.getVelocity().length() / 3.0, 0.1, 1.0);
        PersistentDataContainer pdc = arrow.getPersistentDataContainer();
        pdc.set(marker, PersistentDataType.BYTE, (byte) 1);
        pdc.set(barrageKey, PersistentDataType.BYTE, bowData.getOrDefault(barrageKey, PersistentDataType.BYTE, (byte) 0));
        pdc.set(powerKey, PersistentDataType.INTEGER, Math.clamp(bow.getEnchantmentLevel(Enchantment.POWER), 0, 5));
        pdc.set(chargeKey, PersistentDataType.FLOAT, charge);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHit(ProjectileHitEvent e) {
        if (!(e.getEntity() instanceof AbstractArrow arrow)) {
            return;
        }
        PersistentDataContainer pdc = arrow.getPersistentDataContainer();
        if (pdc.getOrDefault(marker, PersistentDataType.BYTE, (byte) 0) != 1) {
            return;
        }
        if (e.getHitBlock() == null && e.getHitEntity() == null) {
            return;
        }
        pdc.remove(marker);
        e.setCancelled(true);
        float charge = Math.clamp(pdc.getOrDefault(chargeKey, PersistentDataType.FLOAT, 1.0f), 0.1f, 1.0f);
        int power = Math.clamp(pdc.getOrDefault(powerKey, PersistentDataType.INTEGER, 0), 0, 5);
        boolean barrage = pdc.getOrDefault(barrageKey, PersistentDataType.BYTE, (byte) 0) == 1;
        Location at = impactLocation(e);
        Entity owner = arrow.getShooter() instanceof Entity s ? s : null;
        if (barrage && sequences.size() < MAX_BARRAGES) {
            List<Shot> shots = new ArrayList<>();
            long t = clock;
            for (int r = STEP; r <= OUTER_CENTER; r += STEP) {
                t += RING_TICKS;
                int n = (int) Math.ceil(Math.PI * 2 * r / STEP);
                for (int i = 0; i < n; i++) {
                    double a = Math.PI * 2 * i / n;
                    shots.add(new Shot(surface(at.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r)), t + (long) i * RING_TICKS / n));
                }
            }
            sequences.add(new Sequence(at.getWorld().getUID(), owner == null ? null : owner.getUniqueId(), shots, charge, power));
        }
        arrow.remove();
        blast(at, owner, e.getHitEntity(), charge, power, barrage);
    }

    private Location impactLocation(ProjectileHitEvent e) {
        Projectile p = e.getEntity();
        Location loc = p.getLocation();
        Vector v = p.getVelocity();
        RayTraceResult hit = null;
        if (v.lengthSquared() > 1.0E-8) {
            double reach = v.length() + 1.0;
            if (e.getHitEntity() != null) {
                hit = e.getHitEntity().getBoundingBox().expand(0.3).rayTrace(loc.toVector(), v, reach);
            } else if (e.getHitBlock() != null) {
                hit = e.getHitBlock().rayTrace(loc, v, reach, FluidCollisionMode.NEVER);
            }
        }
        Location out = hit == null ? loc : hit.getHitPosition().toLocation(loc.getWorld());
        if (e.getHitBlockFace() != null) {
            out.add(e.getHitBlockFace().getDirection().multiply(0.15));
        }
        return out;
    }

    static boolean loaded(Location l) {
        return l.getWorld() != null && l.getWorld().isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4);
    }

    /** Puts a barrage blast on the ground (looks 4 up and 8 down). */
    static Location surface(Location l) {
        if (!loaded(l)) {
            return l;
        }
        World w = l.getWorld();
        for (int dy = 4; dy >= -8; dy--) {
            int y = l.getBlockY() + dy;
            if (y < w.getMinHeight() || y >= w.getMaxHeight() - 1) {
                continue;
            }
            Block b = w.getBlockAt(l.getBlockX(), y, l.getBlockZ());
            if (b.getType().isSolid() && !b.getRelative(0, 1, 0).getType().isSolid()) {
                return new Location(w, l.getX(), y + 1.15, l.getZ());
            }
        }
        return l;
    }

    // ------------------------------------------------------------------ damage

    static boolean fullProtection4(Player p) {
        for (ItemStack it : p.getInventory().getArmorContents()) {
            if (it == null || it.getEnchantmentLevel(Enchantment.PROTECTION) < 4) {
                return false;
            }
        }
        return true;
    }

    /** A fully drawn direct hit kills a player, unless they are at full health in full Protection IV (then 30). */
    static double directDamage(LivingEntity target, float charge, int power) {
        if (target instanceof Player p && charge >= 0.99f) {
            var max = p.getAttribute(Attribute.MAX_HEALTH);
            double maxHealth = max == null ? 20.0 : max.getValue();
            return p.getHealth() >= maxHealth && fullProtection4(p) ? 30.0 : 1000.0;
        }
        return (45 + 9 * power) * charge;
    }

    /** How much of the entity the blast can see (0..1), sampled like vanilla explosions. */
    static double exposure(Location from, Entity e) {
        BoundingBox box = e.getBoundingBox();
        double sx = 1.0 / (box.getWidthX() * 2.0 + 1.0);
        double sy = 1.0 / (box.getHeight() * 2.0 + 1.0);
        double sz = 1.0 / (box.getWidthZ() * 2.0 + 1.0);
        double ox = (1.0 - Math.floor(1.0 / sx) * sx) / 2.0;
        double oz = (1.0 - Math.floor(1.0 / sz) * sz) / 2.0;
        int clear = 0;
        int total = 0;
        for (double fx = 0; fx <= 1.0; fx += sx) {
            for (double fy = 0; fy <= 1.0; fy += sy) {
                for (double fz = 0; fz <= 1.0; fz += sz) {
                    Location p = new Location(from.getWorld(),
                            box.getMinX() + fx * box.getWidthX() + ox,
                            box.getMinY() + fy * box.getHeight(),
                            box.getMinZ() + fz * box.getWidthZ() + oz);
                    Vector d = from.toVector().subtract(p.toVector());
                    double len = d.length();
                    if (len < 1.0E-7 || from.getWorld().rayTraceBlocks(p, d, len, FluidCollisionMode.NEVER, false) == null) {
                        clear++;
                    }
                    total++;
                }
            }
        }
        return total == 0 ? 0 : (double) clear / total;
    }

    private void blast(Location at, Entity owner, Entity direct, float charge, int power, boolean barrage) {
        if (!loaded(at) || !at.getWorld().getWorldBorder().isInside(at)) {
            return;
        }
        World w = at.getWorld();
        Entity source = owner != null && owner.isValid() && owner.getWorld().equals(w) ? owner : null;
        double radius = 12.0 * charge;
        Set<Entity> near = new HashSet<>(w.getNearbyEntities(at, radius, radius, radius));
        if (direct != null) {
            near.add(direct);
        }
        for (Entity ent : near) {
            if (!(ent instanceof LivingEntity le) || le.isDead()) {
                continue;
            }
            if (ent instanceof Player p && (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR)) {
                continue;
            }
            double d = ent.getBoundingBox().getCenter().distance(at.toVector());
            double dmg;
            if (barrage && (ent == direct || d <= 3.0)) {
                dmg = 1000.0;
            } else if (ent == direct) {
                dmg = directDamage(le, charge, power);
            } else {
                dmg = (30 + 4 * power) * charge * Math.max(0.0, 1.0 - d / radius) * exposure(at, ent);
            }
            if (dmg <= 0) {
                continue;
            }
            DamageSource.Builder b = DamageSource.builder(DamageType.FIREWORKS).withDamageLocation(at);
            if (source != null && source != ent) {
                b.withCausingEntity(source).withDirectEntity(source);
            }
            le.damage(dmg, b.build());
        }
        Location previous = terrainBlast;
        terrainBlast = at;
        try {
            w.createExplosion(at, BLAST_POWER * charge, false, true, source);
        } finally {
            terrainBlast = previous;
        }
    }

    /** The terrain explosion only breaks blocks and pushes; our own damage above is the damage. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTerrainDamage(EntityDamageEvent e) {
        if (terrainBlast != null && e.getEntity().getWorld().equals(terrainBlast.getWorld())
                && (e.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
                || e.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION)) {
            e.setDamage(0.0);
        }
    }
}
