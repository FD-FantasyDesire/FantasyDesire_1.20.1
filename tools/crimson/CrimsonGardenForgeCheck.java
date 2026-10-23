package tennouboshiuzume.mods.FantasyDesire.diagnostics;

import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.CameraType;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.effect.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod;
import mods.flammpfeil.slashblade.ability.SuperSlashArts;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.CrimsonGardenGeometry;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.CrimsonGardenRenderer;
import tennouboshiuzume.mods.FantasyDesire.network.CrimsonGardenMessages.Snapshot;
import tennouboshiuzume.mods.FantasyDesire.data.FantasySlashBladeDefinition;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.*;
import tennouboshiuzume.mods.FantasyDesire.utils.*;

/** 隔离存档的隐藏 Forge 验收；仅由临时 init.gradle 加入，完成后普通 clean build。 */
@Mod.EventBusSubscriber(modid="fantasydesire")
public final class CrimsonGardenForgeCheck {
    static boolean loaded,passed=true,reloaded;
    static int ticks,checks;
    static final long START=System.currentTimeMillis();
    static Zombie enemy,attacker,resistant,wall,ally,cancelled,outerFinale,wideFinale;
    static float outerFinaleHealth,wideFinaleHealth;
    static Object original;static ItemStack blade;
    static double beforePool;static float beforeHealth;static long beforeEnd,finaleTick;
    static int beforeNodes;static volatile String capture;static UUID cancelDeath;
    static final Path EVIDENCE=Path.of("../crimson-network-evidence");
    static final List<Double> frameMs=new ArrayList<>();static long frameStart;
    static boolean enabled(){return Boolean.getBoolean("crimson.hiddenHost");}
    static Object get(Object o,String name)throws Exception {Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    static void set(Object o,String name,Object value)throws Exception {Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);f.set(o,value);}
    static Object session(ServerPlayer p)throws Exception {return ((Map<?,?>)getStatic("SESSIONS")).get(p.getUUID());}
    static Object getStatic(String name)throws Exception {Field f=CrimsonGarden.class.getDeclaredField(name);f.setAccessible(true);return f.get(null);}
    static CrimsonGardenState state(Object s)throws Exception{return (CrimsonGardenState)get(s,"state");}
    static CrimsonGardenPool pool(Object s)throws Exception{return (CrimsonGardenPool)get(s,"pool");}
    static void check(boolean ok,String label){checks++;if(!ok)passed=false;System.out.println("[CrimsonNetwork] "+(ok?"PASS ":"FAIL ")+label);}
    static Zombie zombie(ServerPlayer p,double x,double z) {
        Zombie e=EntityType.ZOMBIE.create(p.serverLevel());e.setPos(x,181,z);e.setNoAi(true);e.setPersistenceRequired();
        e.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);e.getAttribute(Attributes.ARMOR).setBaseValue(0);e.setHealth(1000);
        p.serverLevel().addFreshEntity(e);return e;
    }
    static float hit(Zombie target,float amount) {
        target.invulnerableTime=0;float health=target.getHealth();
        target.hurt(target.level().damageSources().mobAttack(attacker),amount);return health-target.getHealth();
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void death(LivingDeathEvent e) {
        if(enabled()&&e.getEntity().getUUID().equals(cancelDeath)) {
            // 模拟较晚取消：即便网络已经登记，也必须由下一 tick 的 committed 标志拒绝。
            e.setCanceled(true);
        }
    }
    @SubscribeEvent public static void client(TickEvent.ClientTickEvent e) {
        if(!enabled()||e.phase!=TickEvent.Phase.END)return;var mc=Minecraft.getInstance();
        if(!loaded&&mc.getOverlay()==null&&mc.screen!=null) {
            loaded=true;mc.options.pauseOnLostFocus=false;mc.options.renderDistance().set(4);mc.options.framerateLimit().set(60);
            mc.setScreen(new TitleScreen());mc.createWorldOpenFlows().loadLevel(mc.screen,"New World");
        }
        if(System.currentTimeMillis()-START>240000){System.out.println("[CrimsonNetwork] TIMEOUT");mc.stop();}
    }
    @SubscribeEvent public static void frame(TickEvent.RenderTickEvent e) {
        if(!enabled())return;
        if(e.phase==TickEvent.Phase.START){frameStart=System.nanoTime();return;}
        if(ticks>50&&ticks<80)frameMs.add((System.nanoTime()-frameStart)/1e6);
        if(capture==null)return;String name=capture;capture=null;
        try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            Files.createDirectories(EVIDENCE);image.writeToFile(EVIDENCE.resolve(name+".png"));
            if(name.equals("gathering-19")||name.equals("cloud-25")) {
                int visible=0;
                for(int y=0;y<image.getHeight()*4/5;y+=2)for(int x=0;x<image.getWidth();x+=2)
                    if((image.getPixelRGBA(x,y)>>16&255)>6)visible++;
                check(visible>100,"全屏滤镜保留场景颜色 "+name+" pixels="+visible);
            }
            System.out.println("[CrimsonNetwork] capture="+name);
        }catch(Exception error){throw new RuntimeException(error);}
    }
    static void camera(ServerPlayer p,CameraType type,String name) {
        p.teleportTo(0,186,18);p.getAbilities().flying=true;p.onUpdateAbilities();p.setYRot(180);p.setXRot(24);
        Minecraft.getInstance().execute(()->{var mc=Minecraft.getInstance();mc.options.hideGui=false;
            mc.options.setCameraType(type);mc.player.setYRot(180);mc.player.setXRot(24);capture=name;});
    }
    /** 使用实际 ClientLevel 的碰撞/视线，比较整庭同步重建与正式分帧缓存。 */
    static void surfacePerformance() throws Exception {
        var mc=Minecraft.getInstance();var level=mc.level;long start=level.getGameTime()-40;
        var flowers=new ArrayList<CrimsonGardenState.Node>();
        flowers.add(new CrimsonGardenState.Node(0,-1,new CrimsonGardenState.Point(0,0,0),2,start));
        for(int i=1;i<9;i++) {
            double a=(i-1)*2.399963,r=16+(i-1)*.6;
            flowers.add(new CrimsonGardenState.Node(i,0,new CrimsonGardenState.Point(Math.cos(a)*r,0,Math.sin(a)*r),2,start+12));
        }
        Vec3 center=new Vec3(0,181,0);var shape=CrimsonGardenState.Shape.defaults();
        long legacyStart=System.nanoTime();
        CrimsonGardenGeometry.networkGround((x,z)-> {
            if(!CrimsonGardenState.contains(flowers,shape,new CrimsonGardenState.Point(x,0,z)))return null;
            var hit=level.clip(new net.minecraft.world.level.ClipContext(center.add(x,4.1,z),center.add(x,-4.1,z),
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,null));
            if(hit.getType()!=HitResult.Type.BLOCK||hit.getDirection()!=net.minecraft.core.Direction.UP)return null;
            for(var n:flowers)if(level.clip(new net.minecraft.world.level.ClipContext(center.add(n.position().x(),.5,n.position().z()),
                    hit.getLocation().add(0,.2,0),net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE,null)).getType()==HitResult.Type.MISS)
                return new CrimsonGardenGeometry.P(x,hit.getLocation().y-center.y+.018,z);
            return null;
        },flowers,shape,.5);
        double legacyMs=(System.nanoTime()-legacyStart)/1e6;
        Class<?> type=Class.forName(CrimsonGardenRenderer.class.getName()+"$Surface");
        var constructor=type.getDeclaredConstructor();constructor.setAccessible(true);Object surface=constructor.newInstance();
        Method update=type.getDeclaredMethod("update",Snapshot.class,long.class,boolean.class);update.setAccessible(true);
        Method advance=type.getDeclaredMethod("advance",long.class);advance.setAccessible(true);
        UUID owner=UUID.randomUUID(),cast=UUID.randomUUID();
        Snapshot first=new Snapshot(level.dimension().location(),owner,cast,1,1,start,start+12,start+400,start+600,0,
                Snapshot.ACTIVE,center,shape,40,flowers,List.of(),.65F);
        update.invoke(surface,first,start+40,true);
        check(((CrimsonGardenGeometry.Mesh)get(surface,"center")).vertices()==0,"同步仅安排花体任务，不查询或重建地形");
        List<Double> timings=new ArrayList<>();
        for(int pass=0;pass<2;pass++) {
            if(pass==1) {
                Object previousCenter=get(surface,"center");Object previousBranch=((List<?>)get(surface,"branches")).get(0);
                flowers.replaceAll(n->new CrimsonGardenState.Node(n.id(),n.parent(),n.position(),3,n.birth()));
                flowers.add(new CrimsonGardenState.Node(9,1,new CrimsonGardenState.Point(23,0,2),0,start+40));
                Snapshot next=new Snapshot(level.dimension().location(),owner,cast,1,2,start,start+12,start+400,start+600,0,
                        Snapshot.ACTIVE,center,shape,40,flowers,List.of(),.65F);
                update.invoke(surface,next,start+41,true);
                check(get(surface,"center")==previousCenter,"成长处理期间保留已有中心花体");
                check(((List<?>)get(surface,"branches")).get(0)==previousBranch,"同步新花不立即重建已有分支");
                advance.invoke(surface,System.nanoTime()-1);
                check(get(surface,"center")==previousCenter,"花体更新遵守帧预算并可挂起");
            }
            int frames=0;
            while(!get(surface,"flowerNodes").equals(flowers)&&frames++<2000) {
                long stamp=System.nanoTime();advance.invoke(surface,stamp+2_000_000L);timings.add((System.nanoTime()-stamp)/1e6);
            }
            check(get(surface,"flowerNodes").equals(flowers),"花体缓存完成 pass="+pass+" slices="+frames);
        }
        Collections.sort(timings);
        System.out.println("[CrimsonNetwork] surface legacyFullMs="+legacyMs+" incrementalMedianMs="+timings.get(timings.size()/2)
                +" p95Ms="+timings.get((int)(timings.size()*.95))+" maxMs="+timings.get(timings.size()-1)+" slices="+timings.size());
    }
    static int slashEvents,meleeEvents,gardenHits;
    @SubscribeEvent public static void slash(mods.flammpfeil.slashblade.event.SlashBladeEvent.DoSlashEvent e){if(enabled())slashEvents++;}
    @SubscribeEvent public static void melee(net.minecraftforge.event.entity.player.AttackEntityEvent e){if(enabled())meleeEvents++;}
    @SubscribeEvent public static void damage(net.minecraftforge.event.entity.living.LivingHurtEvent e){
        if(enabled()&&e.getSource().is(tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageSource.CRIMSON_GARDEN))gardenHits++;
    }
    static void mechanics(ServerPlayer p,Object s)throws Exception {
        Method update=CrimsonGarden.class.getDeclaredMethod("updateLinks",s.getClass(),ServerPlayer.class,long.class);update.setAccessible(true);
        Method pull=CrimsonGarden.class.getDeclaredMethod("pull",s.getClass(),ServerPlayer.class);pull.setAccessible(true);
        Method attack=CrimsonGarden.class.getDeclaredMethod("attack",s.getClass(),ServerPlayer.class,LivingEntity.class,float.class,float.class,boolean.class);attack.setAccessible(true);
        Zombie weak=zombie(p,-2,0);weak.setHealth(100);enemy.setHealth(400);long now=p.serverLevel().getGameTime();
        set(s,"lastScan",-10L);update.invoke(null,s,p,now);
        check(state(s).links().stream().anyMatch(l->l.target().equals(weak.getUUID())),"域内优先链接最低绝对生命值目标");
        float hp=weak.getHealth();weak.invulnerableTime=0;weak.hurt(p.damageSources().playerAttack(p),4);
        check(Math.abs(hp-weak.getHealth()-8)<.002,"玩家对链接目标伤害翻倍");
        hp=weak.getHealth();hit(weak,4);check(Math.abs(hp-weak.getHealth()-4)<.002,"其他生物伤害不翻倍");
        float durability=CapabilityUtils.getBladeState(blade).getDamage();int slashes=slashEvents,melees=meleeEvents,hits=gardenHits;
        hp=weak.getHealth();weak.invulnerableTime=20;
        for(int i=0;i<5;i++)attack.invoke(null,s,p,weak,0F,2F,false);
        float amplified=(hp-weak.getHealth())/5;
        check(gardenHits-hits==5&&amplified>0,"独立庭院伤害五次均穿过冷却限制");
        check(weak.invulnerableTime==20,"庭院不清零其他攻击的无敌帧");
        check(slashes==slashEvents&&melees==meleeEvents&&CapabilityUtils.getBladeState(blade).getDamage()==durability,"庭院不触发刀的斩击近战事件和耐久消耗");
        double stored=pool(s).stored();state(s).unlink(weak.getUUID());hp=weak.getHealth();attack.invoke(null,s,p,weak,0F,2F,false);
        float normal=hp-weak.getHealth();
        System.out.println("[CrimsonNetwork] amplified="+amplified+" normal="+normal);
        check(Math.abs(amplified-normal*2)<.004,"庭院对链接目标伤害仅翻倍一次");
        check(Math.abs(pool(s).stored()-stored-normal*.25)<.004,"独立庭院实际扣血只记账一次");
        Zombie scout=zombie(p,0,7.5);scout.setDeltaMovement(new Vec3(.1,.07,.1));
        state(s).link(0,scout.getUUID(),now);Vec3 previous=scout.getDeltaMovement();pull.invoke(null,s,p);
        check(scout.getDeltaMovement().equals(previous),"域内有其他猎物时全网不拉域外目标");
        weak.setPos(20,181,20);enemy.setPos(-20,181,-20);
        set(s,"lastScan",-10L);update.invoke(null,s,p,now);pull.invoke(null,s,p);
        check(!scout.getDeltaMovement().equals(previous)&&scout.getDeltaMovement().y==.07,"域内清空后自动捕获外敌且保留垂直速度");
        scout.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);scout.setDeltaMovement(Vec3.ZERO);pull.invoke(null,s,p);
        check(scout.getDeltaMovement().equals(Vec3.ZERO),"无域内猎物时仍尊重满击退抗性");
        weak.discard();scout.discard();enemy.setPos(3,181,0);enemy.setHealth(1000);
        set(s,"lastScan",-10L);update.invoke(null,s,p,now);
        check(state(s).rules.pulseInterval()==4&&((Float)get(s,"pulseDamage"))==.05F,"运行配置使用五次每秒和降低后的单次倍率");
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void server(TickEvent.ServerTickEvent e)throws Exception {
        if(!enabled()||e.phase!=TickEvent.Phase.END)return;
        var server=net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if(server==null||server.getPlayerList().getPlayers().isEmpty())return;ServerPlayer p=server.getPlayerList().getPlayers().get(0);
        ticks++;
        if(ticks==5) {
            var level=p.serverLevel();level.setDayTime(18000);p.setGameMode(GameType.CREATIVE);p.setNoGravity(true);
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false,server);
            for(var old:level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class,new AABB(-40,178,-40,40,194,40)))old.discard();
            for(int x=-34;x<=34;x++)for(int z=-34;z<=34;z++) {
                level.setBlockAndUpdate(new BlockPos(x,180,z),Blocks.STONE_BRICKS.defaultBlockState());
                for(int y=181;y<=190;y++)level.setBlockAndUpdate(new BlockPos(x,y,z),Blocks.AIR.defaultBlockState());
            }
            for(int z=-3;z<=3;z++)for(int y=181;y<=186;y++)level.setBlockAndUpdate(new BlockPos(7,y,z),Blocks.STONE_BRICKS.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(-3,181,-3),Blocks.STONE_BRICK_SLAB.defaultBlockState());
            p.teleportTo(0,181,0);p.setOnGround(true);
            blade=level.registryAccess().registryOrThrow(FantasySlashBladeDefinition.REGISTRY_KEY)
                    .get(new ResourceLocation("fantasydesire:crimson_scythe")).getBlade();
            p.setItemSlot(EquipmentSlot.MAINHAND,blade);
            var st=CapabilityUtils.getBladeState(blade);st.setKillCount(1000);st.setDamage(0);st.setComboSeq(ComboStateRegistry.NONE.getId());
            CapabilityUtils.getFantasyBladeState(blade).setSpecialCharge(0);
            enemy=zombie(p,3,0);attacker=zombie(p,30,0);wall=zombie(p,9,0);ally=zombie(p,-8,0);
            var team=server.getScoreboard().getPlayerTeam("garden_allies");
            if(team==null)team=server.getScoreboard().addPlayerTeam("garden_allies");
            server.getScoreboard().addPlayerToTeam(p.getScoreboardName(),team);server.getScoreboard().addPlayerToTeam(ally.getScoreboardName(),team);
        }
        if(ticks==10){p.setGameMode(GameType.SURVIVAL);p.setOnGround(true);SuperSlashArts.releaseSSA(p);}
        if(ticks==16) {
            original=session(p);check(original!=null,"真实超SA入口");check(CapabilityUtils.getBladeState(blade).getDamage()>0,"半耐久消耗");
            p.setGameMode(GameType.CREATIVE);if(original==null){Minecraft.getInstance().execute(()->Minecraft.getInstance().stop());return;}
        }
        if(ticks==25) {
            check(state(original).nodes().size()==1&&state(original).links().size()==1,"初始只有一花一链接");
            Vec3 movement=new Vec3(.13,.07,-.09);enemy.setDeltaMovement(movement);
            Method pull=CrimsonGarden.class.getDeclaredMethod("pull",original.getClass(),ServerPlayer.class);pull.setAccessible(true);pull.invoke(null,original,p);
            check(enemy.getDeltaMovement().equals(movement),"入域后保留链接但不再施加牵引");
            enemy.setDeltaMovement(Vec3.ZERO);
            mechanics(p,original);
            beforePool=pool(original).stored();float actual=hit(enemy,8);
            check(Math.abs(pool(original).stored()-beforePool-actual*.25)<.002,"外部攻击实际扣血只入账一次");
            beforePool=pool(original).stored();enemy.setAbsorptionAmount(20);hit(enemy,4);
            check(Math.abs(pool(original).stored()-beforePool)<.002,"护盾损失不入池");enemy.setAbsorptionAmount(0);
            enemy.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,100,1));
            beforePool=pool(original).stored();actual=hit(enemy,10);
            check(actual>0&&actual<10&&Math.abs(pool(original).stored()-beforePool-actual*.25)<.002,"抗性之后实际扣血入池");
            enemy.removeEffect(MobEffects.DAMAGE_RESISTANCE);
            // Forge FakePlayer 默认永远免疫伤害；仅此诊断实例允许受击。
            var fake=new net.minecraftforge.common.util.FakePlayer(p.serverLevel(),
                    new com.mojang.authlib.GameProfile(UUID.fromString("99f77890-37ed-4d4a-8d40-80382a69ec24"),"GardenDamageCheck")) {
                @Override public boolean isInvulnerableTo(net.minecraft.world.damagesource.DamageSource source){return false;}
                @Override public boolean hurt(net.minecraft.world.damagesource.DamageSource source,float amount){
                    // FakePlayer 不 tick，原版出生保护不会递减；直接走 Player 的完整实际扣血管线。
                    super.actuallyHurt(source,amount);return true;
                }
            };
            boolean previousPvp=mods.flammpfeil.slashblade.SlashBladeConfig.PVP_ENABLE.get();
            boolean previousFriendly=mods.flammpfeil.slashblade.SlashBladeConfig.FRIENDLY_ENABLE.get();
            mods.flammpfeil.slashblade.SlashBladeConfig.PVP_ENABLE.set(true);
            mods.flammpfeil.slashblade.SlashBladeConfig.FRIENDLY_ENABLE.set(true);
            fake.setPos(-2,181,-2);fake.setHealth(20);fake.invulnerableTime=0;
            beforePool=pool(original).stored();float hp=fake.getHealth();fake.hurt(p.level().damageSources().mobAttack(attacker),4);
            System.out.println("[CrimsonNetwork] player hp="+hp+" -> "+fake.getHealth()+" pool="+beforePool+" -> "+pool(original).stored()+" pvp="+server.isPvpAllowed());
            check(hp>fake.getHealth()&&Math.abs(pool(original).stored()-beforePool-(hp-fake.getHealth())*.25)<.002,"Player覆盖扣血位置只记账一次");
            mods.flammpfeil.slashblade.SlashBladeConfig.PVP_ENABLE.set(previousPvp);
            mods.flammpfeil.slashblade.SlashBladeConfig.FRIENDLY_ENABLE.set(previousFriendly);
            beforePool=pool(original).stored();hit(wall,10);hit(ally,10);
            check(Math.abs(pool(original).stored()-beforePool)<.002,"墙体与队伍保护入账");
        }
        if(ticks==28) {
            enemy.setPos(0,181,9);beforeEnd=state(original).end();hit(enemy,100000);
        }
        if(ticks==30) {
            check(state(original).nodes().size()==2&&state(original).nodes().get(0).stage()==1
                    &&state(original).nodes().get(1).stage()==0&&state(original).end()==beforeEnd+20,"域外链接死亡成长与零阶分支");
            enemy=zombie(p,3,0);
        }
        if(ticks==36) {
            beforeNodes=state(original).nodes().size();beforeEnd=state(original).end();
            Zombie unlinked=zombie(p,3,-4);unlinked.setHealth(1);beforePool=pool(original).stored();hit(unlinked,100000);
            check(Math.abs(pool(original).stored()-beforePool-.25)<.002,"致死过量排除与单次入账");
        }
        if(ticks==38) {
            check(state(original).nodes().size()==beforeNodes&&state(original).end()==beforeEnd,"未链接死亡不成长不续时");
            cancelled=enemy;cancelDeath=cancelled.getUUID();hit(cancelled,100000);
        }
        if(ticks==40) {
            check(state(original).nodes().size()==beforeNodes&&state(original).end()==beforeEnd,"取消死亡不吞噬");
            cancelled.setHealth(1000);cancelDeath=null;
            resistant=zombie(p,0,-12);resistant.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            for(var link:state(original).links())state(original).unlink(link.target());
            state(original).link(0,resistant.getUUID(),p.serverLevel().getGameTime());
        }
        if(ticks==49) {
            check(resistant.position().distanceToSqr(new Vec3(0,181,-12))<.01,"域外满击退抗性不被牵引");
            resistant.discard();
            for(var link:state(original).links())state(original).unlink(link.target());
            state(original).link(0,enemy.getUUID(),p.serverLevel().getGameTime());
            enemy.setPos(0,181,-13);enemy.setNoAi(false);enemy.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);
        }
        if(ticks==68) {
            check(enemy.position().horizontalDistance()<10.6,"持续链接实际拉入成长后的花域");camera(p,CameraType.FIRST_PERSON,"first-person");
        }
        if(ticks==80)camera(p,CameraType.THIRD_PERSON_BACK,"third-person");
        if(ticks==85)Minecraft.getInstance().execute(()->Minecraft.getInstance().reloadResourcePacks().thenRun(()->reloaded=true));
        if(ticks==130) {
            check(reloaded&&FDShaderHandler.isCrimsonGardenShaderLoaded()&&FDShaderHandler.isCrimsonFinaleShaderLoaded()&&FDShaderHandler.isCrimsonGroundShaderLoaded(),"F3+T资源重载后世界、地面与全屏shader可用");
            Minecraft.getInstance().execute(()->{var mc=Minecraft.getInstance();mc.options.graphicsMode().set(GraphicsStatus.FABULOUS);mc.levelRenderer.allChanged();});
        }
        if(ticks==145)camera(p,CameraType.FIRST_PERSON,"fabulous");
        if(ticks==160) {
            for(var mob:p.serverLevel().getEntitiesOfClass(net.minecraft.world.entity.Mob.class,new AABB(-40,178,-40,40,194,40)))
                if(mob!=enemy&&mob!=attacker)mob.discard();
            // 固定终幕基伤为零，使均分份额可独立精确检查。
            enemy.setNoAi(true);enemy.setPos(3,181,0);enemy.setDeltaMovement(Vec3.ZERO);
            wall.discard();ally.discard();attacker.setPos(30,181,0);
            var branchPoint=state(original).nodes().get(1).position();
            outerFinale=zombie(p,branchPoint.x(),branchPoint.z()+2);wideFinale=zombie(p,0,-9);
            var shape=state(original).shape;
            check(CrimsonGardenState.contains(state(original).nodes(),shape,new CrimsonGardenState.Point(branchPoint.x(),0,branchPoint.z()+2))
                    &&!CrimsonGardenState.containsFinale(state(original).nodes(),shape,new CrimsonGardenState.Point(branchPoint.x(),0,branchPoint.z()+2)),"终幕测试目标处于分支域但在中心域外");
            check(CrimsonGardenState.radius(state(original).nodes().get(0),shape)==10.5,"中心一阶伤害范围为10.5格");
            set(original,"finaleBase",0F);pool(original).record(100000);
            set(state(original),"end",p.serverLevel().getGameTime()+1);
        }
        if(ticks==163) {
            capture="gathering";
            finaleTick=state(original).finaleStart();beforePool=pool(original).stored();beforeHealth=enemy.getHealth();
            float actual=hit(enemy,4);
            check(state(original).links().isEmpty()&&state(original).finaleStart()>=0,"到期解除链接，进入终幕");
            check(pool(original).stored()==beforePool,"冻结后外部伤害不入池");
            beforeHealth=enemy.getHealth();outerFinaleHealth=outerFinale.getHealth();wideFinaleHealth=wideFinale.getHealth();
            state(original).queueDeath(enemy.getUUID(),new CrimsonGardenState.Point(3,0,0),p.serverLevel().getGameTime());
            check(state(original).nodes().size()==beforeNodes,"终幕不成长");
        }
        if(ticks==171)capture="gathering-10";
        if(ticks==180)capture="gathering-19";
        if(ticks==181)capture="burst-20";
        if(ticks==186)capture="cloud-25";
        if(ticks==191)capture="cloud-30";
        if(ticks==195)capture="cloud-34";
        if(ticks==202)capture="ended-40";
        if(ticks==182) {
            System.out.println("[CrimsonNetwork] burst actual="+(beforeHealth-enemy.getHealth())+" stored="+pool(original).stored()+" age="+(p.serverLevel().getGameTime()-state(original).finaleStart())+" pos="+enemy.position());
            check(pool(original).stored()==0&&Math.abs(beforeHealth-enemy.getHealth()-100)<.05,"第20刻将200生命点仅均分给中心域两目标");
            check(Math.abs(wideFinaleHealth-wideFinale.getHealth()-100)<.05,"扩大后的中心爆炸命中九格目标");
            check(outerFinale.getHealth()==outerFinaleHealth,"分支仅汇流，域外分支目标不受终幕伤害");
            capture="finale";beforeHealth=enemy.getHealth();
        }
        if(ticks==190)check(enemy.getHealth()==beforeHealth&&pool(original).release(1)==0,"终幕不回存不重复释放");
        if(ticks==205) {
            check(session(p)==null,"40刻终幕后移除会话");p.teleportTo(0,181,0);CrimsonGarden.begin(p);
        }
        if(ticks==220) {
            Object cancelledSession=session(p);pool(cancelledSession).record(400);
            state(cancelledSession).finish(p.serverLevel().getGameTime(),false);pool(cancelledSession).freeze();
            p.setItemSlot(EquipmentSlot.MAINHAND,blade.copy());
        }
        if(ticks==223) {check(session(p)==null,"终幕爆发前换刀取消");capture="cancelled";}
        if(ticks==230) {
            CrimsonGarden.begin(p);Object previous=session(p);CrimsonGarden.begin(p);
            check(session(p)!=previous&&pool(previous).stored()==0,"重新施放丢弃旧池");
            p.setGameMode(GameType.SPECTATOR);
        }
        if(ticks==233)check(session(p)==null,"旁观模式取消");
        if(ticks==240) {
            p.setGameMode(GameType.CREATIVE);p.teleportTo(0,181,0);CrimsonGarden.begin(p);
        }
        if(ticks==260) {
            Object s=session(p);var st=state(s);long now=p.serverLevel().getGameTime();
            st.append(0,new CrimsonGardenState.Point(18,0,0),now);
            Method branch=CrimsonGarden.class.getDeclaredMethod("branch",s.getClass(),ServerPlayer.class,CrimsonGardenState.Death.class);
            branch.setAccessible(true);
            Object result=branch.invoke(null,s,p,new CrimsonGardenState.Death(UUID.randomUUID(),0,new CrimsonGardenState.Point(20,0,6),now));
            check(result!=null&&((Integer)get(result,"parent"))==1,"实际落点连接最近覆盖范围的子花");
            Zombie probe=zombie(p,0,19);Method cap=CrimsonGarden.class.getDeclaredMethod("capturable",s.getClass(),ServerPlayer.class,CrimsonGardenState.Node.class,LivingEntity.class,boolean.class);
            cap.setAccessible(true);
            check(!(Boolean)cap.invoke(null,s,p,st.nodes().get(0),probe,false),"零阶中心不能捕获19格目标");
            probe.setPos(0,181,-8);
            check((Boolean)cap.invoke(null,s,p,st.nodes().get(0),probe,false),"零阶中心扩大至九格捕获范围");
            probe.setPos(0,181,19);
            var grown=new CrimsonGardenState.Node(0,-1,new CrimsonGardenState.Point(0,0,0),3,now);
            check((Boolean)cap.invoke(null,s,p,grown,probe,false),"三阶中心可捕获19格目标");
            probe.discard();
            Method clearance=CrimsonGarden.class.getDeclaredMethod("branchClearance",s.getClass(),Vec3.class);clearance.setAccessible(true);
            Vec3 root=new Vec3(0,181,-18);
            check((Boolean)clearance.invoke(null,s,root),"空旷地面允许完整花冠");
            BlockPos occupied=new BlockPos(0,182,-18);p.serverLevel().setBlockAndUpdate(occupied,Blocks.STONE.defaultBlockState());
            check(!(Boolean)clearance.invoke(null,s,root),"拒绝花体处于实体方块内");p.serverLevel().setBlockAndUpdate(occupied,Blocks.AIR.defaultBlockState());
            BlockPos side=new BlockPos(2,181,-18);p.serverLevel().setBlockAndUpdate(side,Blocks.STONE.defaultBlockState());
            check(!(Boolean)clearance.invoke(null,s,root),"幼芽生成即预留四阶花冠侧向空间");p.serverLevel().setBlockAndUpdate(side,Blocks.AIR.defaultBlockState());
            check(!(Boolean)clearance.invoke(null,s,new Vec3(50000,181,0)),"分支预留空间不读取未加载区块");
            capture="after-filter";
        }
        if(ticks==270) {
            Collections.sort(frameMs);if(!frameMs.isEmpty())System.out.println("[CrimsonNetwork] renderCPU median="+frameMs.get(frameMs.size()/2)+" p95="+frameMs.get((int)(frameMs.size()*.95))+" samples="+frameMs.size());
            Minecraft.getInstance().execute(()-> {
                try {surfacePerformance();}catch(Exception error){passed=false;error.printStackTrace();}
                System.out.println("[CrimsonNetwork] RESULT="+(passed?"PASS":"FAIL")+" checks="+checks);
                Minecraft.getInstance().stop();
            });
        }
    }
}
