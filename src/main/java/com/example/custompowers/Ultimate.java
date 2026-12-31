package com.example.custompowers;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Land 30 hits to charge, then use your power's own gesture to unleash it. Also draws the charge meter. */
final class Ultimate implements Listener {
    static final int HITS = 30;
    static final String[] BAR_NAMES = {"OFF", "Big", "Small", "Tiny"};

    private static final Map<UUID, Long> activeUntil = new HashMap<>();
    private static final Map<UUID, BossBar> bars = new HashMap<>();
    private final Map<UUID, Long> lastSneak = new HashMap<>();
    /** True while an ability is dealing its own damage, so it isn't counted twice. */
    static boolean abilityDamage;

    private static NamespacedKey hitsKey() {
        return new NamespacedKey(CustomPowers.get(), "ult_hits");
    }

    private static NamespacedKey barKey() {
        return new NamespacedKey(CustomPowers.get(), "ult_bar");
    }

    static boolean active(Player p) {
        return activeUntil.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    static int hits(Player p) {
        return p.getPersistentDataContainer().getOrDefault(hitsKey(), PersistentDataType.INTEGER, 0);
    }

    static boolean ready(Player p) {
        return hits(p) >= HITS;
    }

    static void hit(Player p) {
        Power power = CustomPowers.get().powerOf(p);
        if (power == null || active(p) || ready(p)) return;
        int count = hits(p) + 1;
        p.getPersistentDataContainer().set(hitsKey(), PersistentDataType.INTEGER, count);
        if (count < HITS) return;
        Ultimates.Info info = Ultimates.info(power.id());
        p.showTitle(Title.title(Component.text("ULTIMATE READY", NamedTextColor.GOLD, TextDecoration.BOLD),
                Component.text(info.how(), NamedTextColor.YELLOW),
                Title.Times.times(Duration.ZERO, Duration.ofSeconds(3), Duration.ofMillis(500))));
        p.sendMessage(Component.text(info.name() + " is ready. " + info.how() + ".", NamedTextColor.GOLD));
        p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.4f);
    }

    /** Fires the ultimate if it is charged. Returns true if it went off. */
    private static boolean unleash(Player p, String powerId) {
        CustomPowers plugin = CustomPowers.get();
        Power power = plugin.powerOf(p);
        if (power == null || !power.id().equals(powerId) || !ready(p) || p.isDead()
                || p.getGameMode() == GameMode.SPECTATOR || plugin.rolling.contains(p.getUniqueId())) return false;
        p.getPersistentDataContainer().remove(hitsKey());
        Ultimates.Info info = Ultimates.info(powerId);
        activeUntil.put(p.getUniqueId(), System.currentTimeMillis() + info.seconds() * 1000L);
        p.showTitle(Title.title(
                Component.text(info.name().toUpperCase(), PowerStyle.of(powerId).color(), TextDecoration.BOLD),
                Component.empty(), Title.Times.times(Duration.ZERO, Duration.ofSeconds(1), Duration.ofMillis(500))));
        Ultimates.run(p, powerId);
        return true;
    }

    private static String idOf(Player p) {
        Power power = CustomPowers.get().powerOf(p);
        return power == null ? "" : power.id();
    }

