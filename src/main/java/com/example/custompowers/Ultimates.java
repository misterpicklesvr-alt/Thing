package com.example.custompowers;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntConsumer;

/** The ten ultimates. Damage is in hearts and ignores armour, so change numbers with care. */
final class Ultimates {
    private Ultimates() {}

    record Info(String name, int seconds, String how) {}

    private static final Map<String, Info> INFO = Map.of(
            "pyromancer", new Info("Meteor Storm", 7, "Look up and press your offhand key"),
            "stormcaller", new Info("Thunderstorm", 6, "Jump and press your offhand key"),
            "frostbinder", new Info("Absolute Zero", 5, "Hold sneak for 2 seconds"),
            "verdant", new Info("World Tree", 8, "Look down and press your offhand key"),
            "shadow", new Info("Eclipse", 8, "Double-tap sneak"),
            "gale", new Info("Hurricane", 6, "Jump, then sneak in mid-air"),
            "terra", new Info("Earthshatter", 2, "Sneak and punch the ground"),
            "aqua", new Info("Tsunami", 3, "Sprint and press your offhand key"),
            "vampire", new Info("Blood Moon", 10, "Sneak and press drop while holding an item"),
            "lightbringer", new Info("Divine Judgement", 3, "Look up and hold sneak"));

    static Info info(String id) {
        return INFO.get(id);
    }

    private static Particle.DustOptions dust(int r, int g, int b, float size) {
        return new Particle.DustOptions(Color.fromRGB(r, g, b), size);
    }

    private static void fx(Location l, Particle pt, int n, double spread, Object data) {
        ParticleSize.spawn(l.getWorld(), pt, l, n, spread, spread, spread, 0.02, data);
    }

    private static void sound(Location l, Sound s, float volume, float pitch) {
        l.getWorld().playSound(l, s, volume, pitch);
    }

    private static void ring(Location c, Particle pt, double radius, Object data) {
        int points = (int) Math.max(12, radius * 8);
        for (int i = 0; i < points; i++) {
            double a = i * 2 * Math.PI / points;
            fx(c.clone().add(Math.cos(a) * radius, 0, Math.sin(a) * radius), pt, 1, 0, data);
        }
    }

    private static List<LivingEntity> enemies(Player p, Location c, double radius) {
        List<LivingEntity> out = new ArrayList<>();
        for (Entity e : c.getWorld().getNearbyEntities(c, radius, radius, radius)) {
            if (Reach.hittable(p, e)) out.add((LivingEntity) e);
        }
        return out;
    }

    private static void hurt(Player p, LivingEntity e, double hearts) {
        Fx.damage(p, e, hearts, false);
    }

