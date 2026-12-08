package com.isaac.cretan;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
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
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import io.papermc.paper.event.entity.EntityKnockbackEvent;

/**
 * Cretan: a bow whose arrows explode where they land; the Barrage version (or crouching on release)
 * adds four more blasts walking forward along the arrow's path.
 * Paper port of the Fabric mod (Cretan 1.0.0).
 */
public final class Cretan extends JavaPlugin implements Listener {

    static final int FOLLOWUP_TICKS = 8;
    static final int MAX_SEQUENCES = 32;

    private NamespacedKey bowKey;
    private NamespacedKey barrageKey;
    private NamespacedKey chargeKey;
    private NamespacedKey burstKey;
    private NamespacedKey powerKey;
    private NamespacedKey flameKey;
    private final List<Sequence> sequences = new ArrayList<>();
    /** While true, our own terrain explosions hurt and push nobody. */
    private boolean terrainOnly = false;

    private static final class Sequence {
        final World world;
        final UUID owner;
        final List<Vector> centers;
        final float charge;
        final int power;
        final boolean flame;
        int index = 0;
        int nextTick;

        Sequence(World world, UUID owner, List<Vector> centers, float charge, int power, boolean flame) {
            this.world = world;
            this.owner = owner;
            this.centers = centers;
            this.charge = charge;
            this.power = power;
            this.flame = flame;
            this.nextTick = Bukkit.getCurrentTick() + FOLLOWUP_TICKS;
        }
    }

