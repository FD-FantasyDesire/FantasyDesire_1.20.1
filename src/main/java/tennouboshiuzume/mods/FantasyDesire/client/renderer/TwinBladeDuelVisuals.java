package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.network.TwinBladeMessages;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.twinblade.TwinBladeMirror;

/** 专用着色器绘制相向能流、交锋刃芒与能量爆发；每个实例立即提交，兼容光影延后重放。 */
final class TwinBladeDuelVisuals {
    private static final int CYAN = 0x49DFFF, VIOLET = 0xBD64FF, WHITE = 0xFFFFFF;
    private TwinBladeDuelVisuals() { }

    static void charge(PoseStack pose, MultiBufferSource.BufferSource buffer, Vec3 center, Vec3 owner,
            double tick, float charge, Quaternionf rotation, float opacity) {
        if (!FDShaderHandler.isTwinDuelShaderLoaded()) return;
        Basis basis = cameraBasis(rotation);
        float extent = 1.6F + 0.6F * charge;
        draw(pose, buffer, center, basis.right, basis.up, extent, extent, WHITE, opacity,
                0, tick, 0, charge, 1, 0, extent);
        Vec3 ghost = TwinBladeMirror.reflect(owner, center);
        beam(pose, buffer, owner, center, basis, CYAN, opacity, 1, tick, 0, charge);
        beam(pose, buffer, ghost, center, basis, VIOLET, opacity, 1, tick, 0, charge);
    }

    static void pulse(PoseStack pose, MultiBufferSource.BufferSource buffer, TwinBladeMessages.Pulse pulse,
            Vec3 camera, double age, Quaternionf rotation) {
        if (!FDShaderHandler.isTwinDuelShaderLoaded()) return;
        Vec3 center = pulse.center().subtract(camera), origin = pulse.origin().subtract(camera);
        Basis basis = cameraBasis(rotation);
        double tick = pulse.tick() + age;
        if (pulse.mode() == TwinBladeMessages.Pulse.CLASH) {
            Vec3 axis = center.subtract(origin).normalize();
            if (axis.lengthSqr() < 1.0E-6) axis = new Vec3(0, 0, 1);
            Vec3 across = perpendicular(axis), up = axis.cross(across).normalize();
            double roll = Math.toRadians(pulse.roll());
            Vec3 slash = across.scale(Math.cos(roll)).add(up.scale(Math.sin(roll)));
            float screenRoll = (float) Math.atan2(slash.dot(basis.up), slash.dot(basis.right));
            draw(pose, buffer, center, basis.right, basis.up, 2.6F, 2.6F, WHITE, 1,
                    2, tick, (float) age, pulse.strength(), 1, screenRoll, 2.6F);
            beam(pose, buffer, origin, center, basis, CYAN, 1, 4, tick, (float) age, pulse.strength());
            beam(pose, buffer, TwinBladeMirror.reflect(origin, center), center, basis,
                    VIOLET, 1, 4, tick, (float) age, pulse.strength());
        } else {
            float radius = pulse.radius();
            float extent = radius * 1.12F;
            float strength = pulse.strength() * (pulse.mode() == TwinBladeMessages.Pulse.FINALE ? 1.2F : 1);
            draw(pose, buffer, center, basis.right, basis.up, extent, extent, WHITE, 1,
                    3, tick, (float) age, 1, strength, 0, radius);
        }
    }

    private static void beam(PoseStack pose, MultiBufferSource.BufferSource buffer, Vec3 from, Vec3 to,
            Basis basis, int color, float opacity, int mode, double tick, float age, float charge) {
        Vec3 delta = to.subtract(from);
        double length = delta.length();
        if (length < 0.02 || length > 384) return;
        Vec3 axis = delta.scale(1 / length), middle = from.lerp(to, 0.5);
        Vec3 side = beamSide(axis, middle, basis);
        draw(pose, buffer, middle, axis, side, (float) length * 0.5F, 0.45F, color, opacity,
                mode, tick, age, charge, 1, 0, 1);
    }

    static Vec3 beamSide(Vec3 axis, Vec3 middle, Basis basis) {
        Vec3 side = axis.cross(middle.scale(-1)).normalize();
        // 沿轴观察时仍有有限承载面，不产生 NaN 或在画面上翻转的巨大宽条。
        if (side.lengthSqr() < 1.0E-6) side = axis.cross(basis.right).normalize();
        if (side.lengthSqr() < 1.0E-6) side = perpendicular(axis);
        return side;
    }

