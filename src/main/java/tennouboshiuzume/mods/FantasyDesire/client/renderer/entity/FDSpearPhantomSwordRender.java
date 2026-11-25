package tennouboshiuzume.mods.FantasyDesire.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDSpearPhantomSword;

@OnlyIn(Dist.CLIENT)
public class FDSpearPhantomSwordRender<T extends EntityFDSpearPhantomSword> extends FDPhantomSwordRender<T> {
    public FDSpearPhantomSwordRender(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    protected String getModelGroup() {
        return "spear";
    }

    @Override
    public void render(T entity, float entityYaw, float partialTicks, PoseStack matrixStack, MultiBufferSource bufferIn,
            int packedLightIn) {
        matrixStack.pushPose();
        CrossFlashRenderer.render(entity, entity.getFlashTicks(), false, partialTicks,
                this.entityRenderDispatcher.cameraOrientation(), matrixStack, bufferIn);
        matrixStack.popPose();

        super.render(entity, entityYaw, partialTicks, matrixStack, bufferIn, packedLightIn);
    }
}
