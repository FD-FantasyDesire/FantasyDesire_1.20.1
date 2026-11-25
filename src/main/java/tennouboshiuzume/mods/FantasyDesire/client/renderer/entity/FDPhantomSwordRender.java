package tennouboshiuzume.mods.FantasyDesire.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import mods.flammpfeil.slashblade.client.renderer.model.BladeModelManager;
import mods.flammpfeil.slashblade.client.renderer.model.obj.WavefrontObject;
import mods.flammpfeil.slashblade.client.renderer.util.BladeRenderState;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDPhantomSword;

import java.util.List;

@OnlyIn(Dist.CLIENT)
public class FDPhantomSwordRender<T extends EntityFDPhantomSword> extends EntityRenderer<T> {

    @Override
    public ResourceLocation getTextureLocation(T entity) {
        return entity.getTextureLoc();
    }

    public FDPhantomSwordRender(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(T entity, float entityYaw, float partialTicks, PoseStack matrixStack, MultiBufferSource bufferIn,
            int packedLightIn) {

        if ((entity.getFired() || entity.getForceTail()) && entity.getHasTail()) {
            matrixStack.pushPose();
            renderTrail(entity, partialTicks, matrixStack, bufferIn, packedLightIn);
            matrixStack.popPose();
        }

        matrixStack.pushPose();
        // 剑头和尾迹从同一服务端路径采样，不能一边预测一边回连权威路径。
        List<Vec3> flightTrail = entity.getTrailPositions(partialTicks);
        if (entity.getHasTail() && entity.getFired() && !flightTrail.isEmpty()) {
            Vec3 head = flightTrail.get(0);
            matrixStack.translate(head.x - Mth.lerp(partialTicks, entity.xo, entity.getX()),
                    head.y - Mth.lerp(partialTicks, entity.yo, entity.getY()),
                    head.z - Mth.lerp(partialTicks, entity.zo, entity.getZ()));
        }
        Entity shooter = entity.getShooter();
        if (shooter != null && entity.getStandbyMode() == EntityFDPhantomSword.StandbyMode.PLAYER
                && !entity.getFired()) {
            double sX = Mth.lerp(partialTicks, shooter.xo, shooter.getX());
            double sY = Mth.lerp(partialTicks, shooter.yo, shooter.getY());
            double sZ = Mth.lerp(partialTicks, shooter.zo, shooter.getZ());

            float sYaw = Mth.rotLerp(partialTicks, shooter.yRotO, shooter.getYRot());
            float sPitch = Mth.rotLerp(partialTicks, shooter.xRotO, shooter.getXRot());

            Vec3 offset = entity.getOffset()
                    .xRot((float) Math.toRadians(-sPitch))
                    .yRot((float) Math.toRadians(-sYaw));
            Vec3 pos = new Vec3(sX, sY, sZ).add(entity.getCenterOffset()).add(offset);

            double eX = Mth.lerp(partialTicks, entity.xo, entity.getX());
            double eY = Mth.lerp(partialTicks, entity.yo, entity.getY());
            double eZ = Mth.lerp(partialTicks, entity.zo, entity.getZ());

            matrixStack.translate(pos.x - eX, pos.y - eY, pos.z - eZ);
        }

        try {
            Entity hits = entity.getHitEntity();
            boolean hasHitEntity = hits != null;

            // 插入后仍使用剑自身的命中朝向，目标移动或转身只影响位置。
            matrixStack.mulPose(
                    Axis.YP.rotationDegrees(Mth.rotLerp(partialTicks, entity.yRotO, entity.getYRot()) - 90.0F));

            matrixStack.mulPose(Axis.ZP.rotationDegrees(Mth.rotLerp(partialTicks, entity.xRotO, entity.getXRot())));

            matrixStack.mulPose(Axis.XP.rotationDegrees(entity.getRoll()));

            float scale = 0.0075f * entity.getScale();
            matrixStack.scale(scale, scale, scale);
            matrixStack.mulPose(Axis.YP.rotationDegrees(90.0F));

            if (hasHitEntity) {
                matrixStack.translate(0, 0, -100);
            }

            // matrixStack.blendEquation(GL14.GL_FUNC_REVERSE_SUBTRACT);
            WavefrontObject model = BladeModelManager.getInstance().getModel(entity.getModelLoc());
            BladeRenderState.setCol(entity.getColor(), false);
            BladeRenderState.renderOverridedLuminous(ItemStack.EMPTY, model, getModelGroup(), getTextureLocation(entity),
                    matrixStack, bufferIn, packedLightIn);
        } finally {
            matrixStack.popPose();
        }

    }

    protected String getModelGroup() {
        return "ss";
    }

    private void renderTrail(T entity, float partialTicks, PoseStack matrixStack, MultiBufferSource bufferIn,
            int packedLightIn) {
        List<Vec3> trail = entity.getTrailPositions(partialTicks);
        if (trail == null || trail.size() < 2)
            return;
        ResourceLocation tex = getTextureLocation(entity);
        VertexConsumer builder = bufferIn.getBuffer(RenderType.entityTranslucent(tex));
        VertexConsumer coreBuilder = bufferIn.getBuffer(RenderType.eyes(tex));

        Vec3 camPos = this.entityRenderDispatcher.camera.getPosition();
        double lerpX = Mth.lerp(partialTicks, entity.xo, entity.getX());
        double lerpY = Mth.lerp(partialTicks, entity.yo, entity.getY());
        double lerpZ = Mth.lerp(partialTicks, entity.zo, entity.getZ());
        Vec3 entityPos = new Vec3(lerpX, lerpY, lerpZ);

        List<Vec3> points = trail;
        if (points.size() < 2) return;

        int count = points.size();
        float baseSize = 0.2f * entity.getScale(); // 基础宽度（full width）
        // 路径就是实际枪口、子步和碰撞点，不能再沿切向偏移导致命中处脱离怪物。
        double offsetDist = 0;

        int hexColor = entity.getColor();
        int colorR = (hexColor >> 16) & 0xFF;
        int colorG = (hexColor >> 8) & 0xFF;
        int colorB = hexColor & 0xFF;

        final float sharpenStart = 0.75f; // 尾端从 75% 开始尖化

        // 预计算每个点的平滑切向（tangent），使用前后点平均
        Vec3[] tangents = new Vec3[count];
        for (int i = 0; i < count; i++) {
            Vec3 prev = points.get(Math.max(0, i - 1));
            Vec3 next = points.get(Math.min(count - 1, i + 1));
            Vec3 t = next.subtract(prev);
            double tlen = t.length();
            if (tlen <= 1e-6) {
                // fallback to forward direction
                if (i < count - 1)
                    t = points.get(i + 1).subtract(points.get(i));
                else
                    t = points.get(i).subtract(points.get(i - 1));
            }
            tangents[i] = t.normalize();
        }

        // 每个节点只计算一条侧向，邻段共享端点；保持符号连续，避免近视线方向时翻面。
        Vec3[] rights = new Vec3[count];
        Quaternionf camOrient = this.entityRenderDispatcher.cameraOrientation();
        org.joml.Vector3f cameraRight = new org.joml.Vector3f(1f, 0f, 0f);
        camOrient.transform(cameraRight);
        for (int i = 0; i < count; i++) {
            Vec3 right = camPos.subtract(points.get(i)).cross(tangents[i]);
            if (right.lengthSqr() < 1e-10) {
                Vec3 fallback = i > 0 ? rights[i - 1] : new Vec3(cameraRight.x(), cameraRight.y(), cameraRight.z());
                right = fallback.subtract(tangents[i].scale(fallback.dot(tangents[i])));
                if (right.lengthSqr() < 1e-10) {
                    Vec3 axis = Math.abs(tangents[i].y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
                    right = axis.cross(tangents[i]);
                }
            }
            right = right.normalize();
            if (i > 0 && right.dot(rights[i - 1]) < 0) right = right.scale(-1);
            rights[i] = right;
        }

        // 绘制每段：外层 + 内层高亮
        for (int i = 0; i < count - 1; i++) {
            Vec3 p0 = points.get(i);
            Vec3 p1 = points.get(i + 1);

            p0 = p0.add(tangents[i].scale(offsetDist));
            p1 = p1.add(tangents[i + 1].scale(offsetDist));

            Vec3 r0 = p0.subtract(entityPos);
            Vec3 r1 = p1.subtract(entityPos);

            // t along trail (0 newest -> 1 oldest)
            float t0 = (float) i / (float) Math.max(1, count - 1);
            float t1 = (float) (i + 1) / (float) Math.max(1, count - 1);

            // widths
            float outerHalf0 = baseSize * (1.0f - t0 * 0.7f) * 0.5f;
            float outerHalf1 = baseSize * (1.0f - t1 * 0.7f) * 0.5f;
            float innerHalf0 = outerHalf0 * 0.4f; // highlight is narrower
            float innerHalf1 = outerHalf1 * 0.4f;

            // sharpening at tail
            if (t1 >= sharpenStart) {
                float s = (t1 - sharpenStart) / (1f - sharpenStart);
                s = Mth.clamp(s, 0f, 1f);
                outerHalf1 *= (1f - s);
                innerHalf1 *= (1f - s);
            }
            if (t0 >= sharpenStart) {
                float s = (t0 - sharpenStart) / (1f - sharpenStart);
                s = Mth.clamp(s, 0f, 1f);
                outerHalf0 *= (1f - s);
                innerHalf0 *= (1f - s);
            }

            // compute vertex positions
            Vec3 o0a = r0.add(rights[i].scale(outerHalf0));
            Vec3 o0b = r0.subtract(rights[i].scale(outerHalf0));
            Vec3 o1a = r1.add(rights[i + 1].scale(outerHalf1));
            Vec3 o1b = r1.subtract(rights[i + 1].scale(outerHalf1));

            Vec3 c0a = r0.add(rights[i].scale(innerHalf0));
            Vec3 c0b = r0.subtract(rights[i].scale(innerHalf0));
            Vec3 c1a = r1.add(rights[i + 1].scale(innerHalf1));
            Vec3 c1b = r1.subtract(rights[i + 1].scale(innerHalf1));

            Matrix4f mat = matrixStack.last().pose();
            Matrix3f normal = matrixStack.last().normal();

            // colors: outer fades toward white and alpha drops; inner is brighter (closer
            // to white) and more opaque
            float lerpOuter0 = t0 * 0.35f;
            float lerpOuter1 = t1 * 0.35f;
            float or0 = (colorR / 255f) * (1f - lerpOuter0) + lerpOuter0;
            float og0 = (colorG / 255f) * (1f - lerpOuter0) + lerpOuter0;
            float ob0 = (colorB / 255f) * (1f - lerpOuter0) + lerpOuter0;
            float or1 = (colorR / 255f) * (1f - lerpOuter1) + lerpOuter1;
            float og1 = (colorG / 255f) * (1f - lerpOuter1) + lerpOuter1;
            float ob1 = (colorB / 255f) * (1f - lerpOuter1) + lerpOuter1;
            float oAlpha0 = (1f - t0) * 0.85f;
            float oAlpha1 = (1f - t1) * 0.65f;
            oAlpha0 *= 1f;
            oAlpha1 *= 1f;

            float lerpInner0 = t0 * 0.15f; // inner less desaturated
            float lerpInner1 = t1 * 0.15f;
            float ir0 = (colorR / 255f) * (1f - lerpInner0) + lerpInner0;
            float ig0 = (colorG / 255f) * (1f - lerpInner0) + lerpInner0;
            float ib0 = (colorB / 255f) * (1f - lerpInner0) + lerpInner0;
            float ir1 = (colorR / 255f) * (1f - lerpInner1) + lerpInner1;
            float ig1 = (colorG / 255f) * (1f - lerpInner1) + lerpInner1;
            float ib1 = (colorB / 255f) * (1f - lerpInner1) + lerpInner1;
            float iAlpha0 = (1f - t0) * 0.95f;
            float iAlpha1 = (1f - t1) * 0.75f;
            // Boost inner color to make it glow (then clamp to [0,1])
            final float glowBoost = 1.4f;
            ir0 = Mth.clamp(ir0 * glowBoost, 0f, 1f);
            ig0 = Mth.clamp(ig0 * glowBoost, 0f, 1f);
            ib0 = Mth.clamp(ib0 * glowBoost, 0f, 1f);
            ir1 = Mth.clamp(ir1 * glowBoost, 0f, 1f);
            ig1 = Mth.clamp(ig1 * glowBoost, 0f, 1f);
            ib1 = Mth.clamp(ib1 * glowBoost, 0f, 1f);
            // Optionally increase alpha a bit for inner core
            iAlpha0 = Mth.clamp(iAlpha0 * 1.1f, 0f, 1f);
            iAlpha1 = Mth.clamp(iAlpha1 * 1.1f, 0f, 1f);

            // draw outer quad (two triangles) v0a v0b v1b v1a
            builder.vertex(mat, (float) o0a.x, (float) o0a.y, (float) o0a.z)
                    .color((int) (or0 * 255), (int) (og0 * 255), (int) (ob0 * 255), (int) (oAlpha0 * 255))
                    .uv(0f, 0f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn).normal(normal, 0f, 0f, 1f)
                    .endVertex();
            builder.vertex(mat, (float) o0b.x, (float) o0b.y, (float) o0b.z)
                    .color((int) (or0 * 255), (int) (og0 * 255), (int) (ob0 * 255), (int) (oAlpha0 * 255))
                    .uv(0f, 1f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn).normal(normal, 0f, 0f, 1f)
                    .endVertex();
            builder.vertex(mat, (float) o1b.x, (float) o1b.y, (float) o1b.z)
                    .color((int) (or1 * 255), (int) (og1 * 255), (int) (ob1 * 255), (int) (oAlpha1 * 255))
                    .uv(1f, 1f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn).normal(normal, 0f, 0f, 1f)
                    .endVertex();
            builder.vertex(mat, (float) o1a.x, (float) o1a.y, (float) o1a.z)
                    .color((int) (or1 * 255), (int) (og1 * 255), (int) (ob1 * 255), (int) (oAlpha1 * 255))
                    .uv(1f, 0f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn).normal(normal, 0f, 0f, 1f)
                    .endVertex();

            // draw inner highlight quad (narrower)
            coreBuilder.vertex(mat, (float) c0a.x, (float) c0a.y, (float) c0a.z)
                    .color((int) (ir0 * 255), (int) (ig0 * 255), (int) (ib0 * 255), (int) (iAlpha0 * 255))
                    .uv(0f, 0f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn).normal(normal, 0f, 0f, 1f)
                    .endVertex();
            coreBuilder.vertex(mat, (float) c0b.x, (float) c0b.y, (float) c0b.z)
                    .color((int) (ir0 * 255), (int) (ig0 * 255), (int) (ib0 * 255), (int) (iAlpha0 * 255))
                    .uv(0f, 1f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn).normal(normal, 0f, 0f, 1f)
                    .endVertex();
            coreBuilder.vertex(mat, (float) c1b.x, (float) c1b.y, (float) c1b.z)
                    .color((int) (ir1 * 255), (int) (ig1 * 255), (int) (ib1 * 255), (int) (iAlpha1 * 255))
                    .uv(1f, 1f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn).normal(normal, 0f, 0f, 1f)
                    .endVertex();
            coreBuilder.vertex(mat, (float) c1a.x, (float) c1a.y, (float) c1a.z)
                    .color((int) (ir1 * 255), (int) (ig1 * 255), (int) (ib1 * 255), (int) (iAlpha1 * 255))
                    .uv(1f, 0f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn).normal(normal, 0f, 0f, 1f)
                    .endVertex();
        }
    }

}
