package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.*;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.*;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import java.util.*;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.network.CrimsonGardenMessages.*;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.*;

/** 单核心吞噬网络。花庭几何受深度遮挡，终幕另有一次全屏黑红合成。 */
@Mod.EventBusSubscriber(modid=FantasyDesire.MODID,value=Dist.CLIENT)
public final class CrimsonGardenRenderer {
    private static final Map<UUID,Snapshot> SESSIONS=new HashMap<>();
    private static final Map<UUID,Surface> SURFACES=new HashMap<>();
    private static final List<Pulse> PULSES=new ArrayList<>();
    private static final MultiBufferSource.BufferSource BUFFERS=MultiBufferSource.immediate(new BufferBuilder(524288));
    private static ClientLevel currentLevel;
    private record Filter(float age,float strength,float x,float y,float radius) { }
    private static Filter pendingFilter;
    private static VertexBuffer screenQuad;
    private static RenderTarget sceneCopy;
    private static RenderTarget blockDepthCopy,sceneDepthCopy;
    private static boolean blockDepthReady;
    private static final CrimsonGardenGeometry.Mesh EMPTY_MESH=new CrimsonGardenGeometry.Mesh(new float[0]);
    private static final long SURFACE_BUDGET_NS=2_000_000; // 所有可见庭院共享，每帧最多约 2 ms 的缓存维护。
    private CrimsonGardenRenderer() { }
    public static void accept(Snapshot m) {
        ClientLevel level=Minecraft.getInstance().level;changeLevel(level);
        if(level==null||!m.dimension().equals(level.dimension().location())||m.start()>level.getGameTime()+40
                ||level.getGameTime()>=m.hardEnd()+80)return;
        Snapshot old=SESSIONS.get(m.owner());
        if(old!=null&&!m.newerThan(old))return;
        if(old!=null&&!old.castId().equals(m.castId())) {
            SURFACES.remove(old.castId());PULSES.removeIf(p->p.castId().equals(old.castId()));
        }
        if(SESSIONS.size()>=128&&!SESSIONS.containsKey(m.owner()))return;
        SESSIONS.put(m.owner(),m);
        if(m.phase()==Snapshot.CANCELLED)PULSES.removeIf(p->p.castId().equals(m.castId()));
    }
    public static void accept(Pulse m) {
        ClientLevel level=Minecraft.getInstance().level;changeLevel(level);
        if(level==null||!m.dimension().equals(level.dimension().location())||m.tick()>level.getGameTime()+40
                ||level.getGameTime()>=m.tick()+24)return;
        Snapshot s=SESSIONS.get(m.owner());
        if(s==null||!s.castId().equals(m.castId())||s.phase()==Snapshot.CANCELLED
                ||s.phase()==Snapshot.FINISHED&&m.mode()!=Pulse.FINALE)return;
        if(PULSES.stream().anyMatch(p->p.castId().equals(m.castId())&&p.revision()==m.revision()))return;
        if(PULSES.size()>=128)PULSES.remove(0);PULSES.add(m);
    }
    private static void changeLevel(ClientLevel level) {
        if(currentLevel!=level) {
            SESSIONS.clear();SURFACES.clear();PULSES.clear();currentLevel=level;pendingFilter=null;
            VertexBuffer old=screenQuad;screenQuad=null;
            if(old!=null) {if(RenderSystem.isOnRenderThread())old.close();else RenderSystem.recordRenderCall(old::close);}
            releaseSceneCopy();
            releaseGroundTargets();
        }
    }
    private static void releaseSceneCopy() {
        RenderTarget old=sceneCopy;sceneCopy=null;
        if(old!=null) {if(RenderSystem.isOnRenderThread())old.destroyBuffers();else RenderSystem.recordRenderCall(old::destroyBuffers);}
    }
    private static void releaseGroundTargets() {
        RenderTarget a=blockDepthCopy,b=sceneDepthCopy;blockDepthCopy=null;sceneDepthCopy=null;blockDepthReady=false;
        Runnable close=()->{if(a!=null)a.destroyBuffers();if(b!=null)b.destroyBuffers();};
        if(RenderSystem.isOnRenderThread())close.run();else RenderSystem.recordRenderCall(close::run);
    }
    public static void onShaderReload() {pendingFilter=null;releaseSceneCopy();releaseGroundTargets();}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e) {changeLevel(null);}
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e) {
        if(e.phase!=TickEvent.Phase.END)return;
        changeLevel(Minecraft.getInstance().level);if(currentLevel==null)return;
        long now=currentLevel.getGameTime();
        // 保留终态墓碑到硬截止之后，避免迟到的旧 ACTIVE 消息复活已结束的网络。
        SESSIONS.values().removeIf(s->now>=s.hardEnd()+80);
        Set<UUID> live=new HashSet<>();
        for(Snapshot s:SESSIONS.values())if(now<stop(s)+40)live.add(s.castId());
        SURFACES.keySet().retainAll(live);PULSES.removeIf(p->now>=p.tick()+24);
    }
    private static long stop(Snapshot s) {return s.phase()==Snapshot.ACTIVE?s.end():s.stopTick();}
    private static List<Snapshot> visible(double now,Vec3 camera) {
        return SESSIONS.values().stream().filter(s->now<stop(s)+40&&camera.distanceToSqr(s.center())<=128*128)
                .sorted(Comparator.comparingDouble(s->s.center().distanceToSqr(camera))).limit(8).toList();
    }
    /** 与 FrostField 相同的块深度投影，跨越高度变化和墙面，不需要地形采样重建。 */
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.HIGH)
    public static void ground(RenderLevelStageEvent e) {
        if(ShaderPackCompat.isRenderingShadowPass())return;
        var stage=e.getStage();
        if(stage!=RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS&&stage!=RenderLevelStageEvent.Stage.AFTER_ENTITIES
                &&stage!=RenderLevelStageEvent.Stage.AFTER_LEVEL)return;
        if(stage==RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS)blockDepthReady=false;
        if(!FDShaderHandler.isCrimsonGroundShaderLoaded())return;
        Minecraft mc=Minecraft.getInstance();changeLevel(mc.level);if(currentLevel==null)return;
        double now=currentLevel.getGameTime()+e.getPartialTick();Vec3 camera=e.getCamera().getPosition();
        List<Snapshot> fields=visible(now,camera);if(fields.isEmpty())return;
        boolean pack=ShaderPackCompat.isShaderPackInUse();
        if(stage!=RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS
                &&(!blockDepthReady||stage!=(pack?RenderLevelStageEvent.Stage.AFTER_LEVEL:RenderLevelStageEvent.Stage.AFTER_ENTITIES)))return;
        try(ShaderRenderScope ignored=new ShaderRenderScope()) {
            RenderTarget main=mc.getMainRenderTarget();
            if(stage==RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) {
                blockDepthCopy=ensureDepth(blockDepthCopy,main);blockDepthCopy.copyDepthFrom(main);blockDepthReady=true;return;
            }
            sceneDepthCopy=ensureDepth(sceneDepthCopy,main);sceneDepthCopy.copyDepthFrom(main);main.bindWrite(true);
            Matrix4f inverse=new Matrix4f(e.getProjectionMatrix()).mul(new Matrix4f(
                    new Matrix3f(RenderSystem.getInverseViewRotationMatrix()).invert())).invert();
            RenderSystem.disableDepthTest();RenderSystem.depthMask(false);RenderSystem.disableCull();
            RenderSystem.enableBlend();RenderSystem.blendFuncSeparate(
                    com.mojang.blaze3d.platform.GlStateManager.SourceFactor.ONE,
                    com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    com.mojang.blaze3d.platform.GlStateManager.SourceFactor.ZERO,
                    com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE);
            for(Snapshot s:fields) {
                ShaderInstance shader=FDShaderHandler.getCrimsonGroundShader();if(shader==null)break;
                float opacity=s.phase()==Snapshot.CANCELLED?(float)(1-Mth.clamp((now-s.stopTick())/10,0,1)):1;
                configure(shader,s,now,opacity);
                Vec3 relative=s.center().subtract(camera);
                shader.safeGetUniform("FieldCenter").set((float)relative.x,(float)relative.y,(float)relative.z);
                shader.safeGetUniform("InvViewProj").set(inverse);
                shader.safeGetUniform("DepthUvScale").set((float)main.viewWidth/main.width,(float)main.viewHeight/main.height);
                shader.setSampler("DepthSampler",sceneDepthCopy.getDepthTextureId());
                shader.setSampler("BlockDepthSampler",blockDepthCopy.getDepthTextureId());
                bindScreen();shader.apply();try {screenQuad.draw();}finally {shader.clear();}
            }
            blockDepthReady=false;
        }
    }
    private static RenderTarget ensureDepth(RenderTarget target,RenderTarget main) {
        if(target==null||target.isStencilEnabled()!=main.isStencilEnabled()) {
            if(target!=null)target.destroyBuffers();target=new TextureTarget(main.width,main.height,true,Minecraft.ON_OSX);
            if(main.isStencilEnabled())target.enableStencil();
        } else if(target.width!=main.width||target.height!=main.height)target.resize(main.width,main.height,Minecraft.ON_OSX);
        return target;
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent e) {
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES||ShaderPackCompat.isRenderingShadowPass())return;
        pendingFilter=null;
        if(!FDShaderHandler.isCrimsonGardenShaderLoaded())return;
        changeLevel(Minecraft.getInstance().level);if(currentLevel==null)return;
        double now=currentLevel.getGameTime()+e.getPartialTick();Vec3 camera=e.getCamera().getPosition();
        List<Snapshot> visible=visible(now,camera);
        if(visible.isEmpty())return;
        int budget=560000/visible.size();
        try(ShaderRenderScope ignored=new ShaderRenderScope()) {
            for(Snapshot s:visible) {
                boolean detailed=visible.size()<=2&&camera.distanceToSqr(s.center())<48*48;
                Surface surface=SURFACES.get(s.castId());
                if(surface==null) {surface=new Surface();SURFACES.put(s.castId(),surface);}
                surface.update(s,currentLevel.getGameTime(),detailed);
                surface.advance(System.nanoTime()+SURFACE_BUDGET_NS/Math.max(1,visible.size()));
                Matrix4f matrix=new Matrix4f(e.getPoseStack().last().pose()).translate((float)(s.center().x-camera.x),
                        (float)(s.center().y-camera.y),(float)(s.center().z-camera.z));
                double finale=s.phase()==Snapshot.ACTIVE?-1:now-s.stopTick();
                if(s.phase()==Snapshot.FINISHED&&finale>=0&&finale<40) {
                    float strength=(float)(1-Mth.clamp((camera.distanceTo(s.center())-24)/40,0,1));
                    if(pendingFilter==null||strength>pendingFilter.strength()) {
                        var crown=CrimsonGardenGeometry.nodeCrown(s.nodes().get(0));
                        Vector4f clip=new Vector4f((float)crown.x(),(float)crown.y(),(float)crown.z(),1).mul(matrix).mul(e.getProjectionMatrix());
                        float x=clip.w>.01?Mth.clamp(clip.x/clip.w*.5F+.5F,.05F,.95F):.5F;
                        float y=clip.w>.01?Mth.clamp(clip.y/clip.w*.5F+.5F,.05F,.95F):.5F;
                        double extent=CrimsonGardenState.radius(s.nodes().get(0),s.shape());
                        float radius=Mth.clamp((float)(extent*e.getProjectionMatrix().m11()/Math.max(.1,clip.w)*.5),.08F,2.5F);
                        pendingFilter=new Filter((float)finale,strength,x,y,radius);
                    }
                }
                float opacity=s.phase()==Snapshot.CANCELLED?(float)(1-Mth.clamp(finale/10,0,1)):1;
                CrimsonGardenGeometry.Builder dynamic=new CrimsonGardenGeometry.Builder();
                dynamic.camera(local(camera,s));
                // 先预留中心、链接、汇流与爆发，再分配次要分支的顶点。
                for(Tether t:s.tethers()) {
                    var entity=currentLevel.getEntity(t.id());
                    Vec3 target=entity!=null&&entity.getUUID().equals(t.uuid())?entity.getPosition(e.getPartialTick()):t.position();
                    Node n=s.nodes().get(t.node());dynamic.node(t.node());
                    CrimsonGardenGeometry.networkTether(dynamic,CrimsonGardenGeometry.point(n.position()).add(0,.15,0),
                            local(target.add(0,t.height()*.45,0),s),t.width(),now-t.start(),detailed);
                }
                if(s.phase()==Snapshot.FINISHED) {
                    CrimsonGardenGeometry.gathering(dynamic,s.nodes(),finale,detailed);
                    CrimsonGardenGeometry.rupture(dynamic,s.nodes(),s.shape(),finale,detailed);
                }
                for(Pulse p:PULSES)if(p.castId().equals(s.castId())&&p.mode()==Pulse.GROW) {
                    double age=now-p.tick();if(age>=0&&age<24)
                        CrimsonGardenGeometry.soul(dynamic,local(p.position(),s),local(p.destination(),s),age,p.revision());
                }
                var moving=dynamic.finish();
                int remaining=budget-moving.vertices()-surface.center.vertices();
                draw(matrix,surface.center,s,now,opacity);draw(matrix,moving,s,now,opacity);
                for(var mesh:surface.branches)if(mesh.vertices()<=remaining) {
                    draw(matrix,mesh,s,now,opacity);remaining-=mesh.vertices();
                }
            }
        }
    }
    /** 参照无星之夜黑白闪：复制完整场景后进行黑红正负片合成。 */
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void filter(RenderLevelStageEvent e) {
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL||ShaderPackCompat.isRenderingShadowPass())return;
        Filter f=pendingFilter;pendingFilter=null;
        if(f==null||f.strength()<=0||!FDShaderHandler.isCrimsonFinaleShaderLoaded())return;
        Minecraft mc=Minecraft.getInstance();
        if(mc.level!=currentLevel)return;
        try(ShaderRenderScope ignored=new ShaderRenderScope()) {
            RenderTarget main=mc.getMainRenderTarget();RenderSystem.disableScissor();
            if(sceneCopy==null)sceneCopy=new TextureTarget(main.width,main.height,false,Minecraft.ON_OSX);
            else if(sceneCopy.width!=main.width||sceneCopy.height!=main.height)sceneCopy.resize(main.width,main.height,Minecraft.ON_OSX);
            // 输入、输出附件始终独立，按实际主目标分辨率复制，禁止附件反馈。
            com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER,main.frameBufferId);
            com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER,sceneCopy.frameBufferId);
            org.lwjgl.opengl.GL30.glBlitFramebuffer(0,0,main.width,main.height,0,0,main.width,main.height,
                    org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT,org.lwjgl.opengl.GL11.GL_NEAREST);
            main.bindWrite(true);
            RenderSystem.disableDepthTest();RenderSystem.depthMask(false);RenderSystem.disableCull();
            // 显式替换合成，避免依赖世界 RenderType 留下的 BlendMode 缓存。
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(com.mojang.blaze3d.platform.GlStateManager.SourceFactor.ONE,
                    com.mojang.blaze3d.platform.GlStateManager.DestFactor.ZERO,
                    com.mojang.blaze3d.platform.GlStateManager.SourceFactor.ONE,
                    com.mojang.blaze3d.platform.GlStateManager.DestFactor.ZERO);
            ShaderInstance shader=FDShaderHandler.getCrimsonFinaleShader();
            shader.setSampler("SceneSampler",sceneCopy.getColorTextureId());
            shader.safeGetUniform("FinaleAge").set(f.age());shader.safeGetUniform("Strength").set(f.strength());
            shader.safeGetUniform("Focus").set(f.x(),f.y());
            shader.safeGetUniform("ShockRadius").set(f.radius());
            shader.safeGetUniform("ScreenSize").set((float)mc.getMainRenderTarget().width,(float)mc.getMainRenderTarget().height);
            bindScreen();
            shader.apply();
            try {screenQuad.draw();}finally {shader.clear();}
        }
    }
    private static void bindScreen() {
            if(screenQuad==null) {
                BufferBuilder b=new BufferBuilder(256);b.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX);
                b.vertex(-1,-1,0).uv(0,0).endVertex();b.vertex(1,-1,0).uv(1,0).endVertex();
                b.vertex(1,1,0).uv(1,1).endVertex();b.vertex(-1,1,0).uv(0,1).endVertex();
                screenQuad=new VertexBuffer(VertexBuffer.Usage.STATIC);screenQuad.bind();screenQuad.upload(b.end());
            } else screenQuad.bind();
    }
    private static CrimsonGardenGeometry.P local(Vec3 p,Snapshot s) {
        Vec3 d=p.subtract(s.center());return new CrimsonGardenGeometry.P(d.x,d.y,d.z);
    }
    private static void draw(Matrix4f matrix,CrimsonGardenGeometry.Mesh mesh,Snapshot s,double now,float opacity) {
        if(mesh.vertices()==0||opacity<=0)return;
        ShaderInstance shader=FDShaderHandler.getCrimsonGardenShader();if(shader==null)return;
        shader.safeGetUniform("FieldMat").set(matrix);
        configure(shader,s,now,opacity);
        VertexConsumer b=BUFFERS.getBuffer(GardenType.TYPE);float[] v=mesh.data();
        for(int i=0;i<v.length;i+=9) {
            int color=Float.floatToRawIntBits(v[i+8]);
            b.vertex(v[i],v[i+1],v[i+2]).uv(v[i+6],v[i+7]).color(color>>16&255,color>>8&255,color&255,color>>>24)
                    .normal(v[i+3],v[i+4],v[i+5]).endVertex();
        }
        BUFFERS.endBatch(GardenType.TYPE);
    }
    private static void configure(ShaderInstance shader,Snapshot s,double now,float opacity) {
        var crown=CrimsonGardenGeometry.nodeCrown(s.nodes().get(0));
        shader.safeGetUniform("Crown").set((float)crown.x(),(float)crown.y(),(float)crown.z());
        shader.safeGetUniform("TimeSeconds").set((float)((now-s.start())/20));
        shader.safeGetUniform("Radius").set(s.radius());
        shader.safeGetUniform("GrowthStep").set((float)s.shape().growth());
        shader.safeGetUniform("CaptureScale").set((float)s.shape().captureScale());
        shader.safeGetUniform("CenterRangeScale").set((float)CrimsonGardenState.CENTER_RANGE_SCALE);
        shader.safeGetUniform("NodeCount").set((float)s.nodes().size());
        shader.safeGetUniform("Reveal").set((float)Mth.clamp((now-s.start())/(s.activeStart()-s.start()),0,1));
        shader.safeGetUniform("Opacity").set(opacity);shader.safeGetUniform("Charge").set(s.charge());
        shader.safeGetUniform("FinaleAge").set(s.phase()==Snapshot.ACTIVE?-1:(float)(now-s.stopTick()));
        shader.safeGetUniform("Cancelled").set(s.phase()==Snapshot.CANCELLED?1F:0F);
        shader.safeGetUniform("PulseSeconds").set(s.pulseInterval()/20F);
        float growthAge=1000;
        for(Pulse p:PULSES)if(p.castId().equals(s.castId())&&p.mode()==Pulse.GROW)
            growthAge=Math.min(growthAge,(float)Math.max(0,now-p.tick()));
        shader.safeGetUniform("GrowthAge").set(growthAge);
        float[] x=new float[25],y=new float[25],z=new float[25],stages=new float[25],ages=new float[25],parents=new float[25],seeds=new float[25];
        for(Node n:s.nodes()) {
            int i=n.id();x[i]=(float)n.position().x();y[i]=(float)n.position().y();z[i]=(float)n.position().z();
            stages[i]=n.stage();ages[i]=(float)(now-n.birth());parents[i]=n.parent();
            seeds[i]=(float)CrimsonGardenGeometry.nodeSeed(n);
        }
        shader.safeGetUniform("NodeX").set(x);shader.safeGetUniform("NodeY").set(y);shader.safeGetUniform("NodeZ").set(z);
        shader.safeGetUniform("NodeStages").set(stages);shader.safeGetUniform("NodeAges").set(ages);
        shader.safeGetUniform("NodeParents").set(parents);
        shader.safeGetUniform("NodeSeeds").set(seeds);
    }
    /** 仅缓存花体和空间根须；地形覆盖始终由深度投影完成。 */
    private static final class Surface {
        boolean detailed;
        List<Node> nodes=List.of();
        final List<Node> flowerNodes=new ArrayList<>();
        CrimsonGardenGeometry.Mesh center=EMPTY_MESH;
        final List<CrimsonGardenGeometry.Mesh> branches=new ArrayList<>();
        void update(Snapshot s,long now,boolean detail) {
            if(nodes.isEmpty()||detailed!=detail) {flowerNodes.clear();branches.clear();center=EMPTY_MESH;}
            detailed=detail;nodes=s.nodes();
        }
        void advance(long deadline) {
            for(int i=0;i<nodes.size()&&System.nanoTime()<deadline;i++) {
                Node n=nodes.get(i);
                if(i<flowerNodes.size()&&flowerNodes.get(i).equals(n))continue;
                CrimsonGardenGeometry.Builder b=new CrimsonGardenGeometry.Builder();
                CrimsonGardenGeometry.nodeFlower(b,n,12,-1,false,detailed);
                if(i>0)CrimsonGardenGeometry.networkRoot(b,n,nodes.get(n.parent()),detailed);
                if(i==0)center=b.finish();
                else if(i-1<branches.size())branches.set(i-1,b.finish());else branches.add(b.finish());
                if(i<flowerNodes.size())flowerNodes.set(i,n);else flowerNodes.add(n);
            }
        }
    }
    private static final class GardenType extends RenderStateShard {
        private static final TransparencyStateShard ENERGY=new TransparencyStateShard("garden_energy",()->{
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(com.mojang.blaze3d.platform.GlStateManager.SourceFactor.ONE,
                    com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    com.mojang.blaze3d.platform.GlStateManager.SourceFactor.ZERO,
                    com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE);
        },()->{RenderSystem.disableBlend();RenderSystem.defaultBlendFunc();});
        private static final RenderType TYPE=RenderType.create("fd_crimson_garden_energy",
                DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL,VertexFormat.Mode.TRIANGLES,524288,false,false,
                RenderType.CompositeState.builder().setShaderState(new ShaderStateShard(FDShaderHandler::getCrimsonGardenShader))
                        .setTransparencyState(ENERGY).setCullState(CULL).setDepthTestState(LEQUAL_DEPTH_TEST)
                        .setWriteMaskState(COLOR_WRITE).createCompositeState(false));
        private GardenType(){super("fd_crimson_garden_energy",()->{},()->{});}
    }
}
