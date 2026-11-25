package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import tennouboshiuzume.mods.FantasyDesire.client.particle.CosmicCleaveParticle;

import java.util.Arrays;

/** 批量生成裂口楔体和星屑片；每个实例只求一次生命周期和折线形状。 */
final class CosmicCleaveGeometry {
    private static final int RING_SIZE = 8;
    private final float[] knots = new float[25];
    private final float[] upper = new float[9], lower = new float[9];
    private final float[] ringA = new float[RING_SIZE * 3], ringB = new float[RING_SIZE * 3];
    private final Vector4f head = new Vector4f(), tail = new Vector4f();
    private final Profile profile = new Profile();
    private final float[] hash = new float[3];

    boolean emitSurface(BufferBuilder mesh, CosmicCleaveRenderer.Rift rift) {
        CosmicCleaveParticle p = rift.particle();
        float age = phaseAge(rift.seconds(), p.lifetimeSeconds());
        float opening = opening(age);
        int alpha = Math.round(255 * (1 - smooth(2.02F, 2.35F, age)) * smooth(0, 0.07F, age));
        if (opening <= 0 || alpha == 0)
            return false;
        float cut = Mth.lerp(smooth(0, 0.21F, age), -1F, 1F);
        if (cut <= -1)
            return false;

        profile.set(p);
        // 在所有齿、凹口、弯折的拐点上取截面，并截在生长前沿。
        knots[0] = -1;
        knots[1] = 0;
        knots[2] = 1;
        knots[3] = -profile.bendA;
        knots[4] = profile.bendB;
        knots[5] = -profile.warpA;
        knots[6] = profile.warpB;
        for (int i = 0; i < 9; i++) {
            knots[7 + i] = upper[i];
            knots[16 + i] = lower[i];
        }
        Arrays.sort(knots);
        float[] previous = ringA, next = ringB;
        Vec3 vertical = p.normal.cross(p.axis);
        writeRing(previous, rift, vertical, -1, opening);
        int color = p.options.edgeColor;
        float last = -1;
        for (int i = 1; i < knots.length; i++) {
            float u = Math.min(knots[i], cut);
            if (u <= last)
                continue;
            writeRing(next, rift, vertical, u, opening);
            for (int k = 0; k < RING_SIZE; k++) {
                int edge = (k + 1) % RING_SIZE;
                vertex(mesh, previous, k, color, alpha);
                vertex(mesh, previous, edge, color, alpha);
                vertex(mesh, next, edge, color, alpha);
                vertex(mesh, next, k, color, alpha);
            }
            if (u >= cut) {
                if (cut < 1) {
                    for (int k = 1; k < RING_SIZE - 1; k++) {
                        // 退化四边形复用同一 QUADS 批次，封闭展开前沿。
                        vertex(mesh, next, 0, color, alpha);
                        vertex(mesh, next, k, color, alpha);
                        vertex(mesh, next, k + 1, color, alpha);
                        vertex(mesh, next, k + 1, color, alpha);
                    }
                }
                break;
            }
            last = u;
            float[] swap = previous;
            previous = next;
            next = swap;
        }
        return true;
    }

    private void writeRing(float[] ring, CosmicCleaveRenderer.Rift rift, Vec3 vertical, float u, float opening) {
        CosmicCleaveParticle p = rift.particle();
        float upper = profile.width(u, true) * opening, lower = profile.width(u, false) * opening;
        float middle = profile.bend(u) * opening + (upper - lower) * 0.5F;
        float width = (upper + lower) * 0.5F;
        float depth = p.halfThickness * Math.max(0, 1 - Math.abs(u)) * Math.max(opening, 0.055F);
        float topZ = Math.min(depth, (width + depth * .5F) / .8F);
        float topY = Math.max(0, width + depth * .5F - topZ * .8F);
        float sideZ = depth * .625F;
        for (int i = 0; i < RING_SIZE; i++) {
            float dy = switch (i) {
                case 0, 5 -> topY;
                case 1, 4 -> -topY;
                case 2, 3 -> -width;
                default -> width;
            };
            float dz = switch (i) {
                case 0, 1 -> topZ;
                case 2, 7 -> sideZ;
                case 3, 6 -> -sideZ;
                default -> -topZ;
            };
            float y = middle + dy;
            writePoint(ring, i * 3, rift, vertical, u * p.halfLength, y,
                    profile.warp(u) * opening + y * u * 0.17F + dz);
        }
    }

