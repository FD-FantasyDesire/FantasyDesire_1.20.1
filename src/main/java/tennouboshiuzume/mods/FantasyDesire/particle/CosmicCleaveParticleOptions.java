package tennouboshiuzume.mods.FantasyDesire.particle;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.init.FDParticles;
import tennouboshiuzume.mods.FantasyDesire.utils.ColorUtils;

import java.math.BigDecimal;

/** 两端坐标决定裂口长度，宽厚按原型比例缩放；唯一颜色只控制裂口边缘。 */
public final class CosmicCleaveParticleOptions implements ParticleOptions {
    private record Parameters(Vec3 start, Vec3 end, int lifetime, int edgeColor, long seed) {
    }

    private static final Codec<Parameters> PARAMETERS = RecordCodecBuilder.create(i -> i.group(
            Vec3.CODEC.fieldOf("start").forGetter(Parameters::start),
            Vec3.CODEC.fieldOf("end").forGetter(Parameters::end),
            Codec.INT.fieldOf("lifetime").forGetter(Parameters::lifetime),
            Codec.INT.fieldOf("edgeColor").forGetter(Parameters::edgeColor),
            Codec.LONG.fieldOf("seed").forGetter(Parameters::seed)).apply(i, Parameters::new));

    public static final Codec<CosmicCleaveParticleOptions> CODEC = PARAMETERS.flatXmap(p -> {
        try {
            return DataResult.success(new CosmicCleaveParticleOptions(p.start, p.end, p.lifetime, p.edgeColor, p.seed));
        } catch (IllegalArgumentException e) {
            return DataResult.error(e::getMessage);
        }
    }, o -> DataResult.success(new Parameters(o.start, o.end, o.lifetime, o.edgeColor, o.seed)));

    public static final Deserializer<CosmicCleaveParticleOptions> DESERIALIZER = new Deserializer<>() {
        private double number(StringReader r) throws CommandSyntaxException {
            r.expect(' ');
            return r.readDouble();
        }

        @Override
        public CosmicCleaveParticleOptions fromCommand(ParticleType<CosmicCleaveParticleOptions> type,
                StringReader r) throws CommandSyntaxException {
            Vec3 start = new Vec3(number(r), number(r), number(r));
            Vec3 end = new Vec3(number(r), number(r), number(r));
            r.expect(' ');
            int lifetime = r.readInt();
            r.expect(' ');
            int color = ColorUtils.readRgb(r);
            r.expect(' ');
            long seed = r.readLong();
            try {
                return new CosmicCleaveParticleOptions(start, end, lifetime, color, seed);
            } catch (IllegalArgumentException e) {
                throw new SimpleCommandExceptionType(Component.literal(e.getMessage())).createWithContext(r);
            }
        }

        @Override
        public CosmicCleaveParticleOptions fromNetwork(ParticleType<CosmicCleaveParticleOptions> type,
                FriendlyByteBuf b) {
            Vec3 start = new Vec3(b.readDouble(), b.readDouble(), b.readDouble());
            Vec3 end = new Vec3(b.readDouble(), b.readDouble(), b.readDouble());
            return new CosmicCleaveParticleOptions(start, end, b.readInt(), b.readInt(), b.readLong());
        }
    };

    public final Vec3 start, end;
    public final int lifetime, edgeColor;
    public final long seed;

    public CosmicCleaveParticleOptions(Vec3 start, Vec3 end, int lifetime, int edgeColor, long seed) {
        if (!validPosition(start) || !validPosition(end))
            throw new IllegalArgumentException("CosmicCleave coordinates must be finite");
        double distance = start.distanceTo(end);
        // 不设玩法长度上下限；重合端点或无法表示的尺寸不能形成有效裂口。
        if (!(distance > 0.0) || !Double.isFinite(distance)
                || !Float.isFinite((float) (distance * 0.5))
                || (float) (distance * 0.5 * 0.28 / 3.1) <= 0F)
            throw new IllegalArgumentException("CosmicCleave endpoints must define a finite nonzero segment");
        this.start = start;
        this.end = end;
        this.lifetime = Math.max(1, lifetime);
        this.edgeColor = edgeColor & 0xFFFFFF;
        this.seed = seed;
    }

    /** 将完整 long 混合到 float 可精确表示的 16 位种子，避免大数转换丢失随机信息。 */
    public float shaderSeed() {
        long mixed = seed;
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        mixed ^= mixed >>> 31;
        return (float) (mixed & 0xFFFFL);
    }

    private static boolean validPosition(Vec3 p) {
        return p != null && Double.isFinite(p.x) && Double.isFinite(p.y) && Double.isFinite(p.z);
    }

    @Override
    public ParticleType<?> getType() {
        return FDParticles.COSMIC_CLEAVE.get();
    }

    @Override
    public void writeToNetwork(FriendlyByteBuf b) {
        b.writeDouble(start.x); b.writeDouble(start.y); b.writeDouble(start.z);
        b.writeDouble(end.x); b.writeDouble(end.y); b.writeDouble(end.z);
        b.writeInt(lifetime); b.writeInt(edgeColor); b.writeLong(seed);
    }

    @Override
    public String writeToString() {
        // Brigadier 数字不接受科学计数法；用十进制文本保留网络参数的精度。
        return "fantasydesire:cosmic_cleave " + decimal(start.x) + " " + decimal(start.y) + " " + decimal(start.z)
                + " " + decimal(end.x) + " " + decimal(end.y) + " " + decimal(end.z)
                + " " + lifetime + " " + ColorUtils.formatRgb(edgeColor) + " " + seed;
    }

    private static String decimal(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}
