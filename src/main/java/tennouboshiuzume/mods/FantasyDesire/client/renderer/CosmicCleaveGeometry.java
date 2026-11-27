package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import tennouboshiuzume.mods.FantasyDesire.client.particle.CosmicCleaveParticle;

/**
 * 批量生成严格笔直的修长锐角棱形次元切口（零中轴弯曲、直边锐角针芒收尖、大长宽比凌厉断面）
 * 以及紫/洋红/冷白飘散裂隙星屑。
 * 顶点 RGB 输出未预乘的「基准染色 × 尖端/初斩热点亮度」，A 通道输出不透明度，
 * 由 {@code fd_cosmic_cleave_coverage.fsh} 执行 {@code vec4(rgb * a, a)} 预乘后参与 {@code GL_MAX} 并集混合，
 * 既保持全精度插值又彻底杜绝近处低透明旧切痕啃穿远处满亮度新切痕的合并破洞 Bug。
 */
final class CosmicCleaveGeometry {
    private static final int SEGMENTS = 32;
    private static final int RING_SIZE = 4;
    private final float[] ringA = new float[RING_SIZE * 3];
    private final float[] ringB = new float[RING_SIZE * 3];
    private final Vector4f head = new Vector4f(), tail = new Vector4f();
    private final Profile profile = new Profile();
    private final float[] hash = new float[3];

    boolean emitSurface(BufferBuilder mesh, CosmicCleaveRenderer.Rift rift) {
        CosmicCleaveParticle p = rift.particle();
        float age = phaseAge(rift.seconds(), p.lifetimeSeconds());
        float opening = opening(age);
        float baseOpacity = smooth(0.0F, 0.04F, age) * (1.0F - smooth(2.26F, 2.38F, age));
        if (opening <= 0.002F || baseOpacity <= 0.002F)
            return false;
        // 0..0.14s 极速笔直刀锋劈开空间
        float cut = Mth.lerp(smooth(0.0F, 0.14F, age), -1.0F, 1.0F);
        if (cut <= -0.999F)
            return false;

        profile.set(p);
        Vec3 vertical = p.normal.cross(p.axis);

        // 初斩 0..0.16s 迸发刺目冷白锋芒，随后于 0.22s 前平稳回落至冷冽常态
        float sliceFlash = 1.0F - smooth(0.04F, 0.22F, age);
        int baseColor = p.options.edgeColor;
        float baseR = ((baseColor >> 16) & 255) / 255.0F;
        float baseG = ((baseColor >> 8) & 255) / 255.0F;
        float baseB = (baseColor & 255) / 255.0F;
        float basePeak = Math.max(baseR, Math.max(baseG, baseB));
        if (basePeak > 0.01F) {
            baseR /= basePeak;
            baseG /= basePeak;
            baseB /= basePeak;
        } else {
            baseR = 0.62F;
            baseG = 0.36F;
            baseB = 1.0F;
        }

        float[] previous = ringA, next = ringB;
        float prevHot = ringHotFactor(-1.0F, cut, sliceFlash);
        float prevOp = baseOpacity * tipOpacity(-1.0F);
        writeRing(previous, rift, vertical, -1.0F, opening);
        float last = -1.0F;
        for (int i = 1; i <= SEGMENTS; i++) {
            float u = Math.min(-1.0F + 2.0F * i / SEGMENTS, cut);
            if (u <= last + 1.0E-4F)
                continue;
            float nextHot = ringHotFactor(u, cut, sliceFlash);
            float nextOp = baseOpacity * tipOpacity(u);
            writeRing(next, rift, vertical, u, opening);
            // 顶点保留未预乘满精度 RGB 与独立 Alpha；由 coverage.fsh 统一输出 vec4(rgb * a, a)
            int pa = Math.round(255 * prevOp), na = Math.round(255 * nextOp);
            int pr = encodeCol(baseR, prevHot), pg = encodeCol(baseG, prevHot), pb = encodeCol(baseB, prevHot);
            int nr = encodeCol(baseR, nextHot), ng = encodeCol(baseG, nextHot), nb = encodeCol(baseB, nextHot);
            for (int k = 0; k < RING_SIZE; k++) {
                int edge = (k + 1) % RING_SIZE;
                vertex(mesh, previous, k, pr, pg, pb, pa);
                vertex(mesh, previous, edge, pr, pg, pb, pa);
                vertex(mesh, next, edge, nr, ng, nb, na);
                vertex(mesh, next, k, nr, ng, nb, na);
            }
            if (u >= cut) {
                if (cut < 0.999F) {
                    vertex(mesh, next, 0, nr, ng, nb, na);
                    vertex(mesh, next, 1, nr, ng, nb, na);
                    vertex(mesh, next, 2, nr, ng, nb, na);
                    vertex(mesh, next, 3, nr, ng, nb, na);
                }
                break;
            }
            last = u;
            prevHot = nextHot;
            prevOp = nextOp;
            float[] swap = previous;
            previous = next;
            next = swap;
        }
        return true;
    }

