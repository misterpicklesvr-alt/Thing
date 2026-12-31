package com.example.custompowers;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.persistence.PersistentDataType;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Land 30 hits to charge, then use your power's own gesture to unleash it. Also draws the charge meter. */
final class Ultimate implements Listener {
    static final int HITS = 50;
    static final int COOLDOWN_SECONDS = 180;
    /** Players already told that their ultimate is ready. */
    private static final java.util.Set<UUID> told = new java.util.HashSet<>();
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

    private static NamespacedKey cooldownKey() {
        return new NamespacedKey(CustomPowers.get(), "ult_cooldown");
    }

    /** Milliseconds left before the ultimate can be used again (saved, so relogging doesn't skip it). */
    static long cooldownLeft(Player p) {
        long until = p.getPersistentDataContainer().getOrDefault(cooldownKey(), PersistentDataType.LONG, 0L);
        return Math.max(0L, until - System.currentTimeMillis());
    }

    static void clearCooldown(Player p) {
        p.getPersistentDataContainer().remove(cooldownKey());
    }

    private static String clock(long ms) {
        long s = (ms + 999) / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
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
    }

    /** Fires the ultimate if it is charged. Returns true if it went off. */
    private static boolean unleash(Player p, String powerId) {
        CustomPowers plugin = CustomPowers.get();
        Power power = plugin.powerOf(p);
        if (power == null || !power.id().equals(powerId) || !ready(p) || p.isDead()
                || p.getGameMode() == GameMode.SPECTATOR || plugin.rolling.contains(p.getUniqueId())) return false;
        if (cooldownLeft(p) > 0) return false;
        p.getPersistentDataContainer().set(cooldownKey(), PersistentDataType.LONG,
                System.currentTimeMillis() + COOLDOWN_SECONDS * 1000L);
        told.remove(p.getUniqueId());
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

    // ------------------------------------------------------------ activation: double-tap sneak

    @EventHandler(ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent e) {
        if (!e.isSneaking()) return;
        Player p = e.getPlayer();
        long now = System.currentTimeMillis();
        Long last = lastSneak.put(p.getUniqueId(), now);
        if (last == null || now - last >= 450) return;
        lastSneak.remove(p.getUniqueId()); // a third tap starts a new pair
        Power power = CustomPowers.get().powerOf(p);
        if (power == null) return;
        if (cooldownLeft(p) > 0) {
            CustomPowers.get().flash(p, Component.text("Ultimate on cooldown " + clock(cooldownLeft(p)),
                    NamedTextColor.RED));
            return;
        }
        unleash(p, power.id());
    }

    // ------------------------------------------------------------ state and meter

    static void reset(Player p) {
        p.getPersistentDataContainer().remove(hitsKey());
        activeUntil.remove(p.getUniqueId());
        told.remove(p.getUniqueId());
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
        if (cooldownLeft(p) > 0) return Component.text("   ★ cooldown " + clock(cooldownLeft(p)), NamedTextColor.GRAY);
        if (ready(p)) return Component.text("   ★ ready", NamedTextColor.GOLD);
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
        // Small "ready" notice once, when both the charge and the cooldown are done
        if (power != null && ready(p) && cooldownLeft(p) == 0 && !CustomPowers.get().rolling.contains(p.getUniqueId())
                && told.add(p.getUniqueId())) {
            CustomPowers.get().flash(p, Component.text("Ultimate ready: double-tap sneak", NamedTextColor.GOLD));
            p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.4f);
        }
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
        } else if (cooldownLeft(p) > 0) {
            bar.name(Component.text(info.name() + " on cooldown " + clock(cooldownLeft(p)), NamedTextColor.GRAY));
            bar.color(BossBar.Color.RED);
            bar.progress(Math.min(1f, cooldownLeft(p) / (COOLDOWN_SECONDS * 1000f)));
        } else {
            bar.name(ready(p)
                    ? Component.text(info.name() + " ready: double-tap sneak", NamedTextColor.GOLD)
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
        told.remove(e.getPlayer().getUniqueId());
    }
}
