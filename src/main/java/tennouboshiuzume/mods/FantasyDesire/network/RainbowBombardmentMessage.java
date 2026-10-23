package tennouboshiuzume.mods.FantasyDesire.network;

import java.util.*;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.RainbowBombardmentRenderer;
import static tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.RainbowBombardmentTiming.*;

/** 仅服务端到客户端的有序存续光束快照；取消快照作为墓碑保留。 */
public record RainbowBombardmentMessage(ResourceLocation dimension, UUID owner, UUID castId,
        long generation, long start, long tick, int revision, boolean cancelled, List<Strike> strikes) {
    public record Strike(int id, long born, long end, Vec3 source, Vec3 target, int seed) {
        public Strike withTarget(Vec3 point) { return new Strike(id, born, end, source, point, seed); }
    }
    public RainbowBombardmentMessage {
        strikes = List.copyOf(strikes);
        if (dimension == null || owner == null || castId == null || generation < 1 || start < 0
                || tick < start || tick - start > DURATION + 40 || revision < 1
                || strikes.size() > MAX_BEAMS || cancelled && !strikes.isEmpty()
                || !cancelled && tick - start >= DURATION)
            throw new IllegalArgumentException("虹彩轰击快照参数无效");
        Set<Integer> ids = new HashSet<>();
        for (Strike s : strikes) if (s == null || !ids.add(s.id) || s.id < 0 || !launch((long) s.id * SPAWN_INTERVAL)
                || s.born != start + (long) s.id * SPAWN_INTERVAL || s.born > tick || s.end <= tick
                || s.end != Math.min(start + DURATION, s.born + BEAM_LIFE)
                || !valid(s.source) || !valid(s.target) || s.seed < 0 || s.seed >= 10000
                || s.source.distanceToSqr(s.target) > 160 * 160)
            throw new IllegalArgumentException("虹彩激光状态无效");
    }
    public static boolean valid(Vec3 p) {
        return p != null && Double.isFinite(p.x) && Double.isFinite(p.y) && Double.isFinite(p.z)
                && Math.abs(p.x) <= 30_000_000 && Math.abs(p.z) <= 30_000_000 && Math.abs(p.y) <= 4096;
    }
    public static void encode(RainbowBombardmentMessage m, FriendlyByteBuf b) {
        b.writeResourceLocation(m.dimension); b.writeUUID(m.owner); b.writeUUID(m.castId);
        b.writeLong(m.generation); b.writeLong(m.start); b.writeLong(m.tick);
        b.writeVarInt(m.revision); b.writeBoolean(m.cancelled); b.writeVarInt(m.strikes.size());
        for (Strike s : m.strikes) {
            b.writeVarInt(s.id); b.writeLong(s.born); b.writeLong(s.end);
            b.writeDouble(s.source.x); b.writeDouble(s.source.y); b.writeDouble(s.source.z);
            b.writeDouble(s.target.x); b.writeDouble(s.target.y); b.writeDouble(s.target.z); b.writeVarInt(s.seed);
        }
    }
    public static RainbowBombardmentMessage decode(FriendlyByteBuf b) {
        ResourceLocation dimension = b.readResourceLocation(); UUID owner = b.readUUID(), cast = b.readUUID();
        long generation = b.readLong(), start = b.readLong(), tick = b.readLong();
        int revision = b.readVarInt(); boolean cancelled = b.readBoolean(); int count = b.readVarInt();
        if (count < 0 || count > MAX_BEAMS) throw new IllegalArgumentException("虹彩激光数量超限");
        List<Strike> strikes = new ArrayList<>(count);
        for (int i = 0; i < count; i++) strikes.add(new Strike(b.readVarInt(), b.readLong(), b.readLong(),
                new Vec3(b.readDouble(), b.readDouble(), b.readDouble()),
                new Vec3(b.readDouble(), b.readDouble(), b.readDouble()), b.readVarInt()));
        return new RainbowBombardmentMessage(dimension, owner, cast, generation, start, tick, revision, cancelled, strikes);
    }
    public static void handle(RainbowBombardmentMessage m, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> RainbowBombardmentRenderer.accept(m)));
        context.setPacketHandled(true);
    }
}