    /** 针芒最末端 6% 顺滑收束，保持锐角针尖清晰同时避免亚像素三角形闪烁噪点。 */
    private static float tipOpacity(float u) {
        return 1.0F - smooth(0.94F, 1.0F, Math.abs(u));
    }

    /** 中段棱边常态冷冽幽暗，高能热点紧密汇聚于两端锐角针尖（|u|>0.72）、划开前沿与初斩 0.16s 瞬闪。 */
    private static float ringHotFactor(float u, float cut, float sliceFlash) {
        float tip = smooth(0.72F, 0.97F, Math.abs(u));
        float cutHead = cut < 0.99F ? smooth(cut - 0.28F, cut, u) : 0.0F;
        return Mth.clamp(Math.max(Math.max(tip, cutHead), sliceFlash), 0.0F, 1.0F);
    }

    private static int encodeCol(float normalizedChannel, float hot) {
        // 未预乘编码：hot=0 -> 通道峰值 ~0.38（中段暗紫冷冽断面）；hot=1 -> 通道逼近 0.98（尖端/初斩冷白锐芒）
        float gain = Mth.lerp(hot, 0.38F, 0.98F);
        float c = Mth.lerp(hot * 0.48F, normalizedChannel, 1.0F) * gain;
        return Math.min(255, Math.max(0, Math.round(c * 255.0F)));
    }

    private void writeRing(float[] ring, CosmicCleaveRenderer.Rift rift, Vec3 vertical, float u, float opening) {
        CosmicCleaveParticle p = rift.particle();
        float halfH = profile.halfWidth(u) * opening;
        // 严格笔直中轴（零弯曲、零法向扭曲），体现一刀两断的次元直斩
        float depth = p.halfThickness * 0.32F * Math.max(0.0F, 1.0F - Math.abs(u)) * Math.max(opening, 0.04F);

        writePoint(ring, 0, rift, vertical, u * p.halfLength, halfH, 0.0F);
        writePoint(ring, 3, rift, vertical, u * p.halfLength, 0.0F, depth);
        writePoint(ring, 6, rift, vertical, u * p.halfLength, -halfH, 0.0F);
        writePoint(ring, 9, rift, vertical, u * p.halfLength, 0.0F, -depth);
    }

    private static void vertex(BufferBuilder mesh, float[] ring, int i, int r, int g, int b, int alpha) {
        int offset = i * 3;
        mesh.vertex(ring[offset], ring[offset + 1], ring[offset + 2])
                .color(r, g, b, alpha).endVertex();
    }

