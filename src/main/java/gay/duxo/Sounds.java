package gay.duxo.miniround;

import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/**
 * Plays sounds to one player only. Works for vanilla sounds and for sounds that exist only
 * in the resource pack (never registered on the server).
 *
 *   Sounds.play(player, "sound_test", 1f, 1f)                         -> miniround:sound_test
 *   Sounds.play(player, Identifier.withDefaultNamespace("entity.villager.no"), 1f, 1f)
 */
public final class Sounds {
    private Sounds() {}

    /** Pack sound in the miniround namespace. */
    public static void play(ServerPlayer player, String path, float volume, float pitch) {
        play(player, Identifier.fromNamespaceAndPath(FracturedMinirounds.NAMESPACE, path), volume, pitch);
    }

    public static void play(ServerPlayer player, Identifier id, float volume, float pitch) {
        SoundEvent event = SoundEvent.createVariableRangeEvent(id);
        player.connection.send(new ClientboundSoundEntityPacket(
                Holder.direct(event), SoundSource.PLAYERS, player, volume, pitch, player.getRandom().nextLong()));
    }
}