package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.*;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import java.util.*;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.network.CrimsonGardenMessages.*;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.*;

/** 单核心吞噬网络。地面贴合碰撞面，所有黑红闪光均为受深度遮挡的世界几何。 */
@Mod.EventBusSubscriber(modid=FantasyDesire.MODID,value=Dist.CLIENT)
public final class CrimsonGardenRenderer {
    private static final Map<UUID,Snapshot> SESSIONS=new HashMap<>();
    private static final Map<UUID,Surface> SURFACES=new HashMap<>();
    private static final List<Pulse> PULSES=new ArrayList<>();
    private static final MultiBufferSource.BufferSource BUFFERS=MultiBufferSource.immediate(new BufferBuilder(524288));
    private static ClientLevel currentLevel;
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
        if(currentLevel!=level) {SESSIONS.clear();SURFACES.clear();PULSES.clear();currentLevel=level;}
    }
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
    @SubscribeEvent public static void render(RenderLevelStageEvent e) {
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES||ShaderPackCompat.isRenderingShadowPass()
                ||!FDShaderHandler.isCrimsonGardenShaderLoaded())return;
        changeLevel(Minecraft.getInstance().level);if(currentLevel==null)return;
        double now=currentLevel.getGameTime()+e.getPartialTick();Vec3 camera=e.getCamera().getPosition();
        List<Snapshot> visible=SESSIONS.values().stream().filter(s->now<stop(s)+40&&camera.distanceToSqr(s.center())<=128*128)
                .sorted(Comparator.comparingDouble(s->s.center().distanceToSqr(camera))).limit(8).toList();
        int budget=560000/Math.max(1,visible.size());
        try(ShaderRenderScope ignored=new ShaderRenderScope()) {
            for(Snapshot s:visible) {
                boolean detailed=visible.size()<=2&&camera.distanceToSqr(s.center())<48*48;
                Surface surface=SURFACES.get(s.castId());
                if(surface==null||now-surface.built>=80||surface.detailed!=detailed||!surface.nodes.equals(s.nodes())) {
                    surface=new Surface(s,currentLevel.getGameTime(),detailed);SURFACES.put(s.castId(),surface);
                }
                Matrix4f matrix=new Matrix4f(e.getPoseStack().last().pose()).translate((float)(s.center().x-camera.x),
                        (float)(s.center().y-camera.y),(float)(s.center().z-camera.z));
                double finale=s.phase()==Snapshot.ACTIVE?-1:now-s.stopTick();
                float opacity=s.phase()==Snapshot.CANCELLED?(float)(1-Mth.clamp(finale/10,0,1)):1;
                CrimsonGardenGeometry.Builder dynamic=new CrimsonGardenGeometry.Builder();
                // 先预留链接、汇流与爆发，再分配地面和次要分支的顶点。
                for(Tether t:s.tethers()) {
                    var entity=currentLevel.getEntity(t.id());
                    Vec3 target=entity!=null&&entity.getUUID().equals(t.uuid())?entity.getPosition(e.getPartialTick()):t.position();
                    Node n=s.nodes().get(t.node());dynamic.node(t.node());
                    CrimsonGardenGeometry.networkTether(dynamic,CrimsonGardenGeometry.point(n.position()).add(0,.15,0),
                            local(target.add(0,t.height()*.45,0),s),t.width(),now-t.start(),detailed);
                }
                if(s.phase()==Snapshot.FINISHED) {
                    CrimsonGardenGeometry.gathering(dynamic,s.nodes(),finale,detailed);
                    CrimsonGardenGeometry.rupture(dynamic,finale,s.shape().reach(),detailed);
                }
                for(Pulse p:PULSES)if(p.castId().equals(s.castId())&&p.mode()==Pulse.GROW) {
                    double age=now-p.tick();if(age>=0&&age<24)
                        CrimsonGardenGeometry.soul(dynamic,local(p.position(),s),local(p.destination(),s),age,p.revision());
                }
                var moving=dynamic.finish();
                int remaining=budget-moving.vertices()-surface.center.vertices();
                if(surface.ground.vertices()<=remaining) {
                    draw(matrix,surface.ground,s,now,opacity);remaining-=surface.ground.vertices();
                }
                draw(matrix,surface.center,s,now,opacity);draw(matrix,moving,s,now,opacity);
                for(var mesh:surface.branches)if(mesh.vertices()<=remaining) {
                    draw(matrix,mesh,s,now,opacity);remaining-=mesh.vertices();
                }
            }
        }
    }
    private static CrimsonGardenGeometry.P local(Vec3 p,Snapshot s) {
        Vec3 d=p.subtract(s.center());return new CrimsonGardenGeometry.P(d.x,d.y,d.z);
    }
    private static void draw(Matrix4f matrix,CrimsonGardenGeometry.Mesh mesh,Snapshot s,double now,float opacity) {
        if(mesh.vertices()==0||opacity<=0)return;
        ShaderInstance shader=FDShaderHandler.getCrimsonGardenShader();if(shader==null)return;
        shader.safeGetUniform("FieldMat").set(matrix);
        shader.safeGetUniform("TimeSeconds").set((float)((now-s.start())/20));
        shader.safeGetUniform("Radius").set(s.radius());
        shader.safeGetUniform("BranchRadius").set((float)s.shape().branchRadius());
        shader.safeGetUniform("BandWidth").set((float)s.shape().bandWidth());
        shader.safeGetUniform("HalfHeight").set(s.height());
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
        float[] x=new float[25],y=new float[25],z=new float[25],stages=new float[25],ages=new float[25],parents=new float[25];
        for(Node n:s.nodes()) {
            int i=n.id();x[i]=(float)n.position().x();y[i]=(float)n.position().y();z[i]=(float)n.position().z();
            stages[i]=n.stage();ages[i]=(float)(now-n.birth());parents[i]=n.parent();
        }
        shader.safeGetUniform("NodeX").set(x);shader.safeGetUniform("NodeY").set(y);shader.safeGetUniform("NodeZ").set(z);
        shader.safeGetUniform("NodeStages").set(stages);shader.safeGetUniform("NodeAges").set(ages);
        shader.safeGetUniform("NodeParents").set(parents);
        VertexConsumer b=BUFFERS.getBuffer(GardenType.TYPE);float[] v=mesh.data();
        for(int i=0;i<v.length;i+=9) {
            int color=Float.floatToRawIntBits(v[i+8]);
            b.vertex(v[i],v[i+1],v[i+2]).uv(v[i+6],v[i+7]).color(color>>16&255,color>>8&255,color&255,color>>>24)
                    .normal(v[i+3],v[i+4],v[i+5]).endVertex();
        }
        BUFFERS.endBatch(GardenType.TYPE);
    }
    private static final class Surface {
        final long built;final boolean detailed;final List<Node> nodes;
        final CrimsonGardenGeometry.Mesh ground,center;final List<CrimsonGardenGeometry.Mesh> branches=new ArrayList<>();
        Surface(Snapshot s,long now,boolean detailed) {
            built=now;this.detailed=detailed;nodes=s.nodes();
            ground=CrimsonGardenGeometry.networkGround((x,z)->floor(s,x,z),nodes,s.shape(),detailed?.5:1);
            CrimsonGardenGeometry.Builder b=new CrimsonGardenGeometry.Builder();
            CrimsonGardenGeometry.nodeFlower(b,nodes.get(0),12,-1,false,detailed);center=b.finish();
            for(int i=1;i<nodes.size();i++) {
                b=new CrimsonGardenGeometry.Builder();
                CrimsonGardenGeometry.nodeFlower(b,nodes.get(i),12,-1,false,detailed);branches.add(b.finish());
            }
        }
        private static CrimsonGardenGeometry.P floor(Snapshot s,double x,double z) {
            if(!tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.contains(
                    s.nodes(),s.shape(),new Point(x,0,z)))return null;
            double wx=x+s.center().x,wz=z+s.center().z;
            if(!currentLevel.hasChunkAt(BlockPos.containing(wx,s.center().y,wz)))return null;
            BlockHitResult hit=currentLevel.clip(new ClipContext(new Vec3(wx,s.center().y+s.height()+.1,wz),
                    new Vec3(wx,s.center().y-s.height()-.1,wz),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,null));
            if(hit.getType()!=HitResult.Type.BLOCK||hit.getDirection()!=net.minecraft.core.Direction.UP)return null;
            Vec3 to=hit.getLocation().add(0,.2,0);
            boolean visible=false;
            for(Node n:s.nodes()) {
                Vec3 from=s.center().add(n.position().x(),n.position().y()+.5,n.position().z());
                int steps=(int)Math.ceil(from.distanceTo(to));boolean loaded=true;
                for(int j=0;j<=steps;j++)if(!currentLevel.hasChunkAt(BlockPos.containing(from.lerp(to,j/(double)Math.max(1,steps))))) {loaded=false;break;}
                if(loaded&&currentLevel.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,null))
                        .getType()==HitResult.Type.MISS) {visible=true;break;}
            }
            return visible?new CrimsonGardenGeometry.P(x,hit.getLocation().y-s.center().y+.018,z):null;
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
