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
import tennouboshiuzume.mods.FantasyDesire.particle.TechExplosionParticleOptions.Variant;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 共享静态 Mesh 和源轨迹，按预设绘制；世界深度与最终颜色分开采集。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class TechExplosionRenderer {
    public static final List<String> MATERIALS = List.of("flash", "filled", "outline", "ring", "shell");
    private static final List<TechExplosionParticle> LIVE = new ArrayList<>();
    private static final Map<Variant, Preset> PRESETS = new EnumMap<>(Variant.class);
    private static final EnumSet<Variant> FAILED_PRESETS = EnumSet.noneOf(Variant.class);
    private static final List<String> ARCANE_MATERIALS = List.of("flash", "sparks", "stars", "shell");
    private static ClientLevel currentLevel;
    private static RenderTarget output;
    private static Frame pending;
    private static boolean failed;

    private TechExplosionRenderer() { }

    public static List<String> materials(Variant variant) {
        return variant == Variant.ARCANE ? ARCANE_MATERIALS : MATERIALS;
    }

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
            if (LIVE.isEmpty() || failed) return;
            Vec3 camera = event.getCamera().getPosition();
            List<TechExplosionParticle> particles = new ArrayList<>();
            for (TechExplosionParticle particle : LIVE) {
                Variant variant = particle.options.variant();
                if (particle.options.alpha() > 0 && !FAILED_PRESETS.contains(variant)
                        && FDShaderHandler.isExplosionLoaded(variant)) particles.add(particle);
            }
            if (particles.isEmpty()) return;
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
                System.err.println("[FantasyDesire] 爆炸粒子深度准备失败，重载后重试: " + error);
                return;
            }
            pending = new Frame(currentLevel, main.width, main.height, camera, view,
                    new Matrix4f(event.getProjectionMatrix()), particles, event.getPartialTick());
            return;
        }
        Frame frame = pending;
        pending = null;
        RenderTarget main = minecraft.getMainRenderTarget();
        if (frame == null || frame.level != currentLevel || frame.width != main.width || frame.height != main.height) return;
        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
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
                    Variant variant = particle.options.variant();
                    Preset preset = getPreset(minecraft.getResourceManager(), variant);
                    if (preset == null) continue;
                    Vec3 center = particle.center.subtract(frame.camera);
                    float age = particle.progress(frame.partialTick) * preset.sourceDuration;
                    // 以主球壳校准整套缩放，保留外环、碎片和闪光的源尺寸比例。
                    float effectScale = particle.options.radius() / preset.referenceRadius;
                    int rgb = particle.options.color();
                    for (Layer layer : preset.layers) {
                        ShaderInstance shader = FDShaderHandler.getExplosionShader(variant, layer.id);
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
                        if (layer.cull) RenderSystem.enableCull();
                        else RenderSystem.disableCull();
                        layer.geometry.bind();
                        shader.apply();
                        layer.geometry.draw();
                        shader.clear();
                    }
                }
            } finally { VertexBuffer.unbind(); }
            // 只回写颜色；不把独立目标的深度写回世界，也不采样正在写入的附件。
            blitColor(output, main);
        } catch (RuntimeException error) {
            failed = true;
            System.err.println("[FantasyDesire] 爆炸粒子绘制失败，重载后重试: " + error);
        }
    }

    private static void ensureOutput(RenderTarget main) {
        boolean stencil = main.isStencilEnabled();
        if (output != null && output.width == main.width && output.height == main.height
                && output.isStencilEnabled() == stencil) return;
        if (output != null) output.destroyBuffers();
        output = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
        if (stencil) output.enableStencil();
    }

    private static void blitColor(RenderTarget from, RenderTarget to) {
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, from.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, to.frameBufferId);
        GL30.glBlitFramebuffer(0, 0, from.width, from.height, 0, 0, to.width, to.height,
                GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
    }

    private static Preset getPreset(ResourceManager resources, Variant variant) {
        if (FAILED_PRESETS.contains(variant)) return null;
        Preset preset = PRESETS.get(variant);
        if (preset != null) return preset;
        try {
            preset = loadPreset(resources, variant);
            PRESETS.put(variant, preset);
            return preset;
        } catch (IOException | RuntimeException error) {
            FAILED_PRESETS.add(variant);
            System.err.println("[FantasyDesire] 爆炸预设加载失败 " + variant.id + ": " + error);
            return null;
        }
    }

    private static Preset loadPreset(ResourceManager resources, Variant variant) throws IOException {
        JsonObject manifest;
        try (var reader = resources.openAsReader(FantasyDesire.prefix("vfx/" + variant.id + ".json"))) {
            manifest = JsonParser.parseReader(reader).getAsJsonObject();
        }
        float sourceDuration = manifest.get("sourceDuration").getAsFloat();
        float referenceRadius = manifest.get("referenceRadius").getAsFloat();
        if (!Float.isFinite(sourceDuration) || sourceDuration <= 0 || sourceDuration > 3.2F)
            throw new IOException("无效的源冲击时长");
        if (!Float.isFinite(referenceRadius) || referenceRadius <= 0)
            throw new IOException("无效的主球壳参考半径");
        List<Layer> loaded = new ArrayList<>();
        List<String> expected = materials(variant);
        try {
            for (JsonElement entry : manifest.getAsJsonArray("layers")) {
                JsonObject layer = entry.getAsJsonObject();
                String id = layer.get("id").getAsString();
                int copies = layer.get("copies").getAsInt();
                if (!expected.contains(id) || loaded.stream().anyMatch(item -> item.id.equals(id))
                        || copies < 1 || copies > 256) throw new IOException("无效的源组件 " + id);
                var textures = new LinkedHashMap<String, ResourceLocation>();
                for (var value : layer.getAsJsonObject("textures").entrySet())
                    textures.put(value.getKey(), new ResourceLocation(value.getValue().getAsString()));
                // 通过 TextureManager 加载，F3+T 后重取纹理，避免持有失效的 GL id。
                textures.values().forEach(texture -> Minecraft.getInstance().getTextureManager().bindForSetup(texture));
                List<Vertex> mesh = layer.get("model").isJsonNull() ? quad()
                        : readObj(resources, new ResourceLocation(layer.get("model").getAsString()));
                boolean cull = layer.has("cull") && layer.get("cull").getAsBoolean();
                VertexBuffer geometry = createGeometry(mesh, copies);
                loaded.add(new Layer(id, geometry, textures, cull));
            }
            if (loaded.size() != expected.size()) throw new IOException("缺少爆炸组件 " + variant.id);
            return new Preset(sourceDuration, referenceRadius, List.copyOf(loaded));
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
        List<VertexBuffer> geometries = new ArrayList<>();
        PRESETS.values().forEach(preset -> preset.layers.forEach(layer -> geometries.add(layer.geometry)));
        PRESETS.clear();
        FAILED_PRESETS.clear();
        RenderTarget target = output;
        output = null;
        failed = false;
        Runnable dispose = () -> {
            geometries.forEach(VertexBuffer::close);
            if (target != null) target.destroyBuffers();
        };
        if (RenderSystem.isOnRenderThread()) dispose.run();
        else RenderSystem.recordRenderCall(dispose::run);
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { changeLevel(null); }
    private static void changeLevel(ClientLevel level) {
        if (currentLevel == level) return;
        onShaderReload(); currentLevel = level;
    }

    private record Vertex(float x, float y, float z, float u, float v) { }
    private record Preset(float sourceDuration, float referenceRadius, List<Layer> layers) { }
    private record Layer(String id, VertexBuffer geometry, Map<String, ResourceLocation> textures, boolean cull) { }
    private record Frame(ClientLevel level, int width, int height, Vec3 camera, Matrix4f view, Matrix4f projection,
                         List<TechExplosionParticle> particles, float partialTick) { }
}
