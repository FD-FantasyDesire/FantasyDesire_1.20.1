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
import org.jetbrains.annotations.NotNull;
import tennouboshiuzume.mods.FantasyDesire.init.FDParticles;
import tennouboshiuzume.mods.FantasyDesire.utils.ColorUtils;

import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/** 单次 AOE 冲击：颜色为 RRGGBB，透明度 0～1，寿命为 tick，范围为格半径。 */
public record TechExplosionParticleOptions(int color, float alpha, int lifetime, float radius, long seed, Variant variant) implements ParticleOptions {
    // 粒子注册 ID 区分预设，保留 Tech 的命令、Codec 字段和网络包格式。
    public enum Variant {
        TECH("tech_explosion"), ARCANE("arcane_explosion");

        public final String id;

        Variant(String id) { this.id = id; }
    }

    public static final int DEFAULT_LIFETIME = 24;
    public static final int MAX_LIFETIME = 1200;
    public static final float MAX_RADIUS = 128;
    private static final Codec<Integer> RGB = Codec.STRING.comapFlatMap(value -> {
        try { return DataResult.success(parseColor(value)); }
        catch (IllegalArgumentException error) { return DataResult.error(() -> "颜色必须为 RRGGBB"); }
    }, value -> String.format(Locale.ROOT, "%06X", value));
    public static final Codec<TechExplosionParticleOptions> CODEC = codecFor(Variant.TECH);

    public static Codec<TechExplosionParticleOptions> codecFor(Variant variant) {
        return RecordCodecBuilder.create(instance -> instance.group(
            RGB.fieldOf("color").forGetter(TechExplosionParticleOptions::color),
            Codec.floatRange(0, 1).fieldOf("alpha").forGetter(TechExplosionParticleOptions::alpha),
            Codec.intRange(1, MAX_LIFETIME).fieldOf("lifetime").forGetter(TechExplosionParticleOptions::lifetime),
            Codec.floatRange(Float.MIN_NORMAL, MAX_RADIUS).fieldOf("radius").forGetter(TechExplosionParticleOptions::radius),
            Codec.LONG.optionalFieldOf("seed", 0L).forGetter(TechExplosionParticleOptions::seed)
        ).apply(instance, (color, alpha, lifetime, radius, seed) ->
                new TechExplosionParticleOptions(color, alpha, lifetime, radius, seed, variant)));
    }

    public TechExplosionParticleOptions {
        Objects.requireNonNull(variant, "variant");
        if (color < 0 || color > 0xFFFFFF || !Float.isFinite(alpha) || alpha < 0 || alpha > 1
                || lifetime < 1 || lifetime > MAX_LIFETIME || !Float.isFinite(radius) || radius < Float.MIN_NORMAL
                || radius > MAX_RADIUS) throw new IllegalArgumentException("无效的爆炸粒子参数");
    }

    public TechExplosionParticleOptions(int color, float alpha, int lifetime, float radius, long seed) {
        this(color, alpha, lifetime, radius, seed, Variant.TECH);
    }

    public TechExplosionParticleOptions(String color, float alpha, int lifetime, float radius) {
        this(parseColor(color), alpha, lifetime, radius);
    }

    /** 保留四参数 API；随机只在构造时发生，完整种子随后随包同步。 */
    public TechExplosionParticleOptions(int color, float alpha, int lifetime, float radius) {
        this(color, alpha, lifetime, radius, ThreadLocalRandom.current().nextLong());
    }

    public TechExplosionParticleOptions(String color, float alpha, int lifetime, float radius, long seed) {
        this(parseColor(color), alpha, lifetime, radius, seed);
    }

    /** 固定种子映射为水平角、旋转正反和精确的两段 16 位散布种子；不随帧重随机。 */
    public float[] variation() {
        long bits = seed + 0x9E3779B97F4A7C15L;
        bits = (bits ^ bits >>> 30) * 0xBF58476D1CE4E5B9L;
        bits = (bits ^ bits >>> 27) * 0x94D049BB133111EBL;
        bits ^= bits >>> 31;
        return new float[]{(bits & 0xFFFFFF) * (float) (Math.PI * 2 / 0x1000000),
                (bits & 0x1000000) == 0 ? -1 : 1, (bits >>> 32) & 0xFFFF, (bits >>> 48) & 0xFFFF};
    }

    private static int parseColor(String color) {
        if (color == null) throw new IllegalArgumentException("颜色必须为 RRGGBB");
        return ColorUtils.parseRgb(color);
    }

    public static final Deserializer<TechExplosionParticleOptions> DESERIALIZER = new Deserializer<>() {
        @Override
        public TechExplosionParticleOptions fromCommand(ParticleType<TechExplosionParticleOptions> type, StringReader reader)
                throws CommandSyntaxException {
            reader.expect(' '); int color = ColorUtils.readRgb(reader);
            reader.expect(' '); float alpha = reader.readFloat();
            reader.expect(' '); int lifetime = reader.readInt();
            reader.expect(' '); float radius = reader.readFloat();
            // 命名子段与后续原版坐标无歧义，原有四参数命令继续可用。
            Long seed = null;
            if (reader.getRemaining().startsWith(" seed ")) {
                reader.setCursor(reader.getCursor() + 6);
                seed = reader.readLong();
            }
            try {
                return new TechExplosionParticleOptions(color, alpha, lifetime, radius,
                        seed == null ? ThreadLocalRandom.current().nextLong() : seed, variantOf(type));
            }
            catch (IllegalArgumentException error) {
                throw new SimpleCommandExceptionType(Component.literal(error.getMessage())).createWithContext(reader);
            }
        }

        @Override
        public TechExplosionParticleOptions fromNetwork(ParticleType<TechExplosionParticleOptions> type, FriendlyByteBuf buffer) {
            return new TechExplosionParticleOptions(buffer.readInt(), buffer.readFloat(), buffer.readVarInt(), buffer.readFloat(), buffer.readLong(), variantOf(type));
        }
    };

    @Override public void writeToNetwork(FriendlyByteBuf buffer) {
        buffer.writeInt(color); buffer.writeFloat(alpha); buffer.writeVarInt(lifetime); buffer.writeFloat(radius); buffer.writeLong(seed);
    }

    @Override public @NotNull String writeToString() {
        return String.format(Locale.ROOT, "fantasydesire:%s %06X %.9g %d %.9g seed %d", variant.id, color, alpha, lifetime, radius, seed);
    }

    private static Variant variantOf(ParticleType<TechExplosionParticleOptions> type) {
        return type == FDParticles.ARCANE_EXPLOSION.get() ? Variant.ARCANE : Variant.TECH;
    }

    @Override public @NotNull ParticleType<?> getType() {
        return variant == Variant.ARCANE ? FDParticles.ARCANE_EXPLOSION.get() : FDParticles.TECH_EXPLOSION.get();
    }
}
