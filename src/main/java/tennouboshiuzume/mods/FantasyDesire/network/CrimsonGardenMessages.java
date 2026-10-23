package tennouboshiuzume.mods.FantasyDesire.network;

import java.util.*;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.CrimsonGardenRenderer;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.*;
import static tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.*;

/** 协议18：中心花范围放大且仅中心引爆；节点局部坐标，实体世界坐标，时间为游戏 tick。 */
public final class CrimsonGardenMessages {
    private CrimsonGardenMessages() { }
    public static boolean valid(Vec3 p) {
        return p != null && Double.isFinite(p.x) && Double.isFinite(p.y) && Double.isFinite(p.z)
                && Math.abs(p.x) <= 30000000 && Math.abs(p.z) <= 30000000 && Math.abs(p.y) <= 20000000;
    }
    private static boolean size(float v) { return Float.isFinite(v) && v >= .1F && v <= 16; }
    public record Tether(int node, int id, UUID uuid, Vec3 position, float width, float height, long start) {
        public Tether {
            if (node < 0 || node >= MAX_NODES || id < 0 || uuid == null || !valid(position)
                    || !size(width) || !size(height) || start < 0) throw new IllegalArgumentException("无效链接");
        }
    }
    public record Snapshot(ResourceLocation dimension, UUID owner, UUID castId, long generation, int revision,
            long start, long activeStart, long end, long hardEnd, long stopTick, int phase,
            Vec3 center, Shape shape, int pulseInterval, List<Node> nodes, List<Tether> tethers, float charge) {
        public static final int ACTIVE = 0, FINISHED = 1, CANCELLED = 2;
        public Snapshot {
            if (dimension == null || owner == null || castId == null || generation < 0 || revision < 0
                    || start < 0 || start > Long.MAX_VALUE-3000 || activeStart <= start || activeStart-start > 100
                    || end <= activeStart || hardEnd < end || hardEnd-activeStart > 2400
                    || phase < 0 || phase > 2 || stopTick < 0
                    || phase == ACTIVE && stopTick != 0
                    || phase != ACTIVE && (stopTick < start || stopTick > hardEnd+40)
                    || !valid(center) || shape == null || pulseInterval < 4 || pulseInterval > 200
                    || !Float.isFinite(charge) || charge < 0 || charge > 1
                    || nodes == null || nodes.isEmpty() || nodes.size() > MAX_NODES
                    || tethers == null || tethers.size() > MAX_LINKS || phase != ACTIVE && !tethers.isEmpty())
                throw new IllegalArgumentException("无效庭院快照");
            nodes = List.copyOf(nodes); tethers = List.copyOf(tethers);
            for (int i=0; i<nodes.size(); i++) {
                Node n=nodes.get(i); Point p=n.position();
                if (n.id()!=i || n.birth()<start || n.birth()>end
                        || i==0 && (p.x()!=0 || p.y()!=0 || p.z()!=0 || n.birth()!=start)
                        || i>0 && (n.birth()<activeStart || n.birth()<nodes.get(n.parent()).birth())
                        || p.x()*p.x()+p.z()*p.z()>shape.reach()*shape.reach()
                        || Math.abs(p.y())>shape.height())
                    throw new IllegalArgumentException("非法拓扑或节点位置");
            }
            Set<Integer> ids=new HashSet<>(), flowers=new HashSet<>(); Set<UUID> uuids=new HashSet<>();
            for (Tether t:tethers)
                if (t.node()>=nodes.size() || !flowers.add(t.node()) || !ids.add(t.id()) || !uuids.add(t.uuid())
                        || t.start()<activeStart || t.start()>end || t.position().distanceToSqr(center)>256*256)
                    throw new IllegalArgumentException("重复或越界链接");
        }
        public float radius() { return (float)shape.radius(); }
        public float height() { return (float)shape.height(); }
        public boolean newerThan(Snapshot p) {
            return owner.equals(p.owner) && dimension.equals(p.dimension)
                    && (generation>p.generation || generation==p.generation && castId.equals(p.castId) && revision>p.revision);
        }
        public static void encode(Snapshot m,FriendlyByteBuf b) {
            b.writeResourceLocation(m.dimension); b.writeUUID(m.owner); b.writeUUID(m.castId);
            b.writeLong(m.generation); b.writeVarInt(m.revision); b.writeLong(m.start); b.writeLong(m.activeStart);
            b.writeLong(m.end); b.writeLong(m.hardEnd); b.writeLong(m.stopTick); b.writeByte(m.phase); write(b,m.center);
            b.writeDouble(m.shape.radius()); b.writeDouble(m.shape.growth()); b.writeDouble(m.shape.captureScale());
            b.writeDouble(m.shape.height()); b.writeDouble(m.shape.reach());
            b.writeVarInt(m.pulseInterval); b.writeFloat(m.charge); b.writeVarInt(m.nodes.size());
            for (Node n:m.nodes) {
                b.writeVarInt(n.id()); b.writeInt(n.parent());
                b.writeDouble(n.position().x()); b.writeDouble(n.position().y()); b.writeDouble(n.position().z());
                b.writeByte(n.stage()); b.writeLong(n.birth());
            }
            b.writeVarInt(m.tethers.size());
            for (Tether t:m.tethers) {
                b.writeVarInt(t.node); b.writeVarInt(t.id); b.writeUUID(t.uuid); write(b,t.position);
                b.writeFloat(t.width); b.writeFloat(t.height); b.writeLong(t.start);
            }
        }
        public static Snapshot decode(FriendlyByteBuf b) {
            ResourceLocation dim=b.readResourceLocation(); UUID owner=b.readUUID(),cast=b.readUUID();
            long gen=b.readLong(); int revision=b.readVarInt();
            long start=b.readLong(),active=b.readLong(),end=b.readLong(),hard=b.readLong(),stop=b.readLong();
            int phase=b.readUnsignedByte(); Vec3 center=read(b);
            Shape shape=new Shape(b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble());
            int interval=b.readVarInt(); float charge=b.readFloat(); int count=b.readVarInt();
            if (count<1 || count>MAX_NODES) throw new IllegalArgumentException("花节点数量越界");
            List<Node> nodes=new ArrayList<>(count);
            for (int i=0;i<count;i++) nodes.add(new Node(b.readVarInt(),b.readInt(),
                    new Point(b.readDouble(),b.readDouble(),b.readDouble()),b.readUnsignedByte(),b.readLong()));
            count=b.readVarInt();
            if (count<0 || count>MAX_LINKS) throw new IllegalArgumentException("链接数量越界");
            List<Tether> links=new ArrayList<>(count);
            for (int i=0;i<count;i++) links.add(new Tether(b.readVarInt(),b.readVarInt(),b.readUUID(),read(b),
                    b.readFloat(),b.readFloat(),b.readLong()));
            return new Snapshot(dim,owner,cast,gen,revision,start,active,end,hard,stop,phase,center,shape,interval,nodes,links,charge);
        }
        public static void handle(Snapshot m,Supplier<NetworkEvent.Context> supplier) {
            var context=supplier.get();
            context.enqueueWork(()->DistExecutor.unsafeRunWhenOn(Dist.CLIENT,()->()->CrimsonGardenRenderer.accept(m)));
            context.setPacketHandled(true);
        }
    }
    public record Pulse(ResourceLocation dimension, UUID owner, UUID castId, int revision, long tick,
                        int mode, Vec3 position, Vec3 destination, float radius) {
        public static final int GROW=0, RHYTHM=1, FINALE=2;
        public Pulse {
            if (dimension==null || owner==null || castId==null || revision<0 || tick<0 || mode<0 || mode>2
                    || !valid(position) || !valid(destination) || !Float.isFinite(radius) || radius<.1 || radius>32)
                throw new IllegalArgumentException("无效庭院脉冲");
        }
        public static void encode(Pulse m,FriendlyByteBuf b) {
            b.writeResourceLocation(m.dimension); b.writeUUID(m.owner); b.writeUUID(m.castId); b.writeVarInt(m.revision);
            b.writeLong(m.tick); b.writeByte(m.mode); write(b,m.position); write(b,m.destination); b.writeFloat(m.radius);
        }
        public static Pulse decode(FriendlyByteBuf b) {
            return new Pulse(b.readResourceLocation(),b.readUUID(),b.readUUID(),b.readVarInt(),b.readLong(),
                    b.readUnsignedByte(),read(b),read(b),b.readFloat());
        }
        public static void handle(Pulse m,Supplier<NetworkEvent.Context> supplier) {
            var context=supplier.get();
            context.enqueueWork(()->DistExecutor.unsafeRunWhenOn(Dist.CLIENT,()->()->CrimsonGardenRenderer.accept(m)));
            context.setPacketHandled(true);
        }
    }
    private static void write(FriendlyByteBuf b,Vec3 p) { b.writeDouble(p.x); b.writeDouble(p.y); b.writeDouble(p.z); }
    private static Vec3 read(FriendlyByteBuf b) { return new Vec3(b.readDouble(),b.readDouble(),b.readDouble()); }
}
