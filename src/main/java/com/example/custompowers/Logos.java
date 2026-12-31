package com.example.custompowers;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;

/**
 * Picture logos from the Dusk resource pack. Players without the pack get the plain symbol instead,
 * so nobody sees missing-character boxes. The order below must match the pack's characters.
 */
final class Logos implements Listener {
    private static final List<String> ORDER = List.of("pyromancer", "stormcaller", "frostbinder", "verdant",
            "shadow", "gale", "terra", "aqua", "vampire", "lightbringer");

    private static NamespacedKey key() {
        return new NamespacedKey(CustomPowers.get(), "logos");
    }

    static boolean on(Player p) {
        return p.getPersistentDataContainer().has(key(), PersistentDataType.BYTE);
    }

    static void set(Player p, boolean on) {
        if (on) p.getPersistentDataContainer().set(key(), PersistentDataType.BYTE, (byte) 1);
        else p.getPersistentDataContainer().remove(key());
    }

    static Component of(Player p, String id) {
        int i = ORDER.indexOf(id);
        PowerStyle st = PowerStyle.of(id);
        if (i < 0 || !on(p)) return Component.text(st.attackIcon(), st.color(), TextDecoration.BOLD);
        // White keeps the picture's own colours
        return Component.text(String.valueOf((char) ('\uE000' + i)), NamedTextColor.WHITE)
                .font(Key.key("dusk", "icons"))
                .decoration(TextDecoration.BOLD, false);
    }

    /** Switches logos on automatically when a server-sent pack containing them loads. */
    @EventHandler
    public void onPack(PlayerResourcePackStatusEvent e) {
        if (e.getStatus() == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED) set(e.getPlayer(), true);
    }
}