    private static void draw(PoseStack pose, MultiBufferSource.BufferSource buffer, Vec3 center,
            Vec3 right, Vec3 up, float width, float height, int color, float opacity,
            int mode, double tick, float age, float charge, float strength, float roll, float radius) {
        // getter 每次取得重载后的实例，不在 RenderType 或帧间缓存旧 ShaderInstance。
        ShaderInstance shader = FDShaderHandler.getTwinDuelShader();
        if (shader == null || !TwinBladeMirror.valid(center) || width <= 0 || height <= 0) return;
        shader.safeGetUniform("Mode").set(mode);
        shader.safeGetUniform("TimeSeconds").set((float) ((tick % 24000) / 20));
        shader.safeGetUniform("AgeTicks").set(age);
        shader.safeGetUniform("Charge").set(Mth.clamp(charge, 0, 1));
        shader.safeGetUniform("Strength").set(strength);
        shader.safeGetUniform("RollRadians").set(roll);
        shader.safeGetUniform("Radius").set(radius);
        shader.safeGetUniform("Extent").set(width, height);
        quadGeometry(pose.last().pose(), buffer.getBuffer(EnergyState.TYPE), center, right, up,
                width, height, color, opacity);
        // 兼容层在这里冻结本实例的 uniform 与完整四顶点，避免不同生命周期串值。
        buffer.endBatch(EnergyState.TYPE);
    }

    static Basis cameraBasis(Quaternionf rotation) {
        Vector3f right = new Vector3f(1, 0, 0).rotate(rotation);
        Vector3f up = new Vector3f(0, 1, 0).rotate(rotation);
        return new Basis(new Vec3(right.x, right.y, right.z), new Vec3(up.x, up.y, up.z));
    }

    private static Vec3 perpendicular(Vec3 axis) {
        return axis.cross(Math.abs(axis.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize();
    }

    /** UV [-1,1] 是程序化效果域；真实轮廓与渐隐均在片元着色器内计算。 */
    static void quadGeometry(Matrix4f matrix, VertexConsumer vertices, Vec3 center, Vec3 right, Vec3 up,
            float width, float height, int color, float alpha) {
        Vec3 x = right.scale(width), y = up.scale(height);
        vertex(vertices, matrix, center.subtract(x).subtract(y), -1, -1, color, alpha);
        vertex(vertices, matrix, center.add(x).subtract(y), 1, -1, color, alpha);
        vertex(vertices, matrix, center.add(x).add(y), 1, 1, color, alpha);
        vertex(vertices, matrix, center.subtract(x).add(y), -1, 1, color, alpha);
    }

    private static void vertex(VertexConsumer vertices, Matrix4f matrix, Vec3 p, float u, float v,
            int color, float alpha) {
        vertices.vertex(matrix, (float) p.x, (float) p.y, (float) p.z)
                .color((color >> 16) & 255, (color >> 8) & 255, color & 255,
                        (int) (255 * Mth.clamp(alpha, 0, 1))).uv(u, v).endVertex();
    }

    record Basis(Vec3 right, Vec3 up) { }

    private static final class EnergyState extends RenderStateShard {
        private static final TransparencyStateShard ENERGY_BLEND = new TransparencyStateShard("fd_twin_additive",
                () -> {
                    RenderSystem.enableBlend();
                    RenderSystem.blendFuncSeparate(com.mojang.blaze3d.platform.GlStateManager.SourceFactor.ONE,
                            com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE,
                            com.mojang.blaze3d.platform.GlStateManager.SourceFactor.ONE,
                            com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
                }, () -> { RenderSystem.disableBlend(); RenderSystem.defaultBlendFunc(); });
        private static final RenderType TYPE = RenderType.create("fd_twin_duel_energy",
                DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS, 4096, false, false,
                RenderType.CompositeState.builder().setShaderState(new ShaderStateShard(FDShaderHandler::getTwinDuelShader))
                        .setTransparencyState(ENERGY_BLEND).setCullState(NO_CULL)
                        .setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_WRITE).createCompositeState(false));
        private EnergyState() { super("fd_twin_duel_energy", () -> { }, () -> { }); }
    }
}