    // ------------------------------------------------------------ activation gestures

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        String id = idOf(p);
        float pitch = p.getLocation().getPitch(); // -90 is straight up, 90 straight down
        boolean matches = switch (id) {
            case "pyromancer" -> pitch < -60;
            case "verdant" -> pitch > 60;
            case "stormcaller" -> airborne(p);
            case "aqua" -> p.isSprinting();
            default -> false;
        };
        if (matches && unleash(p, id)) e.setCancelled(true);
    }

    @SuppressWarnings("deprecation") // isOnGround is client-reported, which is fine for a gesture
    private static boolean airborne(Player p) {
        return !p.isOnGround() && !p.isInWater() && !p.isFlying() && !p.isClimbing();
    }

    @EventHandler(ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent e) {
        if (!e.isSneaking()) return;
        Player p = e.getPlayer();
        String id = idOf(p);
        if (!ready(p)) return;
        if (id.equals("shadow")) {
            long now = System.currentTimeMillis();
            Long last = lastSneak.put(p.getUniqueId(), now);
            if (last != null && now - last < 450) unleash(p, id);
        } else if (id.equals("gale")) {
            if (airborne(p)) unleash(p, id);
        } else if (id.equals("frostbinder")) {
            hold(p, id, 40);
        } else if (id.equals("lightbringer")) {
            hold(p, id, 30);
        }
    }

    /** Fires once the player has kept sneaking (and, for Lightbringer, looking up) for long enough. */
    private void hold(Player p, String id, int ticks) {
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || !p.isSneaking() || !ready(p)
                        || (id.equals("lightbringer") && p.getLocation().getPitch() > -45)) {
                    cancel();
                    return;
                }
                Ultimates.charging(p, id, t);
                if (++t >= ticks) {
                    unleash(p, id);
                    cancel();
                }
            }
        }.runTaskTimer(CustomPowers.get(), 0L, 1L);
    }

    @EventHandler
    public void onPunch(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (e.getHand() != EquipmentSlot.HAND || !p.isSneaking() || !idOf(p).equals("terra")) return;
        if (e.getAction() != Action.LEFT_CLICK_BLOCK || e.getBlockFace() != BlockFace.UP) return;
        if (unleash(p, "terra")) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        Player p = e.getPlayer();
        if (p.isSneaking() && idOf(p).equals("vampire") && unleash(p, "vampire")) e.setCancelled(true);
    }

    // ------------------------------------------------------------ state and meter

    static void reset(Player p) {
        p.getPersistentDataContainer().remove(hitsKey());
        activeUntil.remove(p.getUniqueId());
    }

    /** 0 off, 1 big boss bar, 2 small meter on the action bar, 3 tiny percentage. */
    static int barStyle(Player p) {
        return Math.floorMod(p.getPersistentDataContainer()
                .getOrDefault(barKey(), PersistentDataType.BYTE, (byte) 0), BAR_NAMES.length);
    }

    static void cycleBar(Player p) {
        p.getPersistentDataContainer().set(barKey(), PersistentDataType.BYTE,
                (byte) ((barStyle(p) + 1) % BAR_NAMES.length));
        updateBar(p);
    }

    /** The compact meter appended to the ability HUD (Small and Tiny styles). */
    static Component meter(Player p) {
        int style = barStyle(p);
        if (style < 2) return Component.empty();
        if (active(p)) {
            long left = activeUntil.get(p.getUniqueId()) - System.currentTimeMillis();
            return Component.text("   ★ " + ((left + 999) / 1000) + "s", NamedTextColor.GOLD);
        }
        if (ready(p)) return Component.text("   ★ READY", NamedTextColor.GOLD, TextDecoration.BOLD);
        if (style == 3) return Component.text("   ★ " + hits(p) * 100 / HITS + "%", NamedTextColor.LIGHT_PURPLE);
        int filled = hits(p) * 5 / HITS;
        return Component.text("   ★ " + "|".repeat(filled), NamedTextColor.LIGHT_PURPLE)
                .append(Component.text("|".repeat(5 - filled), NamedTextColor.DARK_GRAY));
    }

    static void hideBar(Player p) {
        BossBar bar = bars.remove(p.getUniqueId());
        if (bar != null) p.hideBossBar(bar);
    }

    /** Called a few times a second by the HUD task. */
    static void updateBar(Player p) {
        Power power = CustomPowers.get().powerOf(p);
        if (barStyle(p) != 1 || power == null || CustomPowers.get().rolling.contains(p.getUniqueId())) {
            hideBar(p);
            return;
        }
        BossBar bar = bars.computeIfAbsent(p.getUniqueId(), id -> {
            BossBar made = BossBar.bossBar(Component.empty(), 0f, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
            p.showBossBar(made);
            return made;
        });
        Ultimates.Info info = Ultimates.info(power.id());
        long left = activeUntil.getOrDefault(p.getUniqueId(), 0L) - System.currentTimeMillis();
        if (left > 0) {
            bar.name(Component.text(info.name() + " " + ((left + 999) / 1000) + "s", NamedTextColor.GOLD));
            bar.color(BossBar.Color.YELLOW);
            bar.progress(Math.min(1f, left / (info.seconds() * 1000f)));
        } else {
            bar.name(ready(p)
                    ? Component.text(info.name() + " READY: " + info.how(), NamedTextColor.GOLD)
                    : Component.text(info.name() + " " + hits(p) + "/" + HITS, NamedTextColor.LIGHT_PURPLE));
            bar.color(ready(p) ? BossBar.Color.YELLOW : BossBar.Color.PURPLE);
            bar.progress(Math.min(1f, hits(p) / (float) HITS));
        }
    }

    // ------------------------------------------------------------ charging

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (abilityDamage || !(e.getEntity() instanceof LivingEntity) || e.getFinalDamage() <= 0) return;
        Player p = null;
        if (e.getDamager() instanceof Player direct && e.getCause() == DamageCause.ENTITY_ATTACK) p = direct;
        else if (e.getDamager() instanceof Projectile shot && shot.getShooter() instanceof Player s) p = s;
        if (p != null && Fx.valid(p, e.getEntity())) hit(p);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        activeUntil.remove(e.getEntity().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        activeUntil.remove(e.getPlayer().getUniqueId());
        lastSneak.remove(e.getPlayer().getUniqueId());
    }
}
