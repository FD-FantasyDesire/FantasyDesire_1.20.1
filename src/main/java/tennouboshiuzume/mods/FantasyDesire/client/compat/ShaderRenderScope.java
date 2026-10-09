package tennouboshiuzume.mods.FantasyDesire.client.compat;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.ProgramManager;
import com.mojang.blaze3d.shaders.BlendMode;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexSorting;
import org.joml.Matrix3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import tennouboshiuzume.mods.FantasyDesire.mixin.client.BlendModeAccessor;

/** 独立 pass 的状态边界；与矩阵栈自身的 push/pop 配合使用。 */
public final class ShaderRenderScope implements AutoCloseable {
    private final ShaderRenderState previous = new ShaderRenderState();
    private final BlendMode appliedBlend = BlendModeAccessor.fantasydesire$getLastApplied();
    private final Matrix3f modelViewNormal = new Matrix3f(RenderSystem.getModelViewStack().last().normal());
    private final VertexSorting sorting = RenderSystem.getVertexSorting();
    private final int drawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
    private final int readFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
    private final int vao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
    private final int arrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
    private final int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
    private final int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
    private final int[] viewport = new int[4];
    private final float[] clearColor = new float[4];
    private final double clearDepth = GL11.glGetDouble(GL11.GL_DEPTH_CLEAR_VALUE);
    private final int[] boundTextures = new int[12];

    public ShaderRenderScope() {
        RenderSystem.assertOnRenderThread();
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        // RenderTarget 创建和 resize 会改写清屏值，后续世界/后处理仍会读取这些全局状态。
        GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, clearColor);
        for (int i = 0; i < boundTextures.length; i++) {
            RenderSystem.activeTexture(GL13.GL_TEXTURE0 + i);
            boundTextures[i] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        }
        RenderSystem.activeTexture(activeTexture);
    }

    @Override
    public void close() {
        previous.apply();
        // GL 恢复不会更新 BlendMode.lastApplied。若保留离屏模式，原版 apply 会覆盖
        // 暗角 ZERO/ONE_MINUS_SRC_COLOR、刀模型发光等由 RenderType 单独设置的混合函数。
        BlendModeAccessor.fantasydesire$setLastApplied(appliedBlend);
        RenderSystem.setProjectionMatrix(previous.projection, sorting);
        RenderSystem.getModelViewStack().last().pose().set(previous.modelView);
        RenderSystem.getModelViewStack().last().normal().set(modelViewNormal);
        RenderSystem.applyModelViewMatrix();
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
        RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        RenderSystem.clearColor(clearColor[0], clearColor[1], clearColor[2], clearColor[3]);
        RenderSystem.clearDepth(clearDepth);
        BufferUploader.invalidate();
        GlStateManager._glBindVertexArray(vao);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, arrayBuffer);
        ProgramManager.glUseProgram(program);
        for (int i = 0; i < boundTextures.length; i++) {
            RenderSystem.activeTexture(GL13.GL_TEXTURE0 + i);
            RenderSystem.bindTexture(boundTextures[i]);
        }
        RenderSystem.activeTexture(activeTexture);
    }
}
