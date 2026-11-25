package tennouboshiuzume.mods.FantasyDesire.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import mods.flammpfeil.slashblade.client.renderer.model.BladeModelManager;
import mods.flammpfeil.slashblade.client.renderer.util.BladeRenderState;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.SmartPistolExoRenderer;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityPhantomGun;

/**
 * 幻影枪实体渲染器：新外骨骼双桶着色器就绪时交由 {@link SmartPistolExoRenderer} 统一同帧绘制，
 * 避免实体与外骨骼支架之间的深度乱序或插值错位；着色器加载失败时自动回退原有模型渲染。
 */
public final class PhantomGunRenderer extends EntityRenderer<EntityPhantomGun> {
    private static final ResourceLocation MODEL = new ResourceLocation("fantasydesire", "models/smartpistol.obj");
    private static final ResourceLocation TEXTURE = new ResourceLocation("fantasydesire", "models/smartpistol_phantom.png");
    public PhantomGunRenderer(EntityRendererProvider.Context context) { super(context); }
    @Override public ResourceLocation getTextureLocation(EntityPhantomGun gun) { return TEXTURE; }
    @Override public void render(EntityPhantomGun gun, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        if (SmartPistolExoRenderer.isTakingOver()) {
            return;
        }
        pose.pushPose();
        try {
            var owner = gun.owner();
            if (owner != null) {
                Vec3 anchor = EntityPhantomGun.anchor(owner, gun.slot());
                Vec3 ownerNow = owner.position();
                Vec3 ownerRender = new Vec3(Mth.lerp(partial, owner.xo, owner.getX()),
                        Mth.lerp(partial, owner.yo, owner.getY()), Mth.lerp(partial, owner.zo, owner.getZ()));
                Vec3 gunRender = new Vec3(Mth.lerp(partial, gun.xo, gun.getX()),
                        Mth.lerp(partial, gun.yo, gun.getY()), Mth.lerp(partial, gun.zo, gun.getZ()));
                Vec3 correction = anchor.add(ownerRender.subtract(ownerNow)).subtract(gunRender);
                pose.translate(correction.x, correction.y, correction.z);
            }
            pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partial, gun.yRotO, gun.getYRot())));
            pose.mulPose(Axis.XP.rotationDegrees(Mth.rotLerp(partial, gun.xRotO, gun.getXRot())));
            pose.mulPose(Axis.YP.rotationDegrees(90));
            pose.scale(0.006f, 0.006f, 0.006f);
            var model = BladeModelManager.getInstance().getModel(MODEL);
            float strength = gun.ammo() == 0 ? 0.22f : gun.level().getGameTime() < gun.overclockUntil()
                    ? 0.85f + 0.15f * (float) Math.sin((gun.tickCount + partial) * 1.5) : 0.65f;
            int c = gun.color();
            int color = ((int) (((c >> 16) & 255) * strength) << 16)
                    | ((int) (((c >> 8) & 255) * strength) << 8) | (int) ((c & 255) * strength);
            BladeRenderState.setCol(color, false);
            BladeRenderState.renderOverridedColorWrite(ItemStack.EMPTY, model, "blade", TEXTURE, pose, buffers, 15728880);
            BladeRenderState.setCol(color, false);
            BladeRenderState.renderOverridedLuminous(ItemStack.EMPTY, model, "effect", TEXTURE, pose, buffers, 15728880);
        } finally { BladeRenderState.resetCol(); pose.popPose(); }
    }
}
