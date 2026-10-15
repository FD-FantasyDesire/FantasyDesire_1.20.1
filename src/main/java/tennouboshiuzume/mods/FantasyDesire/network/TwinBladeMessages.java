package tennouboshiuzume.mods.FantasyDesire.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.TwinBladeMirrorRenderer;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.twinblade.TwinBladeMirror;

import java.util.UUID;
import java.util.function.Supplier;

/** 镜像会话仅由服务端向客户端发送，不接受客户端提交目标、位置或伤害。时间单位：游戏 tick。 */
public final class TwinBladeMessages {
    private TwinBladeMessages() { }

    public record Snapshot(ResourceLocation dimension, UUID owner, UUID castId, int revision,
            long startTick, long expireTick, boolean active, int targetId, UUID target, Vec3 center, float charge) {
        public Snapshot {
            if (dimension == null || owner == null || castId == null || revision < 0 || startTick < 0
                    || expireTick <= startTick || expireTick - startTick > 1200 || targetId < -1
                    || (targetId >= 0) != (target != null) || !active && targetId != -1
                    || !TwinBladeMirror.valid(center) || !Float.isFinite(charge) || charge < 0 || charge > 1)
                throw new IllegalArgumentException("无效的双子镜像会话数据");
        }

        public boolean newerThan(Snapshot previous) {
            if (!owner.equals(previous.owner) || !dimension.equals(previous.dimension)) return false;
            return castId.equals(previous.castId) ? revision > previous.revision : startTick >= previous.startTick;
        }

        public static void encode(Snapshot message, FriendlyByteBuf buffer) {
            buffer.writeResourceLocation(message.dimension);
            buffer.writeUUID(message.owner);
            buffer.writeUUID(message.castId);
            buffer.writeVarInt(message.revision);
            buffer.writeLong(message.startTick);
            buffer.writeLong(message.expireTick);
            buffer.writeBoolean(message.active);
            buffer.writeVarInt(message.targetId);
            if (message.target != null) buffer.writeUUID(message.target);
            writeVec(buffer, message.center);
            buffer.writeFloat(message.charge);
        }

        public static Snapshot decode(FriendlyByteBuf buffer) {
            ResourceLocation dimension = buffer.readResourceLocation();
            UUID owner = buffer.readUUID(), castId = buffer.readUUID();
            int revision = buffer.readVarInt();
            long start = buffer.readLong(), expire = buffer.readLong();
            boolean active = buffer.readBoolean();
            int targetId = buffer.readVarInt();
            UUID target = targetId >= 0 ? buffer.readUUID() : null;
            return new Snapshot(dimension, owner, castId, revision, start, expire, active, targetId, target,
                    readVec(buffer), buffer.readFloat());
        }

        public static void handle(Snapshot message, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                    () -> () -> TwinBladeMirrorRenderer.accept(message)));
            context.setPacketHandled(true);
        }
    }

    /** 交锋和爆发的瞬时视觉事件；不包含客户端可提交的伤害或施放请求。 */
    public record Pulse(ResourceLocation dimension, UUID owner, UUID castId, int revision, long tick,
            int mode, Vec3 center, Vec3 origin, float roll, float strength, float radius) {
        public static final int CLASH = 0, BURST = 1, FINALE = 2;

        public Pulse {
            if (dimension == null || owner == null || castId == null || revision < 0 || tick < 0
                    || mode < CLASH || mode > FINALE || !TwinBladeMirror.valid(center) || !TwinBladeMirror.valid(origin)
                    || !Float.isFinite(roll) || !Float.isFinite(strength) || strength < 0 || strength > 1
                    || !Float.isFinite(radius) || (mode == CLASH ? radius != 0 : radius < 1 || radius > 32))
                throw new IllegalArgumentException("无效的双子交锋事件");
        }

        public static void encode(Pulse message, FriendlyByteBuf buffer) {
            buffer.writeResourceLocation(message.dimension);
            buffer.writeUUID(message.owner);
            buffer.writeUUID(message.castId);
            buffer.writeVarInt(message.revision);
            buffer.writeLong(message.tick);
            buffer.writeByte(message.mode);
            writeVec(buffer, message.center);
            writeVec(buffer, message.origin);
            buffer.writeFloat(message.roll);
            buffer.writeFloat(message.strength);
            buffer.writeFloat(message.radius);
        }

        public static Pulse decode(FriendlyByteBuf buffer) {
            return new Pulse(buffer.readResourceLocation(), buffer.readUUID(), buffer.readUUID(), buffer.readVarInt(),
                    buffer.readLong(), buffer.readUnsignedByte(), readVec(buffer), readVec(buffer), buffer.readFloat(),
                    buffer.readFloat(), buffer.readFloat());
        }

        public static void handle(Pulse message, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                    () -> () -> TwinBladeMirrorRenderer.accept(message)));
            context.setPacketHandled(true);
        }
    }

    private static void writeVec(FriendlyByteBuf buffer, Vec3 point) {
        buffer.writeDouble(point.x);
        buffer.writeDouble(point.y);
        buffer.writeDouble(point.z);
    }

    private static Vec3 readVec(FriendlyByteBuf buffer) {
        return new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }
}
