package tennouboshiuzume.mods.FantasyDesire.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.PlayerVisualStateCache;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

public final class FDNetwork {
    // 新增 SmartPistol 无实体会话快照同步协议（Snapshot）。
    private static final String PROTOCOL_VERSION = "39";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(FantasyDesire.MODID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals);

    private FDNetwork() {
    }

    public static void register() {
        CHANNEL.registerMessage(0, PlayerVisualStateMessage.class,
                PlayerVisualStateMessage::encode,
                PlayerVisualStateMessage::decode,
                PlayerVisualStateMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(1, StarlessMessages.Snapshot.class, StarlessMessages.Snapshot::encode,
                StarlessMessages.Snapshot::decode, StarlessMessages.Snapshot::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(2, StarlessMessages.Burst.class, StarlessMessages.Burst::encode,
                StarlessMessages.Burst::decode, StarlessMessages.Burst::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(3, StarlessMessages.AirSlash.class, StarlessMessages.AirSlash::encode,
                StarlessMessages.AirSlash::decode, StarlessMessages.AirSlash::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(4, TwinBladeMessages.Snapshot.class, TwinBladeMessages.Snapshot::encode,
                TwinBladeMessages.Snapshot::decode, TwinBladeMessages.Snapshot::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(5, TwinBladeMessages.Pulse.class, TwinBladeMessages.Pulse::encode,
                TwinBladeMessages.Pulse::decode, TwinBladeMessages.Pulse::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(6, CrimsonGardenMessages.Snapshot.class, CrimsonGardenMessages.Snapshot::encode,
                CrimsonGardenMessages.Snapshot::decode, CrimsonGardenMessages.Snapshot::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(7, CrimsonGardenMessages.Pulse.class, CrimsonGardenMessages.Pulse::encode,
                CrimsonGardenMessages.Pulse::decode, CrimsonGardenMessages.Pulse::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(8, PureSnowPrismMessage.class, PureSnowPrismMessage::encode,
                PureSnowPrismMessage::decode, PureSnowPrismMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(9, GlacierWaveMessages.Wave.class, GlacierWaveMessages.Wave::encode,
                GlacierWaveMessages.Wave::decode, GlacierWaveMessages.Wave::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(10, SealedFateMessages.Snapshot.class, SealedFateMessages.Snapshot::encode,
                SealedFateMessages.Snapshot::decode, SealedFateMessages.Snapshot::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(11, SmartPistolMessages.VisualEvent.class, SmartPistolMessages.VisualEvent::encode,
                SmartPistolMessages.VisualEvent::decode, SmartPistolMessages.VisualEvent::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(12, OrdnanceVfxMessages.Spawn.class, OrdnanceVfxMessages.Spawn::encode,
                OrdnanceVfxMessages.Spawn::decode, OrdnanceVfxMessages.Spawn::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(13, SmartPistolMessages.Snapshot.class, SmartPistolMessages.Snapshot::encode,
                SmartPistolMessages.Snapshot::decode, SmartPistolMessages.Snapshot::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void sendToTrackingAndSelf(ServerPlayer player, PlayerVisualStateMessage message) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), message);
    }

    public static void sendToPlayer(ServerPlayer player, PlayerVisualStateMessage message) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }

    public record PlayerVisualStateMessage(UUID playerId, int flags) {
        public static void encode(PlayerVisualStateMessage message, FriendlyByteBuf buffer) {
            buffer.writeUUID(message.playerId);
            buffer.writeByte(message.flags);
        }

        public static PlayerVisualStateMessage decode(FriendlyByteBuf buffer) {
            return new PlayerVisualStateMessage(buffer.readUUID(), buffer.readUnsignedByte());
        }

        public static void handle(PlayerVisualStateMessage message, Supplier<NetworkEvent.Context> contextSupplier) {
            FDNetworkBuf.enqueueClient(contextSupplier, () -> () -> PlayerVisualStateCache.set(message.playerId, message.flags));
        }
    }
}
