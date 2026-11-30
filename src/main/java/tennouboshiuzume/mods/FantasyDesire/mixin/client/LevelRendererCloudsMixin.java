package tennouboshiuzume.mods.FantasyDesire.mixin.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.StarlessConstellationRenderer;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.TwinBladeMirrorRenderer;

/**
 * 在无星之夜与双子核心 32 格天穹领域内平滑淡出并隐藏原版方块白云，防止白色云块挡在星海空洞与冲突双星前方。
 */
@Mixin(LevelRenderer.class)
public final class LevelRendererCloudsMixin {
    @Unique
    private boolean fantasydesire$cloudColorModified;
    @Unique
    private float fantasydesire$prevR = 1.0F;
    @Unique
    private float fantasydesire$prevG = 1.0F;
    @Unique
    private float fantasydesire$prevB = 1.0F;
    @Unique
    private float fantasydesire$prevA = 1.0F;

    @Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
    private void fantasydesire$fadeCloudsInStarlessDomain(PoseStack poseStack, Matrix4f projectionMatrix,
            float partialTick, double camX, double camY, double camZ, CallbackInfo ci) {
        fantasydesire$cloudColorModified = false;
        if (ShaderPackCompat.isRenderingShadowPass()) return;
        float strength = Math.max(
                StarlessConstellationRenderer.currentSkyStrength(),
                TwinBladeMirrorRenderer.currentSkyStrength());
        if (strength <= 0.002F) return;
        if (strength >= 0.98F) {
            ci.cancel();
            return;
        }
        float[] current = RenderSystem.getShaderColor();
        fantasydesire$prevR = current[0];
        fantasydesire$prevG = current[1];
        fantasydesire$prevB = current[2];
        fantasydesire$prevA = current[3];
        fantasydesire$cloudColorModified = true;
        RenderSystem.setShaderColor(fantasydesire$prevR, fantasydesire$prevG, fantasydesire$prevB,
                fantasydesire$prevA * (1.0F - strength));
    }

    @Inject(method = "renderClouds", at = @At("RETURN"))
    private void fantasydesire$restoreCloudShaderColor(PoseStack poseStack, Matrix4f projectionMatrix,
            float partialTick, double camX, double camY, double camZ, CallbackInfo ci) {
        if (fantasydesire$cloudColorModified) {
            fantasydesire$cloudColorModified = false;
            RenderSystem.setShaderColor(fantasydesire$prevR, fantasydesire$prevG, fantasydesire$prevB,
                    fantasydesire$prevA);
        }
    }
}
