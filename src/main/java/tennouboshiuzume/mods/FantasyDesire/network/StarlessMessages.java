package tennouboshiuzume.mods.FantasyDesire.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.StarlessConstellationRenderer;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessStar;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight.StarlessConstellation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/** 星阵协议：包长度与有限坐标有硬上限，伤害与星辰选择不由客户端提交。 */
public final class StarlessMessages {
    private StarlessMessages() { }

    public record Snapshot(ResourceLocation dimension, UUID owner, UUID castId, UUID bladeId,
            int revision, int activeMask, float selectRange, List<StarlessStar> stars) {
        public Snapshot {
            stars = List.copyOf(stars);
            if (stars.isEmpty() || stars.size() > StarlessStar.MAX_STARS || revision < 0
                    || (activeMask & ~((1 << stars.size()) - 1)) != 0
                    || !Float.isFinite(selectRange) || selectRange < 8 || selectRange > 48)
                throw new IllegalArgumentException("无效的星阵同步数据");
        }

        public static void encode(Snapshot message, FriendlyByteBuf buffer) {
            buffer.writeResourceLocation(message.dimension);
            buffer.writeUUID(message.owner);
            buffer.writeUUID(message.castId);
            buffer.writeUUID(message.bladeId);
            buffer.writeVarInt(message.revision);
            buffer.writeVarInt(message.activeMask);
            buffer.writeFloat(message.selectRange);
            buffer.writeVarInt(message.stars.size());
            for (StarlessStar star : message.stars) {
                writeVec(buffer, star.start());
                writeVec(buffer, star.end());
                buffer.writeLong(star.birthTick());
                buffer.writeLong(star.landTick());
                buffer.writeLong(star.expireTick());
                buffer.writeVarInt(star.seed());
            }
        }

        public static Snapshot decode(FriendlyByteBuf buffer) {
            ResourceLocation dimension = buffer.readResourceLocation();
            UUID owner = buffer.readUUID(), cast = buffer.readUUID(), blade = buffer.readUUID();
            int revision = buffer.readVarInt(), mask = buffer.readVarInt();
            float range = buffer.readFloat();
            int count = readCount(buffer);
            List<StarlessStar> stars = new ArrayList<>(count);
            for (int i = 0; i < count; i++)
                stars.add(new StarlessStar(readVec(buffer), readVec(buffer), buffer.readLong(), buffer.readLong(),
                        buffer.readLong(), buffer.readVarInt()));
            return new Snapshot(dimension, owner, cast, blade, revision, mask, range, stars);
        }

        public static void handle(Snapshot message, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                    () -> () -> StarlessConstellationRenderer.accept(message)));
            context.setPacketHandled(true);
        }
    }

    public record Burst(ResourceLocation dimension, UUID castId, long tick, float radius,
            List<Vec3> centers, List<Integer> seeds) {
        public Burst {
            centers = List.copyOf(centers);
            seeds = List.copyOf(seeds);
            if (centers.isEmpty() || centers.size() > StarlessStar.MAX_STARS || centers.size() != seeds.size()
                    || !Float.isFinite(radius) || radius < 1 || radius > 16 || centers.stream().anyMatch(p -> !StarlessStar.valid(p)))
                throw new IllegalArgumentException("无效的超新星同步数据");
        }

        public static void encode(Burst message, FriendlyByteBuf buffer) {
            buffer.writeResourceLocation(message.dimension);
            buffer.writeUUID(message.castId);
            buffer.writeLong(message.tick);
            buffer.writeFloat(message.radius);
            buffer.writeVarInt(message.centers.size());
            for (int i = 0; i < message.centers.size(); i++) {
                writeVec(buffer, message.centers.get(i));
                buffer.writeVarInt(message.seeds.get(i));
            }
        }

        public static Burst decode(FriendlyByteBuf buffer) {
            ResourceLocation dimension = buffer.readResourceLocation();
            UUID cast = buffer.readUUID();
            long tick = buffer.readLong();
            float radius = buffer.readFloat();
            int count = readCount(buffer);
            List<Vec3> centers = new ArrayList<>(count);
            List<Integer> seeds = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                centers.add(readVec(buffer));
                seeds.add(buffer.readVarInt());
            }
            return new Burst(dimension, cast, tick, radius, centers, seeds);
        }

        public static void handle(Burst message, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                    () -> () -> StarlessConstellationRenderer.accept(message)));
            context.setPacketHandled(true);
        }
    }

    public record AirSlash() {
        public static void encode(AirSlash message, FriendlyByteBuf buffer) { }
        public static AirSlash decode(FriendlyByteBuf buffer) { return new AirSlash(); }
        public static void handle(AirSlash message, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> {
                if (context.getSender() != null)
                    StarlessConstellation.requestAirSlash(context.getSender());
            });
            context.setPacketHandled(true);
        }
    }

    private static int readCount(FriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 1 || count > StarlessStar.MAX_STARS)
            throw new IllegalArgumentException("星辰消息数量越界");
        return count;
    }

    private static void writeVec(FriendlyByteBuf buffer, Vec3 position) {
        buffer.writeDouble(position.x);
        buffer.writeDouble(position.y);
        buffer.writeDouble(position.z);
    }

    private static Vec3 readVec(FriendlyByteBuf buffer) {
        Vec3 position = new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
        if (!StarlessStar.valid(position))
            throw new IllegalArgumentException("星辰消息坐标无效");
        return position;
    }
}