    private static void vertex(BufferBuilder mesh, float[] ring, int i, int color, int alpha) {
        int offset = i * 3;
        mesh.vertex(ring[offset], ring[offset + 1], ring[offset + 2])
                .color((color >> 16) & 255, (color >> 8) & 255, color & 255, alpha).endVertex();
    }

    void emitSparks(BufferBuilder mesh, CosmicCleaveRenderer.Rift rift, Matrix4f projection, int width, int height) {
        CosmicCleaveParticle p = rift.particle();
        float duration = p.lifetimeSeconds(), seconds = rift.seconds();
        float emissionEnd = duration - Math.min(duration * (0.55F / 2.9F), 1F);
        int last = Math.min(Mth.floor((double) seconds * 20), Mth.ceil((double) emissionEnd * 20) - 1);
        int first = Math.max(0, Mth.floor((seconds - 1.0) * 20) + 1);
        if (first > last)
            return;
        profile.set(p);
        Vec3 vertical = p.normal.cross(p.axis);
        float pixelScale = 0.5F * (float) Math.hypot(projection.m01(), Math.hypot(projection.m11(), projection.m21())) * height;
        for (int tick = first; tick <= last; tick++) {
            double birth = tick * 0.05;
            float elapsed = (float) (seconds - birth);
            hashSpark(tick, p.seed, hash);
            float life = 0.68F + hash[2] * 0.32F;
            if (elapsed <= 0 || elapsed >= life)
                continue;
            float u = Mth.lerp(hash[0], -0.82F, 0.82F);
            float side = (tick & 1) == 0 ? 1F : -1F;
            float open = opening(phaseAge((float) birth, duration));
            float y = (profile.bend(u) + side * profile.width(u, side > 0)) * open;
            float z = profile.warp(u) * open + y * u * 0.17F;
            float vx = (hash[1] - 0.5F) * 0.35F;
            float vy = side * (0.45F + hash[2] * 0.45F);
            float vz = (hash[1] > 0.5F ? 1F : -1F) * (0.55F + hash[0] * 0.75F);
            projectSpark(head, projection, rift, vertical, u * p.halfLength, y, z, vx, vy, vz, elapsed);
            if (!head.isFinite() || head.w <= 0 || head.z <= -head.w || head.z >= head.w)
                continue;
            projectSpark(tail, projection, rift, vertical, u * p.halfLength, y, z, vx, vy, vz, Math.max(0, elapsed - 0.09F));
            if (!tail.isFinite() || tail.w <= 0 || tail.z <= -tail.w || tail.z >= tail.w)
                tail.set(head);
            float radius = (0.018F + hash[2] * 0.023F) * pixelScale / head.w;
            float soft = Math.max(radius, 0.7F);
            float fade = smooth(0, 0.06F, elapsed) * (1 - smooth(life * 0.4F, life, elapsed));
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
        float pad = soft * 4.5F, x = 2 * pad / width, y = 2 * pad / height;
        float headZ = head.z / head.w, tailZ = tail.z / tail.w;
        // 将整段放在一张小定向片上；UV 用半径单位，片元着色器只计算这一颗星屑。
        float length = segment / soft;
        int r = Math.round(255 * Mth.lerp(hash[1], 0.34F, 0.80F));
        int g = Math.round(255 * Mth.lerp(hash[1], 0.72F, 0.45F));
        mesh.vertex(hx - (ux - uy) * x, hy - (uy + ux) * y, headZ).color(r, g, 255, alpha).uv(length, tailZ).endVertex();
        mesh.vertex(tx + (ux + uy) * x, ty + (uy - ux) * y, headZ).color(r, g, 255, alpha).uv(length, tailZ).endVertex();
        mesh.vertex(tx + (ux - uy) * x, ty + (uy + ux) * y, headZ).color(r, g, 255, alpha).uv(length, tailZ).endVertex();
        mesh.vertex(hx - (ux + uy) * x, hy - (uy - ux) * y, headZ).color(r, g, 255, alpha).uv(length, tailZ).endVertex();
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
        float open = Math.min(life * (0.40F / 2.9F), 1F);
        float tail = Math.min(life * (0.55F / 2.9F), 1F);
        float close = Math.min(life * (0.80F / 2.9F), 1F);
        float closeEnd = life - tail, closeStart = closeEnd - close;
        if (seconds < open) return seconds / open * 0.40F;
        if (seconds < closeStart) return 0.40F + (seconds - open) / (closeStart - open) * 1.15F;
        if (seconds < closeEnd) return 1.55F + (seconds - closeStart) / close * 0.80F;
        return 2.35F + (seconds - closeEnd) / tail * 0.55F;
    }

    private static float opening(float age) {
        return smooth(0.05F, 0.40F, age) * (1 - smooth(1.55F, 2.30F, age));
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

    private final class Profile {
        private float width, bendA, bendB, warpA, warpB, bendScale, warpScale;
        private float upper1, upper2, lower1, lower2;

        void set(CosmicCleaveParticle p) {
            float x = fract(p.seed * .137F), y = fract(p.seed * .071F);
            float z = fract(p.seed * .113F), w = fract(p.seed * .193F);
            float shift = (x - .5F) * .16F;
            width = p.halfWidth;
            bendA = Mth.lerp(y, .18F, .34F);
            bendB = Mth.lerp(w, .23F, .39F);
            warpA = Mth.lerp(z, .30F, .44F);
            warpB = Mth.lerp(x, .10F, .23F);
            bendScale = Mth.lerp(x, .09F, .15F) * (z < .5F ? -1 : 1) * p.halfLength / 3.1F;
            warpScale = Mth.lerp(w, .12F, .18F) * (y < .5F ? -1 : 1) * p.halfLength / 3.1F;
            tooth(upper, 0, .16F + shift, .095F);
            tooth(upper, 3, -.43F + shift, .13F);
            tooth(upper, 6, -.12F - shift, .09F);
            tooth(lower, 0, -.28F - shift, .10F);
            tooth(lower, 3, .53F - shift, .075F);
            tooth(lower, 6, .32F + shift, .07F);
            upper1 = Mth.lerp(y, .40F, .58F);
            upper2 = Mth.lerp(z, .25F, .38F);
            lower1 = Mth.lerp(w, .37F, .54F);
            lower2 = Mth.lerp(x, .22F, .34F);
        }

        float width(float u, boolean top) {
            float taper = Math.max(1 - Math.abs(u), 0);
            return width * Math.max(0, top
                    ? taper * .70F + shard(u, upper, 0, .095F) * upper1 + shard(u, upper, 3, .13F) * upper2
                            - shard(u, upper, 6, .09F) * .22F
                    : taper * .58F + shard(u, lower, 0, .10F) * lower1 + shard(u, lower, 3, .075F) * lower2
                            - shard(u, lower, 6, .07F) * .18F);
        }

        float bend(float u) { return (Math.abs(u + bendA) - Math.abs(u - bendB)) * bendScale; }
        float warp(float u) { return (Math.abs(u + warpA) - Math.abs(u - warpB)) * warpScale; }

        private static void tooth(float[] knots, int i, float center, float halfSpan) {
            knots[i] = center - halfSpan;
            knots[i + 1] = center;
            knots[i + 2] = center + halfSpan;
        }

        private static float shard(float u, float[] knots, int i, float halfSpan) {
            return Math.max(1 - Math.abs(u - knots[i + 1]) / halfSpan, 0);
        }
    }
}