    @Override
    public void onEnable() {
        bowKey = new NamespacedKey(this, "bow");
        barrageKey = new NamespacedKey(this, "barrage");
        chargeKey = new NamespacedKey(this, "charge");
        burstKey = new NamespacedKey(this, "burst");
        powerKey = new NamespacedKey(this, "power");
        flameKey = new NamespacedKey(this, "flame");
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 1L, 1L);
    }

    @Override
    public void onDisable() {
        sequences.clear();
    }

    // ------------------------------------------------------------------ item

    ItemStack bow(boolean barrage) {
        ItemStack item = new ItemStack(Material.BOW);
        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(bowKey, PersistentDataType.BYTE, (byte) 1);
        pdc.set(barrageKey, PersistentDataType.BYTE, (byte) (barrage ? 1 : 0));
        meta.customName(Component.text(barrage ? "Cretan Barrage" : "Cretan")
                .color(NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Bow of Destruction", NamedTextColor.GRAY),
                Component.text(barrage ? "Five explosions with each shot" : "Crouch on release for five explosions", NamedTextColor.GRAY)));
        meta.addEnchant(Enchantment.POWER, 5, true);
        meta.addEnchant(Enchantment.FLAME, 1, true);
        item.setItemMeta(meta);
        return item;
    }

    boolean isCretan(ItemStack item) {
        return item != null && item.getType() == Material.BOW && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(bowKey, PersistentDataType.BYTE);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Only players can be given Cretan.");
            return true;
        }
        boolean barrage = args.length >= 1 && args[0].equalsIgnoreCase("barrage");
        for (ItemStack left : p.getInventory().addItem(bow(barrage)).values()) {
            p.getWorld().dropItem(p.getLocation(), left);
        }
        p.sendActionBar(Component.text("Cretan ready. Use arrows; fully draw for maximum power."));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return args.length == 1 && "barrage".startsWith(args[0].toLowerCase()) ? List.of("barrage") : List.of();
    }

    // ------------------------------------------------------------------ shooting

    /** The arrow remembers how hard it was drawn and what the bow had. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (!isCretan(e.getBow()) || !(e.getProjectile() instanceof AbstractArrow arrow)) {
            return;
        }
        ItemStack bow = e.getBow();
        boolean barrage = bow.getItemMeta().getPersistentDataContainer().getOrDefault(barrageKey, PersistentDataType.BYTE, (byte) 0) == 1;
        boolean sneaking = e.getEntity() instanceof Player p && p.isSneaking();
        PersistentDataContainer pdc = arrow.getPersistentDataContainer();
        pdc.set(chargeKey, PersistentDataType.FLOAT, Math.clamp(e.getForce(), 0.1f, 1.0f));
        pdc.set(burstKey, PersistentDataType.BYTE, (byte) (barrage || sneaking ? 1 : 0));
        pdc.set(powerKey, PersistentDataType.INTEGER, Math.clamp(bow.getEnchantmentLevel(Enchantment.POWER), 0, 5));
        pdc.set(flameKey, PersistentDataType.BYTE, (byte) (bow.getEnchantmentLevel(Enchantment.FLAME) > 0 ? 1 : 0));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(ProjectileHitEvent e) {
        if (!(e.getEntity() instanceof AbstractArrow arrow)) {
            return;
        }
        PersistentDataContainer pdc = arrow.getPersistentDataContainer();
        if (!pdc.has(chargeKey, PersistentDataType.FLOAT)) {
            return;
        }
        if (e.getHitBlock() == null && e.getHitEntity() == null) {
            return;
        }
        e.setCancelled(true);
        if (!arrow.isValid()) {
            return;
        }
        World w = arrow.getWorld();
        float charge = Math.clamp(pdc.getOrDefault(chargeKey, PersistentDataType.FLOAT, 1f), 0.1f, 1f);
        boolean burst = pdc.getOrDefault(burstKey, PersistentDataType.BYTE, (byte) 0) == 1;
        int power = pdc.getOrDefault(powerKey, PersistentDataType.INTEGER, 5);
        boolean flame = pdc.getOrDefault(flameKey, PersistentDataType.BYTE, (byte) 0) == 1;
        Vector vel = arrow.getVelocity();
        Vector at = hitPoint(arrow, e);
        Entity direct = e.getHitEntity();

        Vector dir = new Vector(vel.getX(), 0, vel.getZ());
        if (dir.lengthSquared() < 1.0E-4) {
            dir = new Vector(0, 0, 1);
        }
        dir.normalize();
        UUID owner = arrow.getShooter() instanceof Entity s ? s.getUniqueId() : null;
        if (burst && sequences.size() < MAX_SEQUENCES) {
            List<Vector> centers = new ArrayList<>();
            for (int i = 1; i <= 4; i++) {
                centers.add(surface(w, at.clone().add(dir.clone().multiply(i * 4))));
            }
            sequences.add(new Sequence(w, owner, centers, charge, power, flame));
        }
        arrow.remove();
        blast(w, at, owner, direct, charge, power, flame);
    }

    /** Where the arrow touched, nudged 0.15 out of the block face it hit. */
    Vector hitPoint(AbstractArrow arrow, ProjectileHitEvent e) {
        Location loc = arrow.getLocation();
        Vector pos = loc.toVector();
        if (e.getHitEntity() != null) {
            BoundingBox box = e.getHitEntity().getBoundingBox();
            RayTraceResult r = box.rayTrace(pos, arrow.getVelocity().lengthSquared() > 1e-6 ? arrow.getVelocity() : new Vector(0, -1, 0), 8);
            return r != null ? r.getHitPosition() : box.getCenter();
        }
        Block block = e.getHitBlock();
        Vector v = arrow.getVelocity();
        if (block != null && v.lengthSquared() > 1e-6) {
            RayTraceResult r = block.rayTrace(loc.clone().subtract(v.clone().normalize().multiply(1.5)), v, 4, FluidCollisionMode.NEVER);
            if (r != null) {
                pos = r.getHitPosition();
            }
        }
        if (e.getHitBlockFace() != null) {
            pos.add(e.getHitBlockFace().getDirection().multiply(0.15));
        }
        return pos;
    }

    /** Snap a follow-up blast onto the ground nearby (looks 4 up and 8 down). */
    Vector surface(World w, Vector v) {
        int x = v.getBlockX();
        int y = v.getBlockY();
        int z = v.getBlockZ();
        if (!w.isChunkLoaded(x >> 4, z >> 4)) {
            return v;
        }
        for (int dy = 4; dy >= -8; dy--) {
            int by = y + dy;
            if (by < w.getMinHeight() || by + 1 >= w.getMaxHeight()) {
                continue;
            }
            if (w.getBlockAt(x, by, z).getType().isOccluding() && !w.getBlockAt(x, by + 1, z).getType().isOccluding()) {
                return new Vector(v.getX(), by + 1.15, v.getZ());
            }
        }
        return v;
    }

    // ------------------------------------------------------------------ explosions

    void tick() {
        int now = Bukkit.getCurrentTick();
        int budget = 4;
        Iterator<Sequence> it = sequences.iterator();
        while (it.hasNext() && budget > 0) {
            Sequence s = it.next();
            if (now < s.nextTick) {
                continue;
            }
            blast(s.world, s.centers.get(s.index++), s.owner, null, s.charge, s.power, s.flame);
            s.nextTick = now + FOLLOWUP_TICKS;
            budget--;
            if (s.index >= s.centers.size()) {
                it.remove();
            }
        }
    }

    void blast(World w, Vector at, UUID ownerId, Entity direct, float charge, int power, boolean flame) {
        Location loc = at.toLocation(w);
        if (!w.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4) || !w.getWorldBorder().isInside(loc)) {
            return;
        }
        Entity owner = ownerId == null ? null : Bukkit.getEntity(ownerId);
        if (owner != null && owner.getWorld() != w) {
            owner = null;
        }
        DamageSource.Builder b = DamageSource.builder(owner instanceof Player ? DamageType.PLAYER_EXPLOSION : DamageType.EXPLOSION)
                .withDamageLocation(loc);
        if (owner != null) {
            b.withCausingEntity(owner).withDirectEntity(owner);
        }
        DamageSource src = b.build();
        double radius = 12.0 * charge;
        Set<Entity> hit = new HashSet<>();
        for (Entity ent : w.getNearbyEntities(loc, radius, radius, radius)) {
            if (ent instanceof LivingEntity le && !le.isDead() && !(le instanceof Player p && p.getGameMode() == GameMode.SPECTATOR)) {
                hit.add(ent);
            }
        }
        if (direct instanceof LivingEntity && !direct.isDead()) {
            hit.add(direct);
        }
        for (Entity ent : hit) {
            LivingEntity le = (LivingEntity) ent;
            double dmg;
            if (ent == direct) {
                dmg = (45 + 9 * power) * charge;
            } else {
                double d = le.getBoundingBox().getCenter().distance(at);
                dmg = (30 + 4 * power) * charge * Math.max(0.0, 1.0 - d / radius) * seen(w, at, le);
            }
            if (dmg > 0) {
                double before = le.getHealth();
                le.damage(dmg, src);
                if (flame && (le.getHealth() < before || le.isDead())) {
                    le.setFireTicks(Math.max(le.getFireTicks(), 80));
                }
            }
        }
        terrainOnly = true;
        try {
            w.createExplosion(owner, loc, 6.5f * charge, flame, true, true);
        } finally {
            terrainOnly = false;
        }
    }

    /** How much of the entity the blast can see (0..1), like vanilla explosions: a 3x3x3 grid of rays. */
    static double seen(World w, Vector from, LivingEntity le) {
        BoundingBox box = le.getBoundingBox();
        int total = 0;
        int clear = 0;
        for (int ix = 0; ix <= 2; ix++) {
            for (int iy = 0; iy <= 2; iy++) {
                for (int iz = 0; iz <= 2; iz++) {
                    Vector p = new Vector(
                            box.getMinX() + box.getWidthX() * ix / 2.0,
                            box.getMinY() + box.getHeight() * iy / 2.0,
                            box.getMinZ() + box.getWidthZ() * iz / 2.0);
                    Vector d = p.clone().subtract(from);
                    double len = d.length();
                    total++;
                    if (len < 1e-3) {
                        clear++;
                        continue;
                    }
                    RayTraceResult r = w.rayTraceBlocks(from.toLocation(w), d.multiply(1.0 / len), len, FluidCollisionMode.NEVER, true);
                    if (r == null) {
                        clear++;
                    }
                }
            }
        }
        return total == 0 ? 0 : (double) clear / total;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTerrainDamage(EntityDamageEvent e) {
        if (terrainOnly && (e.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
                || e.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTerrainKnockback(EntityKnockbackEvent e) {
        if (terrainOnly && e.getCause() == EntityKnockbackEvent.Cause.EXPLOSION) {
            e.setCancelled(true);
        }
    }
}
