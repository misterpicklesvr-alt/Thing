package com.example.custompowers;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The power roll: ten orbs (one per power) rise and circle the player while the reel spins, then they
 * collapse inward and burst. The power is saved FIRST, so leaving mid-animation keeps it.
 */
final class PowerRoll {
    private static final int FRAMES = 30;

    private PowerRoll() {}

    static void start(CustomPowers plugin, Player player) {
        start(plugin, player, null);
    }

    /** Rolls a power that is never {@code exclude} (null = any power). */
    static void start(CustomPowers plugin, Player player, Power exclude) {
        List<Power> pool = new ArrayList<>(Powers.all());
        int n = pool.size();
        List<Power> choices = new ArrayList<>(pool);
        if (exclude != null) choices.removeIf(p -> p.id().equals(exclude.id()));
        Power chosen = choices.get(ThreadLocalRandom.current().nextInt(choices.size()));
        plugin.setPower(player, chosen);

        UUID id = player.getUniqueId();
        plugin.rolling.add(id);
        long round = plugin.getConfig().getLong("started");
        int startIdx = Math.floorMod(pool.indexOf(chosen) - (FRAMES - 1), n);

        player.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 100, 0, true, false, false));
        player.playSound(player.getLocation(), Sound.BLOCK_PORTAL_TRIGGER, 0.4f, 1.6f);

        new BukkitRunnable() {
            int tick = 0;
            int frame = 0;
            int nextAt = 20;
            int collapse = -1;
            Power shown = pool.get(startIdx);

            @Override
            public void run() {
                if (!player.isOnline() || plugin.getConfig().getLong("started") != round) {
                    plugin.rolling.remove(id);
                    cancel();
                    return;
                }
                if (collapse >= 0) {
                    collapse(player, chosen, collapse);
                    if (++collapse > 20) {
                        reveal(player, chosen);
                        plugin.rolling.remove(id);
                        cancel();
                    }
                    return;
                }
                if (tick >= nextAt) {
                    if (frame >= FRAMES) {
                        collapse = 0;
                        return;
                    }
                    int idx = Math.floorMod(startIdx + frame, n);
                    shown = pool.get(idx);
                    int delay = 1 + (frame * frame) / 100;
                    showFrame(player, pool.get(Math.floorMod(idx - 1, n)), shown,
                            pool.get(Math.floorMod(idx + 1, n)), delay, frame);
                    nextAt = tick + delay;
                    frame++;
                }
                orbit(player, pool, shown, tick);
                tick++;
            }
        }.runTaskTimer(plugin, 5L, 1L);
    }

    private static Color colour(Power power) {
        return Color.fromRGB(PowerStyle.of(power.id()).color().value());
    }

    private static void dust(Player p, Location at, Color c, float size, int count, double spread) {
        ParticleSize.spawn(p.getWorld(), Particle.DUST, at, count, spread, spread, spread, 0,
                new Particle.DustOptions(c, size));
    }

    private static void orbit(Player p, List<Power> pool, Power current, int tick) {
        Location base = p.getLocation();
        double rise = Math.min(1.0, tick / 20.0);
        double radius = 2.2;
        for (int i = 0; i < pool.size(); i++) {
            Power power = pool.get(i);
            double a = tick * 0.12 + i * 2 * Math.PI / pool.size();
            boolean lit = power == current;
            Location orb = base.clone().add(Math.cos(a) * radius, rise * (lit ? 2.0 : 1.2), Math.sin(a) * radius);
            dust(p, orb, colour(power), lit ? 2.6f : 1.2f, lit ? 8 : 2, lit ? 0.12 : 0.03);
            if (lit) {
                ParticleSize.spawn(p.getWorld(), Particle.END_ROD, orb, 2, 0.1, 0.1, 0.1, 0.02);
                for (double d = 0.2; d < 1; d += 0.2) { // tether from the lit orb to the player
                    dust(p, orb.clone().multiply(1 - d).add(base.clone().add(0, 1, 0).toVector().multiply(d)),
                            colour(power), 0.8f, 1, 0);
                }
            }
        }
        for (int i = 0; i < 4; i++) { // spinning rune circle on the ground
            double a = -tick * 0.2 + i * Math.PI / 2;
            for (double r = 0.6; r <= 1.8; r += 0.4) {
                dust(p, base.clone().add(Math.cos(a + r) * r, 0.1, Math.sin(a + r) * r), colour(current), 1f, 1, 0);
            }
        }
    }

    private static void collapse(Player p, Power chosen, int t) {
        Location base = p.getLocation();
        double r = 2.2 * (1 - t / 20.0);
        for (int i = 0; i < 10; i++) {
            double a = t * 0.45 + i * Math.PI / 5;
            dust(p, base.clone().add(Math.cos(a) * r, 1.2 + t * 0.04, Math.sin(a) * r), colour(chosen), 1.8f, 3, 0.05);
        }
        if (t % 3 == 0) p.playSound(base, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1f, 0.6f + t * 0.06f);
        if (t == 4) p.playSound(base, Sound.ENTITY_WARDEN_SONIC_CHARGE, 0.7f, 1.8f);
    }

    private static void showFrame(Player p, Power prev, Power cur, Power next, int delay, int frame) {
        PowerStyle st = PowerStyle.of(cur.id());
        Component title = Logos.of(p, cur.id());
        Component sub = Component.text(prev.displayName() + "  ◂  ", NamedTextColor.DARK_GRAY)
                .append(Component.text("【 " + cur.displayName() + " 】", st.color(), TextDecoration.BOLD))
                .append(Component.text("  ▸  " + next.displayName(), NamedTextColor.DARK_GRAY));
        p.showTitle(Title.title(title, sub, Title.Times.times(Duration.ZERO,
                Duration.ofMillis((delay + 4) * 50L), Duration.ZERO)));
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 0.6f, 0.6f + 1.2f * frame / FRAMES);
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, 1f);
    }

    private static void reveal(Player p, Power chosen) {
        PowerStyle st = PowerStyle.of(chosen.id());
        p.removePotionEffect(PotionEffectType.DARKNESS);
        p.showTitle(Title.title(
                Logos.of(p, chosen.id()).append(Component.text(" " + chosen.displayName().toUpperCase() + " ",
                        st.color(), TextDecoration.BOLD)).append(Logos.of(p, chosen.id())),
                Component.text("Ultimate: " + Ultimates.info(chosen.id()).name(), NamedTextColor.AQUA),
                Title.Times.times(Duration.ofMillis(100), Duration.ofSeconds(3), Duration.ofMillis(750))));
        p.sendMessage(Component.text("You rolled ", NamedTextColor.GRAY)
                .append(Component.text(chosen.displayName(), st.color(), TextDecoration.BOLD))
                .append(Component.text("! Use /dusk info.", NamedTextColor.GRAY)));
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        p.playSound(p.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.4f);
        p.playSound(p.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1f, 1f);
        Location at = p.getLocation().add(0, 1, 0);
        ParticleSize.spawn(p.getWorld(), Particle.TOTEM_OF_UNDYING, at, 80, 0.6, 0.8, 0.6, 0.4);
        ParticleSize.spawn(p.getWorld(), Particle.FIREWORK, at, 60, 0.3, 0.4, 0.3, 0.25);
        new BukkitRunnable() { // expanding shockwave sphere and a pillar in the power's colour
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || ++t > 10) {
                    cancel();
                    return;
                }
                double r = t * 0.45;
                for (int i = 0; i < 40; i++) {
                    double y = 1 - 2 * (i + 0.5) / 40;
                    double a = i * 2.4;
                    double w = Math.sqrt(1 - y * y);
                    dust(p, at.clone().add(Math.cos(a) * w * r, y * r, Math.sin(a) * w * r), colour(chosen), 1.6f, 1, 0);
                }
                dust(p, at.clone().add(0, t * 0.8, 0), colour(chosen), 2.5f, 12, 0.2);
            }
        }.runTaskTimer(CustomPowers.get(), 0L, 1L);
    }
}