    void emitSparks(BufferBuilder mesh, CosmicCleaveRenderer.Rift rift, Matrix4f projection, int width, int height) {
        CosmicCleaveParticle p = rift.particle();
        float duration = p.lifetimeSeconds(), seconds = rift.seconds();
        float emissionEnd = duration - Math.min(duration * (0.55F / 2.9F), 1.0F);
        int last = Math.min(Mth.floor((double) seconds * 20), Mth.ceil((double) emissionEnd * 20) - 1);
        int first = Math.max(0, Mth.floor((seconds - 0.85) * 20) + 1);
        if (first > last)
            return;
        profile.set(p);
        Vec3 vertical = p.normal.cross(p.axis);
        float pixelScale = 0.5F * (float) Math.hypot(projection.m01(), Math.hypot(projection.m11(), projection.m21())) * height;
        for (int tick = first; tick <= last; tick++) {
            double birth = tick * 0.05;
            float elapsed = (float) (seconds - birth);
            hashSpark(tick, p.seed, hash);
            float life = 0.55F + hash[2] * 0.30F;
            if (elapsed <= 0 || elapsed >= life)
                continue;
            float u = Mth.lerp(hash[0], -0.88F, 0.88F);
            float side = (tick & 1) == 0 ? 1F : -1F;
            float open = opening(phaseAge((float) birth, duration));
            if (open <= 0.05F) continue;
            float y = side * profile.halfWidth(u) * open;
            float vx = (hash[1] - 0.5F) * 0.38F;
            float vy = side * (0.42F + hash[2] * 0.42F);
            float vz = (hash[1] > 0.5F ? 1F : -1F) * (0.48F + hash[0] * 0.65F);
            projectSpark(head, projection, rift, vertical, u * p.halfLength, y, 0.0F, vx, vy, vz, elapsed);
            if (!head.isFinite() || head.w <= 0 || head.z <= -head.w || head.z >= head.w)
                continue;
            projectSpark(tail, projection, rift, vertical, u * p.halfLength, y, 0.0F, vx, vy, vz, Math.max(0, elapsed - 0.08F));
            if (!tail.isFinite() || tail.w <= 0 || tail.z <= -tail.w || tail.z >= tail.w)
                tail.set(head);
            float radius = (0.015F + hash[2] * 0.020F) * pixelScale / head.w;
            float soft = Math.max(radius, 0.7F);
            float fade = smooth(0, 0.05F, elapsed) * (1 - smooth(life * 0.42F, life, elapsed));
            int alpha = Math.round(255 * fade * Math.min(1, radius / soft * (radius / soft)));
            if (alpha > 0)
                sparkQuad(mesh, width, height, soft, alpha);
        }
    }

    private void sparkQuad(BufferBuilder mesh, int width, int height, float soft, int alpha) {
        float hx = head.x / head.w, hy = head.y / head.w;
        float tx = tail.x / tail.w, ty = tail.y / tail.w;
        float dx = (tx - hx) * width * .5F, dy = (ty - hy) * height * .5F;
        float segment = (float) Math.hypot(dx, dy);
        float ux = segment > .001F ? dx / segment : 1, uy = segment > .001F ? dy / segment : 0;
        float pad = soft * 4.2F, x = 2 * pad / width, y = 2 * pad / height;
        float headZ = head.z / head.w, tailZ = tail.z / tail.w;
        float length = segment / soft;
        float mixT = hash[1];
        int r = Math.round(255 * Mth.lerp(mixT, 0.52F, 1.00F));
        int g = Math.round(255 * Mth.lerp(mixT, 0.14F, 0.42F));
        int b = Math.round(255 * Mth.lerp(mixT, 1.00F, 0.94F));
        mesh.vertex(hx - (ux - uy) * x, hy - (uy + ux) * y, headZ).color(r, g, b, alpha).uv(length, tailZ).endVertex();
        mesh.vertex(tx + (ux + uy) * x, ty + (uy - ux) * y, headZ).color(r, g, b, alpha).uv(length, tailZ).endVertex();
        mesh.vertex(tx + (ux - uy) * x, ty + (uy + ux) * y, headZ).color(r, g, b, alpha).uv(length, tailZ).endVertex();
        mesh.vertex(hx - (ux + uy) * x, hy - (uy - ux) * y, headZ).color(r, g, b, alpha).uv(length, tailZ).endVertex();
    }

