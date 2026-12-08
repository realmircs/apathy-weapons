package com.isaac.lances;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.ExplosionResult;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import io.papermc.paper.event.entity.EntityKnockbackEvent;

/**
 * Lances: single-use fishing-rod weapons that call strikes from the sky.
 * "Lance" = one strike that carves a deep crater; "Lance Barrage" = a wide storm of strikes.
 * Paper port of the Fabric mod (Lances 1.2.0).
 */
public final class Lances extends JavaPlugin implements Listener, TabCompleter {

    private NamespacedKey modeKey;
    private Settings settings;
    private final List<Storm> storms = new ArrayList<>();
    /** While true, our own terrain explosions hurt and push nobody. */
    private boolean terrainOnly = false;
    /** Who was last hurt by a Lance and by whom (for the death message). */
    private final Map<UUID, LastHit> lastHits = new HashMap<>();

    private record LastHit(String ownerName, int tick) {}

    @Override
    public void onEnable() {
        modeKey = new NamespacedKey(this, "mode");
        saveDefaultConfig();
        if (!loadSettings()) {
            settings = new Settings();
        }
        getServer().getPluginManager().registerEvents(this, this);
        var cmd = getCommand("lance");
        cmd.setExecutor(this);
        cmd.setTabCompleter(this);
        getServer().getScheduler().runTaskTimer(this, () -> storms.removeIf(Storm::tick), 1L, 1L);
        getLogger().info("Lances ready: /lance single | /lance barrage");
    }

    @Override
    public void onDisable() {
        storms.clear();
    }

    // ------------------------------------------------------------------ settings

    boolean loadSettings() {
        reloadConfig();
        try {
            Settings s = Settings.from(getConfig());
            s.validate();
            settings = s;
            return true;
        } catch (Exception e) {
            getLogger().severe("Invalid config.yml, keeping the previous settings: " + e.getMessage());
            return false;
        }
    }

    // ------------------------------------------------------------------ items

    ItemStack rod(String mode) {
        ItemStack item = new ItemStack(Material.FISHING_ROD);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(modeKey, PersistentDataType.STRING, mode);
        meta.customName(Component.text(mode.equals("single") ? "Lance" : "Lance Barrage")
                .color(NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false).decoration(TextDecoration.BOLD, false));
        if (meta instanceof Damageable d) {
            d.setDamage(Material.FISHING_ROD.getMaxDurability() - 1);
        }
        meta.setEnchantmentGlintOverride(mode.equals("barrage"));
        item.setItemMeta(meta);
        return item;
    }

    String mode(ItemStack item) {
        if (item == null || item.getType() != Material.FISHING_ROD || !item.hasItemMeta()) {
            return "";
        }
        String m = item.getItemMeta().getPersistentDataContainer().get(modeKey, PersistentDataType.STRING);
        return "single".equals(m) || "barrage".equals(m) ? m : "";
    }

