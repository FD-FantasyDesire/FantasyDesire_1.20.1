package tennouboshiuzume.mods.FantasyDesire.network;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.PureSnowPrismRenderer;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.PureSnowPrismLogic;

/** 七槽棱镜网络状态；命中和目标选择始终由服务端决定。 */
public record PureSnowPrismMessage(ResourceLocation dimension, UUID owner, UUID castId, long generation,
        long start, long tick, int revision, boolean cancelled, Vec3 ownerPosition, float ownerYaw,
        UUID focusTarget, Vec3 convergence, List<PrismTarget> prisms) {
    private static final double WORLD_LIMIT = 30_000_000;
    private static final int MAX_TICKS_AFTER_START = PureSnowPrismLogic.DURATION + 40;

    public record PrismTarget(int slot, UUID target, Vec3 convergence, Vec3 entryEnd, Vec3 endpoint) { }

    public PureSnowPrismMessage {
        prisms = List.copyOf(prisms);
        if (dimension == null || owner == null || castId == null || generation < 1 || start < 0
                || start > Long.MAX_VALUE - MAX_TICKS_AFTER_START
                || tick < start || tick - start > MAX_TICKS_AFTER_START || revision < 1
                || !valid(ownerPosition) || !Float.isFinite(ownerYaw) || Math.abs(ownerYaw) > 360
                || prisms.size() != (cancelled ? 0 : PureSnowPrismLogic.PRISM_COUNT)
                || !cancelled && tick - start >= PureSnowPrismLogic.DURATION
                || focusTarget == null && convergence != null
                || convergence != null && (!valid(convergence) || convergence.distanceToSqr(ownerPosition) > 16 * 16)
                || cancelled && focusTarget != null || !cancelled && focusTarget != null
                        && prisms.stream().anyMatch(p -> p == null || p.endpoint() == null
                                || !focusTarget.equals(p.target())))
            throw new IllegalArgumentException("七曜棱镜快照参数无效");
        Set<Integer> slots = new HashSet<>();
        for (PrismTarget prism : prisms) {
            if (prism == null || prism.slot() < 0 || prism.slot() >= PureSnowPrismLogic.PRISM_COUNT
                    || !slots.add(prism.slot()) || (prism.target() == null) != (prism.endpoint() == null)
                    || (prism.target() == null) != (prism.entryEnd() == null)
                    || prism.convergence() != null && (prism.target() == null || !valid(prism.convergence())
                            || prism.convergence().distanceToSqr(ownerPosition) > 16 * 16)
                    || prism.entryEnd() != null && (!valid(prism.entryEnd())
                            || prism.entryEnd().distanceToSqr(ownerPosition) > 80 * 80)
                    || prism.endpoint() != null && (!valid(prism.endpoint())
                            || prism.endpoint().distanceToSqr(ownerPosition) > 80 * 80))
                throw new IllegalArgumentException("七曜棱镜槽位无效");
        }
        if (!cancelled && slots.size() != PureSnowPrismLogic.PRISM_COUNT)
            throw new IllegalArgumentException("七曜棱镜槽位不完整");
        for (PrismTarget prism : prisms) if (prism.target() != null) {
            var group = prisms.stream().filter(p -> prism.target().equals(p.target())).toList();
            if (group.size() < 2 && prism.convergence() != null
                    || group.stream().anyMatch(p -> !java.util.Objects.equals(p.convergence(), prism.convergence()))
                    || focusTarget != null && !java.util.Objects.equals(convergence, prism.convergence()))
                throw new IllegalArgumentException("七曜棱镜同目标合束状态不一致");
        }
    }

    private static boolean valid(Vec3 point) {
        return point != null && Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z)
                && Math.abs(point.x) <= WORLD_LIMIT && Math.abs(point.y) <= WORLD_LIMIT
                && Math.abs(point.z) <= WORLD_LIMIT;
    }

    public static void encode(PureSnowPrismMessage message, FriendlyByteBuf buffer) {
        buffer.writeResourceLocation(message.dimension()); buffer.writeUUID(message.owner());
        buffer.writeUUID(message.castId()); buffer.writeLong(message.generation()); buffer.writeLong(message.start());
        buffer.writeLong(message.tick()); buffer.writeVarInt(message.revision()); buffer.writeBoolean(message.cancelled());
        writeVec(buffer, message.ownerPosition()); buffer.writeFloat(message.ownerYaw());
        buffer.writeBoolean(message.focusTarget() != null);
        if (message.focusTarget() != null) {
            buffer.writeUUID(message.focusTarget()); buffer.writeBoolean(message.convergence() != null);
            if (message.convergence() != null) writeVec(buffer, message.convergence());
        }
        buffer.writeVarInt(message.prisms().size());
        for (PrismTarget prism : message.prisms()) {
            buffer.writeVarInt(prism.slot()); buffer.writeBoolean(prism.target() != null);
            if (prism.target() != null) {
                buffer.writeUUID(prism.target());
                buffer.writeBoolean(prism.convergence() != null);
                if (prism.convergence() != null) writeVec(buffer, prism.convergence());
                writeVec(buffer, prism.entryEnd()); writeVec(buffer, prism.endpoint());
            }
        }
    }

    public static PureSnowPrismMessage decode(FriendlyByteBuf buffer) {
        ResourceLocation dimension = buffer.readResourceLocation(); UUID owner = buffer.readUUID();
        UUID castId = buffer.readUUID(); long generation = buffer.readLong(), start = buffer.readLong(), tick = buffer.readLong();
        int revision = buffer.readVarInt(); boolean cancelled = buffer.readBoolean();
        Vec3 ownerPosition = readVec(buffer); float ownerYaw = buffer.readFloat();
        UUID focus = buffer.readBoolean() ? buffer.readUUID() : null;
        Vec3 convergence = focus != null && buffer.readBoolean() ? readVec(buffer) : null;
        int count = buffer.readVarInt();
        if (count != (cancelled ? 0 : PureSnowPrismLogic.PRISM_COUNT))
            throw new IllegalArgumentException("七曜棱镜快照数量无效");
        List<PrismTarget> prisms = new java.util.ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int slot = buffer.readVarInt(); UUID target = buffer.readBoolean() ? buffer.readUUID() : null;
            Vec3 meeting = target != null && buffer.readBoolean() ? readVec(buffer) : null;
            Vec3 entryEnd = target == null ? null : readVec(buffer);
            Vec3 endpoint = target == null ? null : readVec(buffer);
            prisms.add(new PrismTarget(slot, target, meeting, entryEnd, endpoint));
        }
        return new PureSnowPrismMessage(dimension, owner, castId, generation, start, tick, revision,
                cancelled, ownerPosition, ownerYaw, focus, convergence, prisms);
    }

    private static void writeVec(FriendlyByteBuf buffer, Vec3 point) {
        buffer.writeDouble(point.x); buffer.writeDouble(point.y); buffer.writeDouble(point.z);
    }
    private static Vec3 readVec(FriendlyByteBuf buffer) {
        return new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }

    public static void handle(PureSnowPrismMessage message, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> PureSnowPrismRenderer.accept(message)));
        context.setPacketHandled(true);
    }
}
