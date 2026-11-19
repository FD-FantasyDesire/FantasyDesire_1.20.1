package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.client.particle.TechExplosionParticle;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 共享静态 Mesh + 源轨迹，五层独立绘制；世界深度与最终颜色分开采集。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class TechExplosionRenderer {
    public static final List<String> MATERIALS = List.of("flash", "filled", "outline", "ring", "shell");
    private static final List<TechExplosionParticle> LIVE = new ArrayList<>();
    private static final List<Layer> LAYERS = new ArrayList<>();
    private static ClientLevel currentLevel;
    private static RenderTarget output;
    private static Frame pending;
    private static float sourceDuration;
    private static float referenceRadius;
    private static boolean failed;

    private TechExplosionRenderer() { }

    public static void add(TechExplosionParticle particle, ClientLevel level) {
        changeLevel(level);
        LIVE.removeIf(p -> !p.isAlive());
        LIVE.add(particle);
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        if (ShaderPackCompat.isRenderingShadowPass()) return;
        Minecraft minecraft = Minecraft.getInstance();
        changeLevel(minecraft.level);
        if (currentLevel == null) return;
        LIVE.removeIf(p -> !p.isAlive() || !p.belongsTo(currentLevel));
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            pending = null;
            if (LIVE.isEmpty() || failed || !FDShaderHandler.isTechExplosionLoaded()) return;
            Vec3 camera = event.getCamera().getPosition();
            List<TechExplosionParticle> particles = new ArrayList<>(LIVE);
            particles.sort(Comparator.comparingDouble((TechExplosionParticle p) -> p.center.distanceToSqr(camera)).reversed());
            RenderTarget main = minecraft.getMainRenderTarget();
            Matrix4f view = new Matrix4f().set(new Matrix3f(RenderSystem.getInverseViewRotationMatrix()).invert());
            try (ShaderRenderScope ignored = new ShaderRenderScope()) {
                RenderSystem.disableScissor();
                ensureOutput(main);
                // Fabulous 后续会清空主深度。原版在世界阶段保存；光影完成后再取其主深度。
                if (!ShaderPackCompat.isShaderPackInUse()) output.copyDepthFrom(main);
            } catch (RuntimeException error) {
                failed = true;
                System.err.println("[FantasyDesire] Tech 爆炸深度准备失败，重载后重试: " + error);
                return;
            }
            pending = new Frame(currentLevel, main.width, main.height, camera, view,
                    new Matrix4f(event.getProjectionMatrix()), particles, event.getPartialTick());
            return;
        }
        Frame frame = pending;
        pending = null;
        RenderTarget main = minecraft.getMainRenderTarget();
        if (frame == null || frame.level != currentLevel || frame.width != main.width || frame.height != main.height
                || !FDShaderHandler.isTechExplosionLoaded()) return;
        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            ensureLayers(minecraft.getResourceManager());
            if (ShaderPackCompat.isShaderPackInUse()) output.copyDepthFrom(main);
            blitColor(main, output);
            output.bindWrite(true);
            RenderSystem.disableScissor();
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            try {
                for (TechExplosionParticle particle : frame.particles) {
                    if (!particle.isAlive() || particle.options.alpha() <= 0) continue;
                    Vec3 center = particle.center.subtract(frame.camera);
                    float age = particle.progress(frame.partialTick) * sourceDuration;
                    // 以主球壳校准整套缩放，保留外环、碎片和闪光的源尺寸比例。
                    float effectScale = particle.options.radius() / referenceRadius;
                    int rgb = particle.options.color();
                    for (Layer layer : LAYERS) {
                        ShaderInstance shader = FDShaderHandler.getTechExplosionShader(layer.id);
                        shader.safeGetUniform("ModelViewMat").set(frame.view);
                        shader.safeGetUniform("ProjMat").set(frame.projection);
                        shader.safeGetUniform("CenterPoint").set((float) center.x, (float) center.y, (float) center.z);
                        shader.safeGetUniform("LayerAge").set(age);
                        shader.safeGetUniform("EffectScale").set(effectScale);
                        shader.safeGetUniform("Variation").set(particle.variation[0], particle.variation[1],
                                particle.variation[2], particle.variation[3]);
                        shader.safeGetUniform("Tint").set(((rgb >> 16) & 255) / 255F, ((rgb >> 8) & 255) / 255F,
                                (rgb & 255) / 255F, particle.options.alpha());
                        layer.textures.forEach((name, texture) -> shader.setSampler(name,
                                minecraft.getTextureManager().getTexture(texture).getId()));
                        layer.geometry.bind();
                        shader.apply();
                        layer.geometry.draw();
                        shader.clear();
                    }
                }
            } finally { VertexBuffer.unbind(); }
            // 只回写颜色；不把独立目标的深度写回世界，也不采样正在写入的附件。
            blitColor(output, main);
        } catch (IOException | RuntimeException error) {
            failed = true;
            System.err.println("[FantasyDesire] Tech 爆炸绘制失败，重载后重试: " + error);
        }
    }

    private static void ensureOutput(RenderTarget main) {
        if (output != null && output.width == main.width && output.height == main.height) return;
        if (output != null) output.destroyBuffers();
        output = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
    }

    private static void blitColor(RenderTarget from, RenderTarget to) {
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, from.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, to.frameBufferId);
        GL30.glBlitFramebuffer(0, 0, from.width, from.height, 0, 0, to.width, to.height,
                GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
    }

    private static void ensureLayers(ResourceManager resources) throws IOException {
        if (!LAYERS.isEmpty()) return;
        JsonObject manifest;
        try (var reader = resources.openAsReader(FantasyDesire.prefix("vfx/tech_explosion.json"))) {
            manifest = JsonParser.parseReader(reader).getAsJsonObject();
        }
        sourceDuration = manifest.get("sourceDuration").getAsFloat();
        referenceRadius = manifest.get("referenceRadius").getAsFloat();
        if (!Float.isFinite(sourceDuration) || sourceDuration <= 0 || sourceDuration > 3.2F)
            throw new IOException("无效的源冲击时长");
        if (!Float.isFinite(referenceRadius) || referenceRadius <= 0)
            throw new IOException("无效的主球壳参考半径");
        List<Layer> loaded = new ArrayList<>();
        try {
            for (JsonElement entry : manifest.getAsJsonArray("layers")) {
                JsonObject layer = entry.getAsJsonObject();
                String id = layer.get("id").getAsString();
                int copies = layer.get("copies").getAsInt();
                if (!MATERIALS.contains(id) || copies < 1 || copies > 256) throw new IOException("无效的源组件");
                var textures = new LinkedHashMap<String, ResourceLocation>();
                for (var value : layer.getAsJsonObject("textures").entrySet())
                    textures.put(value.getKey(), new ResourceLocation(value.getValue().getAsString()));
                // 通过 TextureManager 加载，F3+T 后重取纹理，避免持有失效的 GL id。
                textures.values().forEach(texture -> Minecraft.getInstance().getTextureManager().bindForSetup(texture));
                List<Vertex> mesh = layer.get("model").isJsonNull() ? quad()
                        : readObj(resources, new ResourceLocation(layer.get("model").getAsString()));
                VertexBuffer geometry = createGeometry(mesh, copies);
                loaded.add(new Layer(id, geometry, textures));
            }
            if (loaded.size() != MATERIALS.size()) throw new IOException("缺少 Tech 冲击组件");
            LAYERS.addAll(loaded);
        } catch (IOException | RuntimeException error) {
            loaded.forEach(layer -> layer.geometry.close());
            throw error;
        }
    }

    private static VertexBuffer createGeometry(List<Vertex> vertices, int copies) {
        BufferBuilder builder = new BufferBuilder(vertices.size() * copies * 24);
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR_TEX);
        for (int i = 0; i < copies; i++) for (Vertex v : vertices)
            builder.vertex(v.x, v.y, v.z).color(255, 255, 255, 255).uv(v.u, v.v).endVertex();
        VertexBuffer geometry = new VertexBuffer(VertexBuffer.Usage.STATIC);
        try {
            geometry.bind(); geometry.upload(builder.end());
        } catch (RuntimeException error) { geometry.close(); throw error; }
        finally { VertexBuffer.unbind(); }
        return geometry;
    }

    private static List<Vertex> quad() {
        Vertex a = new Vertex(-1, -1, 0, 0, 0), b = new Vertex(1, -1, 0, 1, 0),
                c = new Vertex(1, 1, 0, 1, 1), d = new Vertex(-1, 1, 0, 0, 1);
        return List.of(a, b, c, c, d, a);
    }

    /** 仅解析本导出器的三角 OBJ；V 与 ShaderLab/SlashBlade 读取器一样执行 1-V。 */
    private static List<Vertex> readObj(ResourceManager resources, ResourceLocation location) throws IOException {
        List<float[]> positions = new ArrayList<>(), uv = new ArrayList<>();
        List<Vertex> vertices = new ArrayList<>();
        try (BufferedReader reader = resources.openAsReader(location)) {
            for (String line; (line = reader.readLine()) != null;) {
                String[] words = line.trim().split("\\s+");
                if (words[0].equals("v")) positions.add(new float[]{Float.parseFloat(words[1]), Float.parseFloat(words[2]), Float.parseFloat(words[3])});
                else if (words[0].equals("vt")) uv.add(new float[]{Float.parseFloat(words[1]), 1 - Float.parseFloat(words[2])});
                else if (words[0].equals("f")) {
                    if (words.length != 4) throw new IOException("源 OBJ 必须为三角面");
                    for (int j = 1; j <= 3; j++) {
                        String[] indices = words[j].split("/");
                        float[] p = positions.get(Integer.parseInt(indices[0]) - 1), t = uv.get(Integer.parseInt(indices[1]) - 1);
                        vertices.add(new Vertex(p[0], p[1], p[2], t[0], t[1]));
                    }
                }
            }
        }
        if (vertices.isEmpty() || vertices.size() > 200000) throw new IOException("无效的源 Mesh");
        return vertices;
    }

    public static void onShaderReload() {
        LIVE.forEach(TechExplosionParticle::remove); LIVE.clear(); pending = null;
        LAYERS.forEach(layer -> layer.geometry.close()); LAYERS.clear();
        if (output != null) { output.destroyBuffers(); output = null; }
        failed = false;
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { changeLevel(null); }
    private static void changeLevel(ClientLevel level) {
        if (currentLevel == level) return;
        onShaderReload(); currentLevel = level;
    }

    private record Vertex(float x, float y, float z, float u, float v) { }
    private record Layer(String id, VertexBuffer geometry, Map<String, ResourceLocation> textures) { }
    private record Frame(ClientLevel level, int width, int height, Vec3 camera, Matrix4f view, Matrix4f projection,
                         List<TechExplosionParticle> particles, float partialTick) { }
}