    private static void projectSpark(Vector4f clip, Matrix4f projection, CosmicCleaveRenderer.Rift rift, Vec3 vertical,
            float x, float y, float z, float vx, float vy, float vz, float t) {
        Vec3 c = rift.center(), a = rift.particle().axis, n = rift.particle().normal;
        x += vx * t;
        y += vy * t;
        z += vz * t;
        projection.transform(clip.set((float) (c.x + a.x * x + vertical.x * y + n.x * z),
                (float) (c.y + a.y * x + vertical.y * y + n.y * z + .14F * t * t),
                (float) (c.z + a.z * x + vertical.z * y + n.z * z), 1));
    }

    private static void writePoint(float[] points, int i, CosmicCleaveRenderer.Rift rift, Vec3 vertical,
            float x, float y, float z) {
        Vec3 a = rift.particle().axis, n = rift.particle().normal, c = rift.center();
        points[i] = (float) (c.x + a.x * x + vertical.x * y + n.x * z);
        points[i + 1] = (float) (c.y + a.y * x + vertical.y * y + n.y * z);
        points[i + 2] = (float) (c.z + a.z * x + vertical.z * y + n.z * z);
    }

    private static float phaseAge(float seconds, float life) {
        float open = Math.min(life * (0.36F / 2.9F), 0.85F);
        float tail = Math.min(life * (0.50F / 2.9F), 0.90F);
        float close = Math.min(life * (0.75F / 2.9F), 0.90F);
        float closeEnd = life - tail, closeStart = closeEnd - close;
        if (seconds < open) return seconds / open * 0.36F;
        if (seconds < closeStart) return 0.36F + (seconds - open) / (closeStart - open) * 1.24F;
        if (seconds < closeEnd) return 1.60F + (seconds - closeStart) / close * 0.78F;
        return 2.38F + (seconds - closeEnd) / tail * 0.52F;
    }

    private static float opening(float age) {
        return smooth(0.02F, 0.24F, age) * (1.0F - smooth(1.62F, 2.34F, age));
    }

    private static float smooth(float a, float b, float x) {
        float t = Mth.clamp((x - a) / (b - a), 0F, 1F);
        return t * t * (3 - 2 * t);
    }

    private static float fract(float x) {
        return (float) (x - Math.floor(x));
    }

    private static void hashSpark(int tick, float seed, float[] out) {
        float x = fract(tick * 13.7F * .1031F), y = fract(seed * 3.1F * .1030F), z = fract(tick * 13.7F * .0973F);
        float d = x * (y + 33.33F) + y * (x + 33.33F) + z * (z + 33.33F);
        x += d;
        y += d;
        z += d;
        out[0] = fract((x + y) * z);
        out[1] = fract((x + z) * y);
        out[2] = fract((y + z) * x);
    }

    /** 笔直修长锐角棱形剖面：零弯曲，直边向两端极锐收尖成针芒，极克制的棱脊切面感。 */
    private final class Profile {
        private float width, apex;

        void set(CosmicCleaveParticle p) {
            float x = fract(p.seed * .137F);
            // 较旧版 0.1516 收窄约 40%，打造极具力量感的高长宽比笔直锐角棱形切口
            width = p.halfLength * 0.090F;
            // 棱峰微偏 [-0.12, +0.12]，打破千篇一律的死对称同时严守利落直线棱边
            apex = (x - 0.5F) * 0.24F;
        }

        float halfWidth(float u) {
            // 严格分段线性直边棱形 + 轻微内削锋刃幂次（1.18），直棱锐峰、针芒两端，彻底无胖腹与钝折角
            float t = u < apex
                    ? (u + 1.0F) / Math.max(apex + 1.0F, 0.001F)
                    : (1.0F - u) / Math.max(1.0F - apex, 0.001F);
            t = Mth.clamp(t, 0.0F, 1.0F);
            return width * (float) Math.pow(t, 1.18);
        }
    }
}
