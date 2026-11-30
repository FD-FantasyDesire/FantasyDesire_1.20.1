package tennouboshiuzume.mods.FantasyDesire.client.renderer;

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
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.mixin.client.BlendModeAccessor;
import tennouboshiuzume.mods.FantasyDesire.network.TwinBladeMessages;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.twinblade.TwinBladeMirror;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 双子核心超 SA「调和程式 · 天体冲突（Celestial Clash）」轻量零拷贝 VBO 渲染器：
 * <ul>
 *   <li>{@code fd_twin_sky}：周围 32 格玩家可见的《Jade 之影：众星》宇宙星海与 Sirius/Orion 双星画圈碰撞天空盒（硬件 Early-Z 远平面裁切，零离屏拷贝）；</li>
 *   <li>{@code fd_twin_celestial}：统一预乘混合驱动三维双星共轨星仪、4 枚众星节点、
 *       沿真实挥砍平面相向碰撞的三维双新月剑气、向心引力坍缩视界、三维倾斜赤道日冕冲击盘与菲涅尔星冕球壳；</li>
 *   <li>{@code fd_twin_duel}：16 拷贝轻量参数化双星相向引力牵引流、众星馈能丝与奇点夫琅禾费星针。</li>
 * </ul>
 */
public final class TwinBladeDuelVisuals {
    private static final int SKY_BATCH_COPIES = 86;
    private static final int STREAM_BATCH_COPIES = 104;
    private static final int STAR_BATCH_COPIES = 3;

    private static final ResourceLocation NEBULA_TEX =
            FantasyDesire.prefix("textures/vfx/twinblade/celestial_sky_nebula.png");
    private static final ResourceLocation CORONA_TEX =
            FantasyDesire.prefix("textures/vfx/twinblade/celestial_corona.png");
    private static final ResourceLocation BLADE_ARC_TEX =
            FantasyDesire.prefix("textures/vfx/twinblade/binary_blade_arc.png");
    private static final ResourceLocation STAR_TEX =
            FantasyDesire.prefix("textures/vfx/twinblade/constellation_star.png");
    private static final ResourceLocation CELESTIAL_OBJ =
            FantasyDesire.prefix("models/vfx/twinblade/celestial_clash.obj");

    private static CelestialMeshes objMeshes;
    private static VertexBuffer skyBatchVbo;
    private static VertexBuffer streamBatchVbo;
    private static VertexBuffer starBatchVbo;
    private static boolean meshLoadFailed;
    private static boolean texturesPrepared;
    private static DeferredFrame pendingShaderPackFrame;

    private TwinBladeDuelVisuals() { }

    record SkyDraw(
            Vec3 arenaDir,
            float timeSeconds,
            float skyStrength,
            float charge,
            float collideElapsedSec,
            float seed) { }

    record SessionDraw(
            Vec3 centerRel,
            Vec3 ownerRel,
            Vec3 duelAxis,
            float timeSeconds,
            float charge,
            float strength,
            float seed) { }

    record PulseDraw(
            int mode,
            Vec3 centerRel,
            Vec3 originRel,
            Vec3 duelAxis,
            float timeSeconds,
            float ageTicks,
            float rollRadians,
            float strength,
            float radius,
            float seed) { }

    private record DeferredFrame(
            ClientLevel level,
            Matrix4f view,
            Matrix4f projection,
            SkyDraw sky,
            List<SessionDraw> sessions,
            List<PulseDraw> pulses) { }

    private record ObjVert(float[] pos, int[] col, float[] uv, float[] normal) { }

    private record CelestialMeshes(
            VertexBuffer astrolabe,
            VertexBuffer clashCrescents,
            VertexBuffer burstCelestial) {
        void closeAll() {
            astrolabe.close();
            clashCrescents.close();
            burstCelestial.close();
        }
    }