    // ------------------------------------------------------------------ commands

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("reload")) {
            if (loadSettings()) {
                sender.sendMessage(Component.text("Lances settings reloaded.", NamedTextColor.GREEN));
            } else {
                sender.sendMessage(Component.text("Invalid config. Previous settings kept; see the server log.", NamedTextColor.RED));
            }
            return true;
        }
        if (args.length >= 1 && (args[0].equalsIgnoreCase("single") || args[0].equalsIgnoreCase("barrage"))) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage("Only players can be given Lances.");
                return true;
            }
            int count = 1;
            if (args.length >= 2) {
                try {
                    count = Integer.parseInt(args[1]);
                } catch (NumberFormatException e) {
                    count = -1;
                }
                if (count < 1 || count > 36) {
                    sender.sendMessage(Component.text("Count must be 1 to 36.", NamedTextColor.RED));
                    return true;
                }
            }
            String mode = args[0].toLowerCase();
            for (int i = 0; i < count; i++) {
                for (ItemStack left : p.getInventory().addItem(rod(mode)).values()) {
                    p.getWorld().dropItem(p.getLocation(), left);
                }
            }
            p.sendActionBar(Component.text("Restocked " + count + " " + (mode.equals("single") ? "Lance" : "Lance Barrage") + "."));
            return true;
        }
        sender.sendMessage(Component.text("/" + label + " single|barrage [count]   /" + label + " reload", NamedTextColor.GOLD));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("single", "barrage", "reload").stream().filter(s -> s.startsWith(args[0].toLowerCase())).toList();
        }
        return List.of();
    }

    // ------------------------------------------------------------------ using a Lance

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (e.getHand() == null || mode(e.getItem()).isEmpty()) {
            return;
        }
        e.setCancelled(true);
        use(e.getPlayer(), e.getHand());
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        ItemStack item = e.getPlayer().getInventory().getItem(e.getHand());
        if (mode(item).isEmpty()) {
            return;
        }
        e.setCancelled(true);
        use(e.getPlayer(), e.getHand());
    }

    /** A Lance is never cast as a normal fishing rod. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() == PlayerFishEvent.State.FISHING && e.getHand() != null
                && !mode(e.getPlayer().getInventory().getItem(e.getHand())).isEmpty()) {
            e.setCancelled(true);
        }
    }

    void use(Player p, EquipmentSlot hand) {
        ItemStack item = p.getInventory().getItem(hand);
        String mode = mode(item);
        if (mode.isEmpty() || p.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        if (p.hasCooldown(item)) {
            return;
        }
        if (storms.size() >= settings.maxActiveStrikes) {
            p.sendActionBar(Component.text("Strike queue full. Wait for the current strikes."));
            return;
        }
        Location target = target(p, settings.targetingRange);
        if (target == null) {
            p.sendActionBar(Component.text("Aim at a loaded block or entity within " + settings.targetingRange + " blocks."));
            return;
        }
        storms.add(new Storm(target.getWorld(), p.getUniqueId(), target.toVector(), mode.equals("barrage"), settings));
        p.setCooldown(item, settings.cooldownTicks);
        p.swingHand(hand);
        if (p.getGameMode() != GameMode.CREATIVE) {
            item.setAmount(item.getAmount() - 1);
            p.getInventory().setItem(hand, item.getAmount() > 0 ? item : null);
        }
    }

    /** First block or entity the player looks at, only through loaded chunks. */
    Location target(Player p, int range) {
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection();
        World w = p.getWorld();
        double reach = 0;
        for (int i = 1; i <= range; i++) {
            Location at = eye.clone().add(dir.clone().multiply(i));
            if (!w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                break;
            }
            reach = i;
        }
        if (reach < 1) {
            return null;
        }
        RayTraceResult hit = w.rayTrace(eye, dir, reach, FluidCollisionMode.ALWAYS, false, 0.0,
                ent -> ent != p && !(ent instanceof Player pl && pl.getGameMode() == GameMode.SPECTATOR));
        if (hit == null) {
            return null;
        }
        return hit.getHitPosition().toLocation(w);
    }

    // ------------------------------------------------------------------ effects

    boolean loaded(World w, double x, double z) {
        return w.isChunkLoaded((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
    }

    void bolt(World w, Vector at) {
        if (loaded(w, at.getX(), at.getZ())) {
            w.strikeLightningEffect(at.toLocation(w));
        }
    }

    /** An explosion that only breaks blocks (no damage, no knockback). Goes through protection plugins. */
    void terrain(World w, Player owner, Vector at, float power) {
        if (!settings.destroyBlocks || power <= 0 || !loaded(w, at.getX(), at.getZ())) {
            return;
        }
        terrainOnly = true;
        try {
            w.createExplosion(owner, at.clone().add(new Vector(0, 0.1, 0)).toLocation(w), power, false, true, true);
        } finally {
            terrainOnly = false;
        }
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

    /**
     * Damage everyone in range. Explosion damage, so armour, Blast Protection and Resistance all reduce it.
     * flat = a tall cylinder (barrage); otherwise a sphere around the hit point.
     */
    void pulse(World w, Player owner, Vector c, double radius, double halfHeight, double damage, boolean flat) {
        DamageSource.Builder b = DamageSource.builder(owner != null ? DamageType.PLAYER_EXPLOSION : DamageType.EXPLOSION)
                .withDamageLocation(c.toLocation(w));
        if (owner != null) {
            b.withCausingEntity(owner).withDirectEntity(owner);
        }
        DamageSource src = b.build();
        int now = Bukkit.getCurrentTick();
        for (Entity ent : w.getNearbyEntities(c.toLocation(w), radius, halfHeight, radius)) {
            if (!(ent instanceof LivingEntity le) || le.isDead()) {
                continue;
            }
            if (le instanceof Player pl && (pl.getGameMode() == GameMode.CREATIVE || pl.getGameMode() == GameMode.SPECTATOR)) {
                continue;
            }
            boolean inside;
            if (flat) {
                double dx = le.getX() - c.getX();
                double dz = le.getZ() - c.getZ();
                inside = dx * dx + dz * dz <= radius * radius;
            } else {
                inside = le.getBoundingBox().getCenter().distanceSquared(c) <= radius * radius
                        || le.getBoundingBox().contains(c);
            }
            if (inside) {
                if (owner != null) {
                    lastHits.put(le.getUniqueId(), new LastHit(owner.getName(), now));
                }
                le.damage(damage, src);
            }
        }
    }

    /** "X was struck by Y's Lance" instead of the explosion message. */
    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        LastHit hit = lastHits.remove(e.getPlayer().getUniqueId());
        if (hit != null && Bukkit.getCurrentTick() - hit.tick() <= 2) {
            String who = e.getPlayer().getName();
            e.deathMessage(Component.text(hit.ownerName().equals(who)
                    ? who + " was struck by a Lance"
                    : who + " was struck by " + hit.ownerName() + "’s Lance"));
        }
        if (lastHits.size() > 256) {
            int now = Bukkit.getCurrentTick();
            lastHits.values().removeIf(h -> now - h.tick() > 40);
        }
    }

    // ------------------------------------------------------------------ one strike in progress

    final class Storm {
        final World world;
        final UUID ownerId;
        final Vector center;
        final boolean barrage;
        final Settings c;
        final Set<Long> stoppedColumns = new HashSet<>();
        int age = 0;
        int emitted = 0;
        int carvedLayers = 0;

        Storm(World world, UUID ownerId, Vector center, boolean barrage, Settings c) {
            this.world = world;
            this.ownerId = ownerId;
            this.center = center;
            this.barrage = barrage;
            this.c = c;
        }

        /** One tick. Returns true when finished. */
        boolean tick() {
            Player owner = Bukkit.getPlayer(ownerId);
            if (owner != null && owner.getWorld() != world) {
                owner = null;
            }
            int delay = barrage ? c.barrageDelayTicks : c.singleDelayTicks;
            if (age == 0) {
                world.playSound(center.toLocation(world), Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, SoundCategory.BLOCKS, 2.0f, 1.25f);
            }
            if (age < delay) {
                if (age % 5 == 0) {
                    warning();
                }
                age++;
                return false;
            }
            if (!barrage) {
                if (age == delay) {
                    bolt(world, center);
                    pulse(world, owner, center, c.singleRadius, c.singleRadius, c.singleDamage, false);
                }
                carve(owner);
                age++;
                return !c.destroyBlocks || carvedLayers >= c.singleCraterDepth;
            }
            int t = age - delay;
            int build = 3 * c.barrageBuildStepTicks;
            if (t < build) {
                // the storm builds up: 1, then 2, then 3 bolts in widening rings
                if (t % c.barrageBuildStepTicks == 0) {
                    int step = t / c.barrageBuildStepTicks;
                    for (int i = 0; i <= step; i++) {
                        if (step == 0) {
                            bolt(world, center);
                        } else {
                            double a = Math.PI * 2 * i / (step + 1) + step * 0.6;
                            double r = Math.min(c.barrageRadius * 0.25, 8.0 * step);
                            Vector s = surface(center.getX() + Math.cos(a) * r, center.getZ() + Math.sin(a) * r);
                            if (s != null) {
                                bolt(world, s);
                            }
                        }
                    }
                }
                age++;
                return false;
            }
            int p = t - build;
            if (p % c.pulseIntervalTicks == 0 && p / c.pulseIntervalTicks < c.barragePulses) {
                bolt(world, center);
                pulse(world, owner, center, c.barrageRadius, c.barrageHalfHeight, c.barrageDamage, true);
            }
            for (int i = 0; i < c.boltsPerTick && emitted < c.scatteredBolts; i++, emitted++) {
                // golden-angle spiral spreads the bolts evenly over the whole circle
                double a = emitted * 2.399963229728653;
                double r = c.barrageRadius * Math.sqrt((emitted + 0.5) / c.scatteredBolts);
                Vector s = surface(center.getX() + Math.cos(a) * r, center.getZ() + Math.sin(a) * r);
                if (s != null) {
                    bolt(world, s);
                    terrain(world, owner, s, c.barrageExplosionPower);
                }
            }
            age++;
            return emitted >= c.scatteredBolts && p >= (c.barragePulses - 1) * c.pulseIntervalTicks;
        }

        Vector surface(double x, double z) {
            if (!loaded(world, x, z)) {
                return null;
            }
            int y = world.getHighestBlockYAt((int) Math.floor(x), (int) Math.floor(z), HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
            return new Vector(x, y, z);
        }

        void warning() {
            Location l = center.toLocation(world);
            world.spawnParticle(Particle.ELECTRIC_SPARK, l.clone().add(0, 0.25, 0), 18, 0.6, 0.8, 0.6, 0.03, null, true);
            double r = c.singleRadius;
            for (int i = 0; i < 16; i++) {
                double a = Math.PI * 2 * i / 16.0;
                world.spawnParticle(Particle.ELECTRIC_SPARK,
                        l.clone().add(Math.cos(a) * r, 0.15, Math.sin(a) * r), 1, 0.05, 0.05, 0.05, 0.01, null, true);
            }
        }

        /**
         * Digs the crater a few layers per tick, narrowing toward the bottom.
         * Each layer is announced as an explosion, so WorldGuard can protect regions and CoreProtect logs it.
         */
        void carve(Player owner) {
            if (!c.destroyBlocks) {
                return;
            }
            int cx = (int) Math.floor(center.getX());
            int cz = (int) Math.floor(center.getZ());
            int top = (int) Math.floor(center.getY() - 0.001);
            for (int n = 0; n < c.craterLayersPerTick && carvedLayers < c.singleCraterDepth; n++, carvedLayers++) {
                int y = top - carvedLayers;
                if (y < world.getMinHeight()) {
                    carvedLayers = c.singleCraterDepth;
                    return;
                }
                double f = (double) carvedLayers / Math.max(1, c.singleCraterDepth - 1);
                double rad = c.singleCraterTopRadius + (c.singleCraterBottomRadius - c.singleCraterTopRadius) * f;
                int ri = (int) Math.ceil(rad);
                List<Block> layer = new ArrayList<>();
                for (int dx = -ri; dx <= ri; dx++) {
                    for (int dz = -ri; dz <= ri; dz++) {
                        if (dx * dx + dz * dz > rad * rad) {
                            continue;
                        }
                        int x = cx + dx;
                        int z = cz + dz;
                        long col = ((long) x << 32) ^ (z & 0xFFFFFFFFL);
                        if (stoppedColumns.contains(col)) {
                            continue;
                        }
                        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                            stoppedColumns.add(col);
                            continue;
                        }
                        Block b = world.getBlockAt(x, y, z);
                        Material m = b.getType();
                        if (m.getHardness() < 0 || m.getBlastResistance() >= 1200) {
                            stoppedColumns.add(col);
                        } else if (!m.isAir()) {
                            layer.add(b);
                        }
                    }
                }
                if (layer.isEmpty()) {
                    continue;
                }
                Block origin = world.getBlockAt(cx, y, cz);
                BlockExplodeEvent ev = new BlockExplodeEvent(origin, origin.getState(), layer, 0.0f, ExplosionResult.DESTROY);
                Bukkit.getPluginManager().callEvent(ev);
                if (ev.isCancelled()) {
                    // protected here: stop digging these columns
                    for (Block b : layer) {
                        stoppedColumns.add(((long) b.getX() << 32) ^ (b.getZ() & 0xFFFFFFFFL));
                    }
                    continue;
                }
                Set<Block> allowed = new HashSet<>(ev.blockList());
                for (Block b : layer) {
                    if (allowed.contains(b)) {
                        b.setType(Material.AIR, true);
                    } else {
                        stoppedColumns.add(((long) b.getX() << 32) ^ (b.getZ() & 0xFFFFFFFFL));
                    }
                }
            }
        }
    }
}