    /** Runs every tick while the ultimate is still active; stops on death, logout or power change. */
    private static void during(Player p, int ticks, IntConsumer each) {
        World world = p.getWorld();
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead() || !p.getWorld().equals(world) || !Ultimate.active(p) || t >= ticks) {
                    cancel();
                    return;
                }
                each.accept(t++);
            }
        }.runTaskTimer(CustomPowers.get(), 0L, 1L);
    }

    /** Wind-up effect for the two hold-to-cast ultimates. */
    static void charging(Player p, String id, int t) {
        Location l = p.getLocation();
        boolean frost = id.equals("frostbinder");
        double a = t * 0.5;
        double r = Math.max(0.4, 2.5 - t * 0.06);
        for (int k = 0; k < 3; k++) {
            double b = a + k * 2 * Math.PI / 3;
            fx(l.clone().add(Math.cos(b) * r, t * 0.05, Math.sin(b) * r),
                    frost ? Particle.SNOWFLAKE : Particle.END_ROD, 1, 0, null);
        }
        if (t % 5 == 0) sound(l, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 0.6f + t * 0.03f);
    }

    static void run(Player p, String id) {
        switch (id) {
            case "pyromancer" -> meteors(p);
            case "stormcaller" -> storm(p);
            case "frostbinder" -> zero(p);
            case "verdant" -> tree(p);
            case "shadow" -> eclipse(p);
            case "gale" -> hurricane(p);
            case "terra" -> shatter(p);
            case "aqua" -> tsunami(p);
            case "vampire" -> bloodMoon(p);
            case "lightbringer" -> judgement(p);
            default -> { }
        }
    }

    private static void meteors(Player p) {
        during(p, 120, t -> {
            if (t % 8 != 0 || t > 112) return;
            ThreadLocalRandom r = ThreadLocalRandom.current();
            List<LivingEntity> targets = enemies(p, p.getLocation(), 12);
            Location hit = targets.isEmpty()
                    ? p.getLocation().add(r.nextDouble(-8, 8), 0, r.nextDouble(-8, 8))
                    : targets.get(r.nextInt(targets.size())).getLocation();
            Location from = hit.clone().add(r.nextDouble(-4, 4), 12, r.nextDouble(-4, 4));
            Vector step = hit.toVector().subtract(from.toVector()).multiply(1.0 / 10);
            sound(hit, Sound.ENTITY_BLAZE_SHOOT, 1f, 0.5f);
            during(p, 11, i -> {
                Location at = from.clone().add(step.clone().multiply(i));
                fx(at, Particle.FLAME, 30, 0.35, null);
                fx(at, Particle.LARGE_SMOKE, 8, 0.3, null);
                fx(at, Particle.LAVA, 3, 0.2, null);
                if (i < 10) return;
                fx(hit, Particle.EXPLOSION_EMITTER, 1, 0, null);
                ring(hit.clone().add(0, 0.2, 0), Particle.FLAME, 3, null);
                sound(hit, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.8f);
                for (LivingEntity e : enemies(p, hit, 3)) {
                    hurt(p, e, 1.5);
                    e.setFireTicks(60);
                }
            });
        });
    }

    private static void storm(Player p) {
        during(p, 120, t -> {
            Location sky = p.getLocation().add(0, 7, 0);
            if (t % 2 == 0) {
                fx(sky, Particle.DUST, 60, 2.5, dust(60, 60, 75, 3f));
                fx(sky, Particle.ELECTRIC_SPARK, 8, 3, null);
            }
            if (t % 20 != 0) return;
            List<LivingEntity> targets = enemies(p, p.getLocation(), 12);
            Collections.shuffle(targets);
            for (LivingEntity e : targets.subList(0, Math.min(3, targets.size()))) {
                e.getWorld().strikeLightningEffect(e.getLocation());
                ring(e.getLocation().add(0, 0.2, 0), Particle.ELECTRIC_SPARK, 1.8, null);
                hurt(p, e, 1.5);
            }
        });
    }

    private static void zero(Player p) {
        Location c = p.getLocation();
        List<LivingEntity> frozen = enemies(p, c, 10);
        for (LivingEntity e : frozen) {
            Fx.effect(e, PotionEffectType.SLOWNESS, 4, 6);
            Fx.effect(e, PotionEffectType.MINING_FATIGUE, 4, 2);
            e.setFreezeTicks(e.getMaxFreezeTicks() + 80);
        }
        sound(c, Sound.BLOCK_GLASS_PLACE, 2f, 0.5f);
        during(p, 80, t -> {
            if (t < 12) ring(c.clone().add(0, 0.3, 0), Particle.SNOWFLAKE, t * 0.85, null);
            if (t % 4 == 0) {
                for (LivingEntity e : frozen) {
                    if (e.isDead()) continue;
                    e.setVelocity(new Vector(0, 0, 0));
                    fx(e.getLocation().add(0, 1, 0), Particle.BLOCK, 14, 0.4, Material.BLUE_ICE.createBlockData());
                }
            }
            if (t == 79) { // the shatter
                for (LivingEntity e : frozen) {
                    if (e.isDead()) continue;
                    fx(e.getLocation().add(0, 1, 0), Particle.BLOCK, 80, 0.6, Material.ICE.createBlockData());
                    sound(e.getLocation(), Sound.BLOCK_GLASS_BREAK, 1.5f, 0.6f);
                    hurt(p, e, 4);
                }
            }
        });
    }

    private static void tree(Player p) {
        Location c = p.getLocation();
        sound(c, Sound.BLOCK_AZALEA_LEAVES_PLACE, 2f, 0.5f);
        during(p, 160, t -> {
            if (t % 4 == 0) {
                double height = Math.min(5, t * 0.2);
                for (double y = 0; y < height; y += 0.4) {
                    fx(c.clone().add(0, y, 0), Particle.BLOCK, 4, 0.2, Material.OAK_LOG.createBlockData());
                }
                if (height >= 5) {
                    fx(c.clone().add(0, 6, 0), Particle.HAPPY_VILLAGER, 50, 1.8, null);
                    fx(c.clone().add(0, 6, 0), Particle.CHERRY_LEAVES, 20, 2.5, null);
                }
                ring(c.clone().add(0, 0.2, 0), Particle.HAPPY_VILLAGER, 8, null);
            }
            if (t % 20 != 0) return;
            List<Player> friends = Fx.trustedNearby(p, 8);
            friends.add(p);
            for (Player friend : friends) {
                if (friend.getLocation().distanceSquared(c) > 64) continue;
                Fx.heal(friend, 1);
                fx(friend.getLocation().add(0, 2, 0), Particle.HEART, 3, 0.3, null);
            }
            for (LivingEntity e : enemies(p, c, 8)) {
                Fx.effect(e, PotionEffectType.SLOWNESS, 1.5, 3);
                fx(e.getLocation().add(0, 0.4, 0), Particle.BLOCK, 25, 0.4, Material.OAK_LEAVES.createBlockData());
                hurt(p, e, 0.5);
            }
        });
    }

    private static void eclipse(Player p) {
        Fx.effect(p, PotionEffectType.INVISIBILITY, 8, 0);
        Fx.effect(p, PotionEffectType.SPEED, 8, 2);
        sound(p.getLocation(), Sound.ENTITY_WARDEN_ROAR, 1f, 1.4f);
        during(p, 160, t -> {
            Location l = p.getLocation();
            if (t % 3 == 0) {
                fx(l.clone().add(0, 5, 0), Particle.SQUID_INK, 25, 0.6, null);
                ring(l.clone().add(0, 5, 0), Particle.DUST, 1.8, dust(150, 0, 220, 2f));
            }
            if (t % 40 != 0) return;
            for (LivingEntity e : enemies(p, l, 12)) {
                Fx.effect(e, PotionEffectType.DARKNESS, 3, 0);
                Fx.effect(e, PotionEffectType.BLINDNESS, 1.5, 0);
                fx(e.getLocation().add(0, 1, 0), Particle.SCULK_SOUL, 8, 0.4, null);
                hurt(p, e, 1);
            }
        });
    }

    private static void hurricane(Player p) {
        Fx.noFall(p, 10);
        Fx.effect(p, PotionEffectType.SLOW_FALLING, 7, 0);
        during(p, 100, t -> {
            Location c = p.getLocation();
            for (int k = 0; k < 4; k++) {
                for (double y = 0; y < 5; y += 0.6) {
                    double a = t * 0.45 + k * Math.PI / 2 + y * 0.8;
                    double r = 1.5 + y * 0.9;
                    fx(c.clone().add(Math.cos(a) * r, y, Math.sin(a) * r), Particle.CLOUD, 1, 0.05, null);
                }
            }
            if (t % 10 == 0) sound(c, Sound.ENTITY_BREEZE_IDLE_AIR, 2f, 0.6f);
            for (LivingEntity e : enemies(p, c, 8)) {
                Vector to = e.getLocation().toVector().subtract(c.toVector());
                Vector out = Fx.flat(to);
                Vector spin = new Vector(-out.getZ(), 0, out.getX()).multiply(0.6);
                double pull = (4 - Math.hypot(to.getX(), to.getZ())) * 0.1;
                Vector v = spin.add(out.clone().multiply(pull)).setY(to.getY() < 3 ? 0.35 : 0);
                if (t >= 98) v = out.multiply(2).setY(0.8); // final fling
                e.setVelocity(v);
                if (t % 20 == 0) hurt(p, e, 0.6);
            }
        });
    }

    private static void shatter(Player p) {
        Location c = p.getLocation();
        Set<LivingEntity> done = new HashSet<>();
        Fx.effect(p, PotionEffectType.RESISTANCE, 8, 1);
        fx(c, Particle.EXPLOSION_EMITTER, 1, 0, null);
        sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 1f, 0.6f);
        during(p, 24, t -> {
            double r = 1 + t * 0.5;
            for (int i = 0; i < r * 5; i++) {
                double a = i * 2 * Math.PI / Math.ceil(r * 5);
                Location l = c.clone().add(Math.cos(a) * r, 0.2, Math.sin(a) * r);
                Material ground = l.clone().add(0, -1, 0).getBlock().getType();
                if (!ground.isSolid()) ground = Material.DEEPSLATE;
                fx(l, Particle.BLOCK, 6, 0.3, ground.createBlockData());
                if (i % 4 == 0) fx(l.clone().add(0, 0.8, 0), Particle.BLOCK, 4, 0.2, ground.createBlockData());
            }
            if (t % 4 == 0) sound(c, Sound.BLOCK_DEEPSLATE_BREAK, 2f, 0.5f);
            for (LivingEntity e : enemies(p, c, r)) {
                if (!done.add(e)) continue;
                hurt(p, e, 5);
                e.setVelocity(new Vector(0, 1.1, 0));
            }
        });
    }

    private static void tsunami(Player p) {
        Location start = p.getLocation();
        Vector dir = Fx.flat(p.getEyeLocation().getDirection());
        if (dir.lengthSquared() == 0) dir.setZ(1);
        Vector forward = dir.clone();
        Vector side = new Vector(-forward.getZ(), 0, forward.getX());
        Set<LivingEntity> done = new HashSet<>();
        sound(start, Sound.ITEM_TRIDENT_RIPTIDE_3, 2f, 0.5f);
        during(p, 40, t -> {
            Location front = start.clone().add(forward.clone().multiply(1 + t * 0.6));
            for (double s = -4; s <= 4; s += 0.6) {
                double crest = 3.2 - Math.abs(s) * 0.3;
                for (double y = 0; y < crest; y += 0.6) {
                    Location l = front.clone().add(side.clone().multiply(s)).add(0, y, 0);
                    fx(l, Particle.DUST, 1, 0.15, dust(30, 110, 230, 2.5f));
                }
                fx(front.clone().add(side.clone().multiply(s)).add(0, crest, 0), Particle.SPLASH, 6, 0.3, null);
            }
            if (t % 6 == 0) sound(front, Sound.ENTITY_PLAYER_SPLASH_HIGH_SPEED, 2f, 0.6f);
            for (LivingEntity e : enemies(p, front, 4)) {
                e.setVelocity(forward.clone().multiply(0.8).setY(0.25));
                if (done.add(e)) hurt(p, e, 4);
            }
        });
    }

    private static void bloodMoon(Player p) {
        Fx.effect(p, PotionEffectType.STRENGTH, 10, 0);
        Fx.effect(p, PotionEffectType.SPEED, 10, 1);
        sound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.6f, 1.6f);
        during(p, 200, t -> {
            Location l = p.getLocation();
            Location moon = l.clone().add(0, 5, 0);
            if (t % 4 == 0) {
                fx(moon, Particle.DUST, 40, 0.5, dust(190, 0, 20, 3f));
                ring(l.clone().add(0, 0.2, 0), Particle.DUST, 8, dust(120, 0, 15, 1.5f));
            }
            if (t % 20 != 0) return;
            for (LivingEntity e : enemies(p, l, 8)) {
                Location from = e.getLocation().add(0, 1, 0);
                Vector way = moon.toVector().subtract(from.toVector());
                for (double d = 0; d < 1; d += 0.08) {
                    fx(from.clone().add(way.clone().multiply(d)), Particle.DUST, 1, 0.05, dust(200, 10, 40, 1.5f));
                }
                hurt(p, e, 0.5);
                if (!p.isDead()) Fx.heal(p, 0.5);
            }
        });
    }

    private static void judgement(Player p) {
        List<LivingEntity> marked = enemies(p, p.getLocation(), 14);
        sound(p.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 2f, 0.7f);
        during(p, 45, t -> {
            for (LivingEntity e : marked) {
                if (e.isDead()) continue;
                Location l = e.getLocation();
                if (t < 30) { // halo warning
                    ring(l.clone().add(0, e.getHeight() + 0.5, 0), Particle.DUST, 0.7, dust(255, 220, 60, 1.2f));
                } else if (t == 30) {
                    for (double y = 0; y < 16; y += 0.4) fx(l.clone().add(0, y, 0), Particle.END_ROD, 4, 0.25, null);
                    ring(l.clone().add(0, 0.2, 0), Particle.END_ROD, 2, null);
                    sound(l, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1f, 1.8f);
                    hurt(p, e, 5);
                }
            }
            if (t == 30) {
                List<Player> friends = Fx.trustedNearby(p, 14);
                friends.add(p);
                for (Player friend : friends) {
                    Fx.heal(friend, 6);
                    fx(friend.getLocation().add(0, 2, 0), Particle.HEART, 8, 0.4, null);
                }
            }
        });
    }
}
