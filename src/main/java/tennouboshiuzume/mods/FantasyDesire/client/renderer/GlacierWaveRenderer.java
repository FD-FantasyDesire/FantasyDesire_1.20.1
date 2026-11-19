package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.network.GlacierWaveMessages;

/** 客户端冰浪绘制：单个静态批量面片 VBO 由顶点着色器程序化解码。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class GlacierWaveRenderer {
    private static final int CRYSTAL_FACES = 12;
    private static final int CRYSTALS = 96;
    private static final int RADIAL_CRYSTALS = 96;
    private static final int MIST_PATCHES = 24;
    private static final int SLASH_COPIES = 32 + CRYSTAL_FACES * CRYSTALS + MIST_PATCHES;
    private static final int RADIAL_COPIES = CRYSTAL_FACES * RADIAL_CRYSTALS + MIST_PATCHES;
    private static final int MAX_ACTIVE_WAVES = 32;
    private static final long LIFE_TICKS = 100;
    private static final List<GlacierWaveMessages.Wave> WAVES = new ArrayList<>();
    private static ClientLevel visualLevel;
    private static VertexBuffer slashGeometry;
    private static VertexBuffer radialGeometry;

    private GlacierWaveRenderer() { }

    public static void accept(GlacierWaveMessages.Wave wave) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !minecraft.level.dimension().location().equals(wave.dimension())) return;
        changeLevel(minecraft.level);
        if (WAVES.size() >= MAX_ACTIVE_WAVES) WAVES.remove(0);
        WAVES.add(wave);
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || ShaderPackCompat.isRenderingShadowPass())
            return;
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null) {
            changeLevel(null);
            return;
        }
        changeLevel(level);
        long now = level.getGameTime();
        WAVES.removeIf(wave -> !wave.dimension().equals(level.dimension().location())
                || now - wave.startTick() >= LIFE_TICKS || now < wave.startTick() - 2);
        ShaderInstance shader = FDShaderHandler.getGlacierWaveShader();
        if (WAVES.isEmpty() || !FDShaderHandler.isGlacierWaveShaderLoaded() || shader == null) return;

        Vec3 camera = event.getCamera().getPosition();
        List<GlacierWaveMessages.Wave> visible = new ArrayList<>(WAVES);
        visible.sort(Comparator.comparingDouble((GlacierWaveMessages.Wave wave) ->
                wave.center().distanceToSqr(camera)).reversed());
        Matrix3f viewRotation = new Matrix3f(RenderSystem.getInverseViewRotationMatrix()).invert();
        Matrix4f modelView = new Matrix4f().set(viewRotation);
        Matrix4f projection = new Matrix4f(event.getProjectionMatrix());

        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            minecraft.getMainRenderTarget().bindWrite(true);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            shader.safeGetUniform("ModelViewMat").set(modelView);
            shader.safeGetUniform("ProjMat").set(projection);
            shader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);
            shader.safeGetUniform("PropagationTime").set(0.85F);
            shader.safeGetUniform("GrowthTime").set(0.30F);
            shader.safeGetUniform("DisappearanceStart").set(3.8F);
            shader.safeGetUniform("DisappearanceDuration").set(1.2F);
            ensureGeometry();
            try {
                for (GlacierWaveMessages.Wave wave : visible) {
                    float age = Math.max(0.0F, (float) (now - wave.startTick() + event.getPartialTick()) / 20.0F);
                    Vec3 center = wave.center().subtract(camera);
                    shader.safeGetUniform("Age").set(age);
                    shader.safeGetUniform("CenterPoint").set((float) center.x, (float) center.y, (float) center.z);
                    Vec3 direction = wave.direction();
                    shader.safeGetUniform("Direction").set((float) direction.x, (float) direction.y,
                            (float) direction.z);
                    shader.safeGetUniform("Seed").set(wave.seed());
                    shader.safeGetUniform("TerrainHeights").set(wave.terrainHeights());
                    shader.safeGetUniform("Mode").set(wave.radial() ? 1 : wave.airborne() ? 2 : 0);
                    VertexBuffer geometry = wave.radial() ? radialGeometry : slashGeometry;
                    geometry.bind();
                    shader.apply();
                    geometry.draw();
                    shader.clear();
                }
            } finally {
                VertexBuffer.unbind();
            }
        }
    }

    public static void onShaderReload() {
        closeGeometry();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        WAVES.clear();
        visualLevel = null;
        onShaderReload();
    }

    private static void ensureGeometry() {
        if (slashGeometry == null) slashGeometry = createGeometry(SLASH_COPIES);
        if (radialGeometry == null) radialGeometry = createGeometry(RADIAL_COPIES);
    }

    private static VertexBuffer createGeometry(int copies) {
        VertexBuffer geometry = new VertexBuffer(VertexBuffer.Usage.STATIC);
        BufferBuilder builder = new BufferBuilder(copies * 6 * 32);
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR_TEX);
        float[][] corners = {{-6, -2}, {6, -2}, {6, 2}, {6, 2}, {-6, 2}, {-6, -2}};
        for (int copy = 0; copy < copies; copy++) {
            for (float[] corner : corners) {
                builder.vertex(corner[0], corner[1], 0).color(255, 255, 255, 255).uv(0, 0).endVertex();
            }
        }
        geometry.bind();
        geometry.upload(builder.end());
        VertexBuffer.unbind();
        return geometry;
    }

    private static void closeGeometry() {
        if (slashGeometry != null) {
            slashGeometry.close();
            slashGeometry = null;
        }
        if (radialGeometry != null) {
            radialGeometry.close();
            radialGeometry = null;
        }
    }

    private static void changeLevel(ClientLevel level) {
        if (visualLevel == level) return;
        visualLevel = level;
        WAVES.clear();
        onShaderReload();
    }
}
