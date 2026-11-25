package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import java.io.BufferedReader;
import java.io.IOException;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.mixin.client.BlendModeAccessor;
import tennouboshiuzume.mods.FantasyDesire.network.GlacierWaveMessages;

/**
 * 永冻纪元超 SA 多层演出绘制：
 * 1) fd_glacier_scorch：极夜黑冰冻土裂谷（Mode 0）与 8m 六芒永冻觉醒阵（Mode 1）
 * 2) fd_glacier_wave  ：96 簇写深度深海折射冰川尖塔（与服务端 GlacierWaveShape 碰撞严格同源）
 * 3) fd_glacier_shock ：3D 冰冠马赫激波（Mode 1）与 16m 双翼破浪冰刃前锋（Mode 0/2）
 * 4) fd_glacier_mist  ：64 帧法线受光寒雾翻书（36 簇）与弹道飞溅钻石冰渣（96 枚）
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class GlacierWaveRenderer {
    private static final int CRYSTAL_FACES = 18;
    private static final int SLASH_CRYSTALS = 144;
    private static final int RADIAL_CRYSTALS = 96;
    private static final int SLASH_SPIRE_COPIES = CRYSTAL_FACES * SLASH_CRYSTALS;
    private static final int RADIAL_SPIRE_COPIES = CRYSTAL_FACES * RADIAL_CRYSTALS;
    private static final int SCORCH_COPIES = 128;
    private static final int MIST_COPIES = 48 + 128;
    private static final int MAX_ACTIVE_WAVES = 32;
    private static final long LIFE_TICKS = 100;

    private static final ResourceLocation ICE_SHEET_TEX = FantasyDesire.prefix("textures/vfx/overcold/ice_sheet.png");
    private static final ResourceLocation FROST_RIBBON_TEX = FantasyDesire.prefix("textures/vfx/overcold/frost_ribbon.png");
    private static final ResourceLocation SIGIL_TEX = FantasyDesire.prefix("textures/vfx/overcold/permafrost_sigil.png");
    private static final ResourceLocation BLIZZARD_PLUME_TEX = FantasyDesire.prefix("textures/vfx/overcold/blizzard_plume.png");
    private static final ResourceLocation BLIZZARD_NORMAL_TEX = FantasyDesire.prefix("textures/vfx/overcold/blizzard_normal.png");
    private static final ResourceLocation FROST_CROWN_OBJ = FantasyDesire.prefix("models/vfx/overcold/frost_crown.obj");

    private static final List<GlacierWaveMessages.Wave> WAVES = new ArrayList<>();
    private static ClientLevel visualLevel;
    private static VertexBuffer spireGeometry;
    private static VertexBuffer radialSpireGeometry;
    private static VertexBuffer scorchGeometry;
    private static VertexBuffer mistGeometry;
    private static VertexBuffer crownShockGeometry;
    private static VertexBuffer slashShockGeometry;
    private static boolean meshLoadFailed;
    private static boolean texturesPrepared;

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
        ShaderInstance spireShader = FDShaderHandler.getGlacierWaveShader();
        if (WAVES.isEmpty() || !FDShaderHandler.isGlacierWaveShaderLoaded() || spireShader == null) return;

        ShaderInstance scorchShader = FDShaderHandler.getGlacierScorchShader();
        ShaderInstance shockShader = FDShaderHandler.getGlacierShockShader();
        ShaderInstance mistShader = FDShaderHandler.getGlacierMistShader();

        Vec3 camera = event.getCamera().getPosition();
        List<GlacierWaveMessages.Wave> visible = new ArrayList<>(WAVES);
        visible.sort(Comparator.comparingDouble((GlacierWaveMessages.Wave wave) ->
                wave.center().distanceToSqr(camera)).reversed());
        Matrix3f viewRotation = new Matrix3f(RenderSystem.getInverseViewRotationMatrix()).invert();
        Matrix4f modelView = new Matrix4f().set(viewRotation);
        Matrix4f projection = new Matrix4f(event.getProjectionMatrix());

        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            minecraft.getMainRenderTarget().bindWrite(true);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

            ensureTextures(minecraft);
            ensureGeometry(minecraft.getResourceManager());

            int iceSheetId = minecraft.getTextureManager().getTexture(ICE_SHEET_TEX).getId();
            int ribbonId = minecraft.getTextureManager().getTexture(FROST_RIBBON_TEX).getId();
            int sigilId = minecraft.getTextureManager().getTexture(SIGIL_TEX).getId();
            int plumeId = minecraft.getTextureManager().getTexture(BLIZZARD_PLUME_TEX).getId();
            int plumeNormalId = minecraft.getTextureManager().getTexture(BLIZZARD_NORMAL_TEX).getId();

            try {
                // 1. 地面黑冰裂谷（32m）与 8m 六芒永冻觉醒阵（预乘 Alpha，不写深度）
                if (scorchShader != null && scorchGeometry != null) {
                    RenderSystem.depthMask(false);
                    scorchShader.setSampler("IceSheetSampler", iceSheetId);
                    scorchShader.setSampler("FrostRibbonSampler", ribbonId);
                    scorchShader.setSampler("SigilSampler", sigilId);
                    scorchShader.safeGetUniform("ModelViewMat").set(modelView);
                    scorchShader.safeGetUniform("ProjMat").set(projection);
                    scorchShader.safeGetUniform("DisappearanceStart").set(3.8F);
                    scorchShader.safeGetUniform("DisappearanceDuration").set(1.2F);
                    for (GlacierWaveMessages.Wave wave : visible) {
                        if (wave.airborne()) continue;
                        configureWaveUniforms(scorchShader, wave, now, event.getPartialTick(), camera);
                        drawBuffer(scorchGeometry, scorchShader);
                    }
                }

                // 2. 深海折射冰川尖塔（32m 带 144 簇 / 8m 环 96 簇，开启深度写入消除内外互穿）
                RenderSystem.depthMask(true);
                spireShader.setSampler("IceSheetSampler", iceSheetId);
                spireShader.setSampler("FrostRibbonSampler", ribbonId);
                spireShader.safeGetUniform("ModelViewMat").set(modelView);
                spireShader.safeGetUniform("ProjMat").set(projection);
                spireShader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);
                spireShader.safeGetUniform("GrowthTime").set(0.30F);
                spireShader.safeGetUniform("DisappearanceStart").set(3.8F);
                spireShader.safeGetUniform("DisappearanceDuration").set(1.2F);
                for (GlacierWaveMessages.Wave wave : visible) {
                    configureWaveUniforms(spireShader, wave, now, event.getPartialTick(), camera);
                    drawBuffer(wave.radial() ? radialSpireGeometry : spireGeometry, spireShader);
                }

                // 3. 3D 马赫冰冠激波（Mode 1）与引导 32m 冰浪推进的高速破空冰锥（Mode 0/2）
                RenderSystem.depthMask(false);
                if (shockShader != null && crownShockGeometry != null && slashShockGeometry != null) {
                    shockShader.setSampler("FrostRibbonSampler", ribbonId);
                    shockShader.setSampler("IceSheetSampler", iceSheetId);
                    shockShader.safeGetUniform("ModelViewMat").set(modelView);
                    shockShader.safeGetUniform("ProjMat").set(projection);
                    shockShader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);
                    for (GlacierWaveMessages.Wave wave : visible) {
                        float age = waveAge(wave, now, event.getPartialTick());
                        if (age >= (wave.radial() ? 1.30F : 1.35F)) continue;
                        configureWaveUniforms(shockShader, wave, now, event.getPartialTick(), camera);
                        drawBuffer(wave.radial() ? crownShockGeometry : slashShockGeometry, shockShader);
                    }
                }

                // 4. 64 帧法线受光极寒冰雾与弹道飞溅钻石冰渣（统一预乘合成）
                if (mistShader != null && mistGeometry != null) {
                    mistShader.setSampler("BlizzardSampler", plumeId);
                    mistShader.setSampler("BlizzardNormalSampler", plumeNormalId);
                    mistShader.setSampler("FrostRibbonSampler", ribbonId);
                    mistShader.safeGetUniform("ModelViewMat").set(modelView);
                    mistShader.safeGetUniform("ProjMat").set(projection);
                    mistShader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);
                    mistShader.safeGetUniform("DisappearanceStart").set(3.8F);
                    mistShader.safeGetUniform("DisappearanceDuration").set(1.2F);
                    for (GlacierWaveMessages.Wave wave : visible) {
                        configureWaveUniforms(mistShader, wave, now, event.getPartialTick(), camera);
                        drawBuffer(mistGeometry, mistShader);
                    }
                }
            } finally {
                VertexBuffer.unbind();
            }
        }
    }

    private static float waveAge(GlacierWaveMessages.Wave wave, long now, float partialTick) {
        return Math.max(0.0F, (float) (now - wave.startTick() + partialTick) / 20.0F);
    }

    private static void configureWaveUniforms(ShaderInstance shader, GlacierWaveMessages.Wave wave,
            long now, float partialTick, Vec3 camera) {
        float age = waveAge(wave, now, partialTick);
        Vec3 center = wave.center().subtract(camera);
        Vec3 direction = wave.direction();
        shader.safeGetUniform("Age").set(age);
        shader.safeGetUniform("PropagationTime").set(wave.radial() ? 0.85F : 1.00F);
        shader.safeGetUniform("CenterPoint").set((float) center.x, (float) center.y, (float) center.z);
        shader.safeGetUniform("Direction").set((float) direction.x, (float) direction.y, (float) direction.z);
        shader.safeGetUniform("Seed").set(wave.seed());
        shader.safeGetUniform("TerrainHeights").set(wave.terrainHeights());
        shader.safeGetUniform("Mode").set(wave.radial() ? 1 : wave.airborne() ? 2 : 0);
    }

    private static void drawBuffer(VertexBuffer geometry, ShaderInstance shader) {
        geometry.bind();
        BlendModeAccessor.fantasydesire$setLastApplied(null);
        shader.apply();
        try {
            geometry.draw();
        } finally {
            shader.clear();
        }
    }

    private static void ensureTextures(Minecraft minecraft) {
        if (texturesPrepared) return;
        minecraft.getTextureManager().bindForSetup(ICE_SHEET_TEX);
        minecraft.getTextureManager().bindForSetup(FROST_RIBBON_TEX);
        minecraft.getTextureManager().bindForSetup(SIGIL_TEX);
        minecraft.getTextureManager().bindForSetup(BLIZZARD_PLUME_TEX);
        minecraft.getTextureManager().bindForSetup(BLIZZARD_NORMAL_TEX);
        texturesPrepared = true;
    }

    private static void ensureGeometry(ResourceManager resources) {
        if (spireGeometry == null) spireGeometry = createColorBatchQuads(SLASH_SPIRE_COPIES);
        if (radialSpireGeometry == null) radialSpireGeometry = createColorBatchQuads(RADIAL_SPIRE_COPIES);
        if (scorchGeometry == null) scorchGeometry = createUvBatchQuads(SCORCH_COPIES);
        if (mistGeometry == null) mistGeometry = createUvBatchQuads(MIST_COPIES);
        if (!meshLoadFailed && (crownShockGeometry == null || slashShockGeometry == null)) {
            try {
                ShockMeshes loaded = loadShockObj(resources, FROST_CROWN_OBJ);
                crownShockGeometry = loaded.crown();
                slashShockGeometry = loaded.slash();
            } catch (IOException | RuntimeException error) {
                meshLoadFailed = true;
                System.err.println("[FantasyDesire] 冰浪 3D 激波网格加载失败: " + error.getMessage());
            }
        }
    }

    private static VertexBuffer createColorBatchQuads(int copies) {
        VertexBuffer geometry = new VertexBuffer(VertexBuffer.Usage.STATIC);
        BufferBuilder builder = new BufferBuilder(copies * 6 * 24);
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR_TEX);
        float[][] corners = {{-1, -1, 0, 0}, {1, -1, 1, 0}, {1, 1, 1, 1}, {1, 1, 1, 1}, {-1, 1, 0, 1}, {-1, -1, 0, 0}};
        for (int copy = 0; copy < copies; copy++) {
            for (float[] c : corners) {
                builder.vertex(c[0], c[1], 0.0).color(255, 255, 255, 255).uv(c[2], c[3]).endVertex();
            }
        }
        geometry.bind();
        geometry.upload(builder.end());
        VertexBuffer.unbind();
        return geometry;
    }

    private static VertexBuffer createUvBatchQuads(int copies) {
        VertexBuffer geometry = new VertexBuffer(VertexBuffer.Usage.STATIC);
        BufferBuilder builder = new BufferBuilder(copies * 6 * 20);
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
        float[][] corners = {{-0.5F, -0.5F, 0.0F, 1.0F}, {0.5F, -0.5F, 1.0F, 1.0F}, {0.5F, 0.5F, 1.0F, 0.0F},
                {0.5F, 0.5F, 1.0F, 0.0F}, {-0.5F, 0.5F, 0.0F, 0.0F}, {-0.5F, -0.5F, 0.0F, 1.0F}};
        for (int copy = 0; copy < copies; copy++) {
            for (float[] c : corners) {
                builder.vertex(c[0], c[1], 0.0).uv(c[2], c[3]).endVertex();
            }
        }
        geometry.bind();
        geometry.upload(builder.end());
        VertexBuffer.unbind();
        return geometry;
    }

    private static ShockMeshes loadShockObj(ResourceManager resources, ResourceLocation location) throws IOException {
        List<float[]> positions = new ArrayList<>();
        List<int[]> colors = new ArrayList<>();
        List<float[]> uvs = new ArrayList<>();
        List<float[]> normals = new ArrayList<>();
        List<ObjVert> crownVerts = new ArrayList<>();
        List<ObjVert> lanceVerts = new ArrayList<>();
        String group = "";
        try (BufferedReader reader = resources.openAsReader(location)) {
            for (String raw; (raw = reader.readLine()) != null;) {
                String line = raw.split("#", 2)[0].trim();
                if (line.isEmpty()) continue;
                String[] parts = line.split("\\s+");
                switch (parts[0]) {
                    case "v" -> {
                        positions.add(new float[]{Float.parseFloat(parts[1]), Float.parseFloat(parts[2]), Float.parseFloat(parts[3])});
                        if (parts.length >= 7) {
                            int r = Math.round(Math.max(0.0F, Math.min(1.0F, Float.parseFloat(parts[4]))) * 255.0F);
                            int g = Math.round(Math.max(0.0F, Math.min(1.0F, Float.parseFloat(parts[5]))) * 255.0F);
                            int b = Math.round(Math.max(0.0F, Math.min(1.0F, Float.parseFloat(parts[6]))) * 255.0F);
                            int a = parts.length >= 8
                                    ? Math.round(Math.max(0.0F, Math.min(1.0F, Float.parseFloat(parts[7]))) * 255.0F)
                                    : 255;
                            colors.add(new int[]{r, g, b, a});
                        } else {
                            colors.add(new int[]{255, 255, 255, 255});
                        }
                    }
                    case "vt" -> uvs.add(new float[]{Float.parseFloat(parts[1]), 1.0F - Float.parseFloat(parts[2])});
                    case "vn" -> normals.add(new float[]{Float.parseFloat(parts[1]), Float.parseFloat(parts[2]), Float.parseFloat(parts[3])});
                    case "g", "o" -> group = parts.length > 1 ? parts[1] : "";
                    case "f" -> {
                        if (parts.length != 4) throw new IOException("激波 OBJ 面片必须为三角形");
                        List<ObjVert> target = "crown".equals(group) ? crownVerts : "lance".equals(group) ? lanceVerts : null;
                        if (target == null) continue;
                        for (int k = 1; k <= 3; k++) {
                            String[] idx = parts[k].split("/");
                            int vi = Integer.parseInt(idx[0]) - 1;
                            int ti = Integer.parseInt(idx[1]) - 1;
                            float[] nrm = idx.length > 2 && !idx[2].isEmpty()
                                    ? normals.get(Integer.parseInt(idx[2]) - 1)
                                    : new float[]{0.0F, 1.0F, 0.0F};
                            target.add(new ObjVert(positions.get(vi), colors.get(vi), uvs.get(ti), nrm));
                        }
                    }
                    default -> { }
                }
            }
        }
        if (crownVerts.isEmpty() || lanceVerts.isEmpty()) {
            throw new IOException("frost_crown.obj 缺少 crown 或 lance 分组");
        }
        VertexBuffer crownVbo = uploadObjVerts(crownVerts);
        try {
            VertexBuffer lanceVbo = uploadObjVerts(lanceVerts);
            return new ShockMeshes(crownVbo, lanceVbo);
        } catch (RuntimeException error) {
            crownVbo.close();
            throw error;
        }
    }

    private static VertexBuffer uploadObjVerts(List<ObjVert> verts) {
        BufferBuilder builder = new BufferBuilder(verts.size() * 28);
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        for (ObjVert v : verts) {
            builder.vertex(v.pos[0], v.pos[1], v.pos[2])
                    .uv(v.uv[0], v.uv[1])
                    .color(v.col[0], v.col[1], v.col[2], v.col[3])
                    .normal(v.normal[0], v.normal[1], v.normal[2])
                    .endVertex();
        }
        VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
        try {
            vbo.bind();
            vbo.upload(builder.end());
        } catch (RuntimeException error) {
            vbo.close();
            throw error;
        } finally {
            VertexBuffer.unbind();
        }
        return vbo;
    }

    public static void onShaderReload() {
        texturesPrepared = false;
        meshLoadFailed = false;
        VertexBuffer oldSpire = spireGeometry;
        VertexBuffer oldRadialSpire = radialSpireGeometry;
        VertexBuffer oldScorch = scorchGeometry;
        VertexBuffer oldMist = mistGeometry;
        VertexBuffer oldCrown = crownShockGeometry;
        VertexBuffer oldSlash = slashShockGeometry;
        spireGeometry = null;
        radialSpireGeometry = null;
        scorchGeometry = null;
        mistGeometry = null;
        crownShockGeometry = null;
        slashShockGeometry = null;
        Runnable dispose = () -> {
            if (oldSpire != null) oldSpire.close();
            if (oldRadialSpire != null) oldRadialSpire.close();
            if (oldScorch != null) oldScorch.close();
            if (oldMist != null) oldMist.close();
            if (oldCrown != null) oldCrown.close();
            if (oldSlash != null) oldSlash.close();
        };
        if (RenderSystem.isOnRenderThread()) {
            dispose.run();
        } else {
            RenderSystem.recordRenderCall(dispose::run);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        WAVES.clear();
        visualLevel = null;
        onShaderReload();
    }

    private static void changeLevel(ClientLevel level) {
        if (visualLevel == level) return;
        visualLevel = level;
        WAVES.clear();
        onShaderReload();
    }

    private record ObjVert(float[] pos, int[] col, float[] uv, float[] normal) { }
    private record ShockMeshes(VertexBuffer crown, VertexBuffer slash) { }
}