    static Vec3 computeDuelAxis(Vec3 centerRel, Vec3 originRel) {
        Vec3 diff = centerRel.subtract(originRel);
        double lenSq = diff.lengthSqr();
        if (!Double.isFinite(lenSq) || lenSq < 1.0E-6D) {
            return new Vec3(0.0D, 0.0D, 1.0D);
        }
        return diff.scale(1.0D / Math.sqrt(lenSq));
    }

    static float computeSeed(long lowBits, int salt) {
        int h = Long.hashCode(lowBits) ^ (salt * 0x9E3779B9);
        h ^= (h >>> 16);
        return (h & 0x7FFF) / 1024.0F;
    }

    /** 无活动视觉时清空光影延后帧，避免残留旧状态。 */
    static void clearPending() {
        pendingShaderPackFrame = null;
    }

    /**
     * 无光影时在 {@code AFTER_SKY} 紧随原版天空后绘制 32 格苍穹双星领域天空盒，
     * 使地形、实体、水体、玻璃、粒子与原版后半段渲染在 Fast / Fancy / Fabulous 下均保持正确遮挡顺序。
     */
    static void drawSkyAfterVanillaSky(Matrix4f view, Matrix4f projection, SkyDraw sky) {
        if (sky == null || sky.skyStrength <= 0.002F || !FDShaderHandler.isTwinDuelShaderLoaded()) return;
        if (!view.isFinite() || !projection.isFinite()) return;
        ShaderInstance skyShader = FDShaderHandler.getTwinSkyShader();
        if (skyShader == null) return;

        Minecraft mc = Minecraft.getInstance();
        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            mc.getMainRenderTarget().bindWrite(true);
            ensureTextures(mc);
            ensureGeometry(mc.getResourceManager());
            if (skyBatchVbo == null) return;

            int nebulaTexId = mc.getTextureManager().getTexture(NEBULA_TEX).getId();
            int bladeArcTexId = mc.getTextureManager().getTexture(BLADE_ARC_TEX).getId();
            int starTexId = mc.getTextureManager().getTexture(STAR_TEX).getId();

            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            try {
                renderSkyPass(skyShader, view, projection, sky, nebulaTexId, bladeArcTexId, starTexId);
            } finally {
                VertexBuffer.unbind();
            }
        }
    }

    private static void renderSkyPass(
            ShaderInstance skyShader,
            Matrix4f view,
            Matrix4f projection,
            SkyDraw s,
            int nebulaTexId,
            int bladeArcTexId,
            int starTexId) {
        skyShader.setSampler("NebulaSampler", nebulaTexId);
        skyShader.setSampler("BladeArcSampler", bladeArcTexId);
        skyShader.setSampler("StarSampler", starTexId);
        skyShader.safeGetUniform("ModelViewMat").set(view);
        skyShader.safeGetUniform("ProjMat").set(projection);
        skyShader.safeGetUniform("ArenaDir").set((float) s.arenaDir.x, (float) s.arenaDir.y, (float) s.arenaDir.z);
        skyShader.safeGetUniform("TimeSeconds").set(s.timeSeconds);
        skyShader.safeGetUniform("SkyStrength").set(s.skyStrength);
        skyShader.safeGetUniform("Charge").set(Mth.clamp(s.charge, 0.0F, 1.0F));
        skyShader.safeGetUniform("CollideElapsedSec").set(s.collideElapsedSec);
        skyShader.safeGetUniform("Seed").set(s.seed);
        drawBuffer(skyBatchVbo, skyShader);
    }

    /**
     * 无光影时在 {@code AFTER_ENTITIES} 直接向当前绑定的世界缓冲零拷贝绘制；
     * 开启光影包时暂存轻量参数，在 {@code AFTER_LEVEL} 向最终合成主缓冲零拷贝绘制。
     */
    static void submitOrDefer(
            ClientLevel level,
            Matrix4f view,
            Matrix4f projection,
            SkyDraw sky,
            List<SessionDraw> sessions,
            List<PulseDraw> pulses) {
        pendingShaderPackFrame = null;
        if (!FDShaderHandler.isTwinDuelShaderLoaded()) return;
        if (sky == null && sessions.isEmpty() && pulses.isEmpty()) return;
        if (!view.isFinite() || !projection.isFinite()) return;

        DeferredFrame frame = new DeferredFrame(level, view, projection, sky, sessions, pulses);
        if (ShaderPackCompat.isShaderPackInUse()) {
            pendingShaderPackFrame = frame;
        } else {
            drawFrame(frame, false);
        }
    }

    static void renderDeferredForShaderPack(ClientLevel level) {
        DeferredFrame frame = pendingShaderPackFrame;
        pendingShaderPackFrame = null;
        if (frame == null || frame.level != level || !FDShaderHandler.isTwinDuelShaderLoaded()) return;
        drawFrame(frame, true);
    }

    private static void drawFrame(DeferredFrame frame, boolean bindMainTarget) {
        ShaderInstance skyShader = FDShaderHandler.getTwinSkyShader();
        ShaderInstance celestialShader = FDShaderHandler.getTwinCelestialShader();
        ShaderInstance duelStreamShader = FDShaderHandler.getTwinDuelShader();
        if (celestialShader == null || duelStreamShader == null) return;

        Minecraft mc = Minecraft.getInstance();
        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            if (bindMainTarget) {
                mc.getMainRenderTarget().bindWrite(true);
            }

            ensureTextures(mc);
            ensureGeometry(mc.getResourceManager());
            if (objMeshes == null || streamBatchVbo == null || starBatchVbo == null || skyBatchVbo == null) return;

            int nebulaTexId = mc.getTextureManager().getTexture(NEBULA_TEX).getId();
            int coronaTexId = mc.getTextureManager().getTexture(CORONA_TEX).getId();
            int bladeArcTexId = mc.getTextureManager().getTexture(BLADE_ARC_TEX).getId();
            int starTexId = mc.getTextureManager().getTexture(STAR_TEX).getId();

            List<PulseDraw> clashes = new ArrayList<>();
            List<PulseDraw> bursts = new ArrayList<>();
            for (PulseDraw pulse : frame.pulses) {
                if (!TwinBladeMirror.valid(pulse.centerRel) || !TwinBladeMirror.valid(pulse.originRel)) continue;
                if (pulse.mode == TwinBladeMessages.Pulse.CLASH) clashes.add(pulse);
                else bursts.add(pulse);
            }
            if (bursts.size() > 1) {
                bursts.sort(Comparator.comparingDouble((PulseDraw p) -> p.centerRel.lengthSqr()).reversed());
            }

            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();

            try {
                // 0. 周围 32 格苍穹双星决斗天空盒（仅在光影延后或未于 AFTER_SKY 绘制时借硬件 Early-Z 填充深度 == 1.0 的真实天空像素）
                if (skyShader != null && frame.sky != null && frame.sky.skyStrength > 0.002F) {
                    renderSkyPass(skyShader, frame.view, frame.projection, frame.sky,
                            nebulaTexId, bladeArcTexId, starTexId);
                }

                // 1. 三维立体网格层（星仪+众星 / 三维双新月剑气碰撞 / 三维天体星爆与终幕双巨新月）
                celestialShader.setSampler("CoronaSampler", coronaTexId);
                celestialShader.setSampler("BladeArcSampler", bladeArcTexId);
                celestialShader.setSampler("StarSampler", starTexId);
                celestialShader.safeGetUniform("ModelViewMat").set(frame.view);
                celestialShader.safeGetUniform("ProjMat").set(frame.projection);
                celestialShader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);

                for (SessionDraw s : frame.sessions) {
                    if (!TwinBladeMirror.valid(s.centerRel)) continue;
                    uploadCelestialUniforms(celestialShader, 0, s.centerRel, s.duelAxis,
                            s.timeSeconds, 0.0F, s.charge, s.strength, 0.0F, 1.0F, s.seed);
                    drawBuffer(objMeshes.astrolabe, celestialShader);
                }

                for (PulseDraw c : clashes) {
                    uploadCelestialUniforms(celestialShader, 1, c.centerRel, c.duelAxis,
                            c.timeSeconds, c.ageTicks, c.strength, 1.0F, c.rollRadians, 2.6F, c.seed);
                    drawBuffer(objMeshes.clashCrescents, celestialShader);
                }

                for (PulseDraw b : bursts) {
                    int subMode = (b.mode == TwinBladeMessages.Pulse.FINALE) ? 3 : 2;
                    uploadCelestialUniforms(celestialShader, subMode, b.centerRel, b.duelAxis,
                            b.timeSeconds, b.ageTicks, 1.0F, Math.max(0.35F, b.strength), b.rollRadians, b.radius, b.seed);
                    drawBuffer(objMeshes.burstCelestial, celestialShader);
                }

                // 2. 相向螺旋引力牵引流、众星馈能丝与奇点夫琅禾费星针层
                duelStreamShader.setSampler("BladeArcSampler", bladeArcTexId);
                duelStreamShader.setSampler("StarSampler", starTexId);
                duelStreamShader.safeGetUniform("ModelViewMat").set(frame.view);
                duelStreamShader.safeGetUniform("ProjMat").set(frame.projection);
                duelStreamShader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);

                for (SessionDraw s : frame.sessions) {
                    if (!TwinBladeMirror.valid(s.centerRel) || !TwinBladeMirror.valid(s.ownerRel)) continue;
                    uploadStreamUniforms(duelStreamShader, 1, s.centerRel, s.ownerRel,
                            s.timeSeconds, 0.0F, s.charge, s.strength, 1.0F, 0);
                    drawBuffer(streamBatchVbo, duelStreamShader);
                }

                for (PulseDraw c : clashes) {
                    uploadStreamUniforms(duelStreamShader, 4, c.centerRel, c.originRel,
                            c.timeSeconds, c.ageTicks, c.strength, 1.0F, 2.6F, 0);
                    drawBuffer(streamBatchVbo, duelStreamShader);
                }

                for (PulseDraw b : bursts) {
                    int isFinale = (b.mode == TwinBladeMessages.Pulse.FINALE) ? 1 : 0;
                    uploadStreamUniforms(duelStreamShader, 3, b.centerRel, b.originRel,
                            b.timeSeconds, b.ageTicks, 1.0F, Math.max(0.40F, b.strength), b.radius, isFinale);
                    drawBuffer(starBatchVbo, duelStreamShader);
                }
            } finally {
                VertexBuffer.unbind();
            }
        }
    }

    private static void uploadCelestialUniforms(
            ShaderInstance shader,
            int subMode,
            Vec3 center,
            Vec3 duelAxis,
            float timeSec,
            float ageTicks,
            float charge,
            float strength,
            float rollRad,
            float radius,
            float seed) {
        shader.safeGetUniform("SubMode").set(subMode);
        shader.safeGetUniform("CenterPoint").set((float) center.x, (float) center.y, (float) center.z);
        shader.safeGetUniform("DuelAxis").set((float) duelAxis.x, (float) duelAxis.y, (float) duelAxis.z);
        shader.safeGetUniform("TimeSeconds").set(timeSec);
        shader.safeGetUniform("AgeTicks").set(ageTicks);
        shader.safeGetUniform("Charge").set(Mth.clamp(charge, 0.0F, 1.0F));
        shader.safeGetUniform("Strength").set(strength);
        shader.safeGetUniform("RollRadians").set(rollRad);
        shader.safeGetUniform("Radius").set(radius);
        shader.safeGetUniform("Seed").set(seed);
    }

    private static void uploadStreamUniforms(
            ShaderInstance shader,
            int mode,
            Vec3 center,
            Vec3 origin,
            float timeSec,
            float ageTicks,
            float charge,
            float strength,
            float radius,
            int isFinale) {
        shader.safeGetUniform("Mode").set(mode);
        shader.safeGetUniform("CenterPoint").set((float) center.x, (float) center.y, (float) center.z);
        shader.safeGetUniform("OriginPoint").set((float) origin.x, (float) origin.y, (float) origin.z);
        shader.safeGetUniform("TimeSeconds").set(timeSec);
        shader.safeGetUniform("AgeTicks").set(ageTicks);
        shader.safeGetUniform("Charge").set(Mth.clamp(charge, 0.0F, 1.0F));
        shader.safeGetUniform("Strength").set(strength);
        shader.safeGetUniform("Radius").set(radius);
        shader.safeGetUniform("IsFinale").set(isFinale);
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

    private static void ensureTextures(Minecraft mc) {
        if (texturesPrepared) return;
        mc.getTextureManager().bindForSetup(NEBULA_TEX);
        mc.getTextureManager().bindForSetup(CORONA_TEX);
        mc.getTextureManager().bindForSetup(BLADE_ARC_TEX);
        mc.getTextureManager().bindForSetup(STAR_TEX);
        texturesPrepared = true;
    }

    private static void ensureGeometry(ResourceManager resources) {
        if (skyBatchVbo == null) skyBatchVbo = createUvBatchQuads(SKY_BATCH_COPIES);
        if (streamBatchVbo == null) streamBatchVbo = createColorBatchQuads(STREAM_BATCH_COPIES);
        if (starBatchVbo == null) starBatchVbo = createColorBatchQuads(STAR_BATCH_COPIES);
        if (!meshLoadFailed && objMeshes == null) {
            try {
                objMeshes = loadCelestialObj(resources, CELESTIAL_OBJ);
            } catch (IOException | RuntimeException error) {
                meshLoadFailed = true;
                System.err.println("[FantasyDesire] 双子天体冲突 3D 网格加载失败: " + error.getMessage());
            }
        }
    }

    private static VertexBuffer createUvBatchQuads(int copies) {
        VertexBuffer geometry = new VertexBuffer(VertexBuffer.Usage.STATIC);
        BufferBuilder builder = new BufferBuilder(copies * 6 * 20);
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
        float[][] corners = {
                {-0.5F, -0.5F, 0.0F, 0.0F}, {0.5F, -0.5F, 1.0F, 0.0F}, {0.5F, 0.5F, 1.0F, 1.0F},
                {0.5F, 0.5F, 1.0F, 1.0F}, {-0.5F, 0.5F, 0.0F, 1.0F}, {-0.5F, -0.5F, 0.0F, 0.0F}
        };
        for (int copy = 0; copy < copies; copy++) {
            for (float[] c : corners) {
                builder.vertex(c[0], c[1], 0.0D).uv(c[2], c[3]).endVertex();
            }
        }
        geometry.bind();
        geometry.upload(builder.end());
        VertexBuffer.unbind();
        return geometry;
    }

    private static VertexBuffer createColorBatchQuads(int copies) {
        VertexBuffer geometry = new VertexBuffer(VertexBuffer.Usage.STATIC);
        BufferBuilder builder = new BufferBuilder(copies * 6 * 24);
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR_TEX);
        float[][] corners = {
                {-1, -1, 0, 0}, {1, -1, 1, 0}, {1, 1, 1, 1},
                {1, 1, 1, 1}, {-1, 1, 0, 1}, {-1, -1, 0, 0}
        };
        for (int copy = 0; copy < copies; copy++) {
            for (float[] c : corners) {
                builder.vertex(c[0], c[1], 0.0D).color(255, 255, 255, 255).uv(c[2], c[3]).endVertex();
            }
        }
        geometry.bind();
        geometry.upload(builder.end());
        VertexBuffer.unbind();
        return geometry;
    }

    private static CelestialMeshes loadCelestialObj(ResourceManager resources, ResourceLocation location)
            throws IOException {
        List<float[]> positions = new ArrayList<>();
        List<int[]> colors = new ArrayList<>();
        List<float[]> uvs = new ArrayList<>();
        List<float[]> normals = new ArrayList<>();
        Map<String, List<ObjVert>> groups = new HashMap<>();
        String[] required = {"astrolabe", "clash_crescents", "burst_celestial"};
        for (String name : required) groups.put(name, new ArrayList<>());

        String currentGroup = "";
        try (BufferedReader reader = resources.openAsReader(location)) {
            for (String raw; (raw = reader.readLine()) != null;) {
                String line = raw.split("#", 2)[0].trim();
                if (line.isEmpty()) continue;
                String[] parts = line.split("\\s+");
                switch (parts[0]) {
                    case "v" -> {
                        positions.add(new float[]{
                                Float.parseFloat(parts[1]),
                                Float.parseFloat(parts[2]),
                                Float.parseFloat(parts[3])
                        });
                        if (parts.length >= 7) {
                            int r = Math.round(Mth.clamp(Float.parseFloat(parts[4]), 0.0F, 1.0F) * 255.0F);
                            int g = Math.round(Mth.clamp(Float.parseFloat(parts[5]), 0.0F, 1.0F) * 255.0F);
                            int b = Math.round(Mth.clamp(Float.parseFloat(parts[6]), 0.0F, 1.0F) * 255.0F);
                            int a = parts.length >= 8
                                    ? Math.round(Mth.clamp(Float.parseFloat(parts[7]), 0.0F, 1.0F) * 255.0F)
                                    : 255;
                            colors.add(new int[]{r, g, b, a});
                        } else {
                            colors.add(new int[]{255, 255, 255, 255});
                        }
                    }
                    case "vt" -> uvs.add(new float[]{
                            Float.parseFloat(parts[1]),
                            1.0F - Float.parseFloat(parts[2])
                    });
                    case "vn" -> normals.add(new float[]{
                            Float.parseFloat(parts[1]),
                            Float.parseFloat(parts[2]),
                            Float.parseFloat(parts[3])
                    });
                    case "g", "o" -> currentGroup = parts.length > 1 ? parts[1] : "";
                    case "f" -> {
                        List<ObjVert> target = groups.get(currentGroup);
                        if (target == null) continue;
                        if (parts.length != 4) throw new IOException("celestial_clash.obj 面片必须为三角形");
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

        for (String name : required) {
            if (groups.get(name).isEmpty()) {
                throw new IOException("celestial_clash.obj 缺少必要子模型组: " + name);
            }
        }

        List<VertexBuffer> allocated = new ArrayList<>();
        try {
            VertexBuffer b0 = uploadObjVerts(groups.get("astrolabe")); allocated.add(b0);
            VertexBuffer b1 = uploadObjVerts(groups.get("clash_crescents")); allocated.add(b1);
            VertexBuffer b2 = uploadObjVerts(groups.get("burst_celestial")); allocated.add(b2);
            return new CelestialMeshes(b0, b1, b2);
        } catch (RuntimeException error) {
            for (VertexBuffer vbo : allocated) vbo.close();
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
        pendingShaderPackFrame = null;
        texturesPrepared = false;
        meshLoadFailed = false;
        CelestialMeshes oldMeshes = objMeshes;
        VertexBuffer oldSky = skyBatchVbo;
        VertexBuffer oldStream = streamBatchVbo;
        VertexBuffer oldStar = starBatchVbo;
        objMeshes = null;
        skyBatchVbo = null;
        streamBatchVbo = null;
        starBatchVbo = null;
        Runnable dispose = () -> {
            if (oldMeshes != null) oldMeshes.closeAll();
            if (oldSky != null) oldSky.close();
            if (oldStream != null) oldStream.close();
            if (oldStar != null) oldStar.close();
        };
        if (RenderSystem.isOnRenderThread()) {
            dispose.run();
        } else {
            RenderSystem.recordRenderCall(dispose::run);
        }
    }
}
