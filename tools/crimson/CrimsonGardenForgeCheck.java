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
import tennouboshiuzume.mods.FantasyDesire.data.FantasySlashBladeDefinition;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.*;
import tennouboshiuzume.mods.FantasyDesire.utils.*;

/** 隔离存档的隐藏 Forge 验收；仅由临时 init.gradle 加入，完成后普通 clean build。 */
@Mod.EventBusSubscriber(modid="fantasydesire")
public final class CrimsonGardenForgeCheck {
    static boolean loaded,passed=true,reloaded;
    static int ticks,checks;
    static final long START=System.currentTimeMillis();
    static Zombie enemy,attacker,resistant,wall,ally,cancelled;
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
            System.out.println("[CrimsonNetwork] capture="+name);
        }catch(Exception error){throw new RuntimeException(error);}
    }
    static void camera(ServerPlayer p,CameraType type,String name) {
        p.teleportTo(0,186,18);p.getAbilities().flying=true;p.onUpdateAbilities();p.setYRot(180);p.setXRot(24);
        Minecraft.getInstance().execute(()->{var mc=Minecraft.getInstance();mc.options.hideGui=false;
            mc.options.setCameraType(type);mc.player.setYRot(180);mc.player.setXRot(24);capture=name;});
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
            fake.setPos(-4,181,-4);fake.setHealth(20);fake.invulnerableTime=0;
            beforePool=pool(original).stored();float hp=fake.getHealth();fake.hurt(p.level().damageSources().mobAttack(attacker),4);
            System.out.println("[CrimsonNetwork] player hp="+hp+" -> "+fake.getHealth()+" pool="+beforePool+" -> "+pool(original).stored()+" pvp="+server.isPvpAllowed());
            check(hp>fake.getHealth()&&Math.abs(pool(original).stored()-beforePool-(hp-fake.getHealth())*.25)<.002,"Player覆盖扣血位置只记账一次");
            mods.flammpfeil.slashblade.SlashBladeConfig.PVP_ENABLE.set(previousPvp);
            mods.flammpfeil.slashblade.SlashBladeConfig.FRIENDLY_ENABLE.set(previousFriendly);
            beforePool=pool(original).stored();hit(wall,10);hit(ally,10);
            check(Math.abs(pool(original).stored()-beforePool)<.002,"墙体与队伍保护入账");
        }
        if(ticks==28) {
            enemy.setPos(0,181,15);beforeEnd=state(original).end();hit(enemy,100000);
        }
        if(ticks==30) {
            check(state(original).nodes().size()==2&&state(original).nodes().get(0).stage()==1
                    &&state(original).nodes().get(1).stage()==0&&state(original).end()==beforeEnd+20,"域外链接死亡成长与零阶分支");
            enemy=zombie(p,3,0);
        }
        if(ticks==36) {
            beforeNodes=state(original).nodes().size();beforeEnd=state(original).end();
            Zombie unlinked=zombie(p,5,-7);unlinked.setHealth(1);beforePool=pool(original).stored();hit(unlinked,100000);
            check(Math.abs(pool(original).stored()-beforePool-.25)<.002,"致死过量排除与单次入账");
        }
        if(ticks==38) {
            check(state(original).nodes().size()==beforeNodes&&state(original).end()==beforeEnd,"未链接死亡不成长不续时");
            cancelled=enemy;cancelDeath=cancelled.getUUID();hit(cancelled,100000);
        }
        if(ticks==40) {
            check(state(original).nodes().size()==beforeNodes&&state(original).end()==beforeEnd,"取消死亡不吞噬");
            cancelled.setHealth(1000);cancelDeath=null;
            resistant=zombie(p,0,-10);resistant.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            for(var link:state(original).links())state(original).unlink(link.target());
            state(original).link(0,resistant.getUUID(),p.serverLevel().getGameTime());
        }
        if(ticks==49) {
            check(resistant.position().distanceToSqr(new Vec3(0,181,-10))<.01,"满击退抗性不被牵引");
            resistant.discard();
            for(var link:state(original).links())state(original).unlink(link.target());
            state(original).link(0,enemy.getUUID(),p.serverLevel().getGameTime());
            enemy.setPos(0,181,-14.5);enemy.setNoAi(false);enemy.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);
        }
        if(ticks==68) {
            check(enemy.position().horizontalDistance()<12,"持续链接实际拉入网络");camera(p,CameraType.FIRST_PERSON,"first-person");
        }
        if(ticks==80)camera(p,CameraType.THIRD_PERSON_BACK,"third-person");
        if(ticks==85)Minecraft.getInstance().execute(()->Minecraft.getInstance().reloadResourcePacks().thenRun(()->reloaded=true));
        if(ticks==130) {
            check(reloaded&&FDShaderHandler.isCrimsonGardenShaderLoaded(),"F3+T资源重载后新shader可用");
            Minecraft.getInstance().execute(()->{var mc=Minecraft.getInstance();mc.options.graphicsMode().set(GraphicsStatus.FABULOUS);mc.levelRenderer.allChanged();});
        }
        if(ticks==145)camera(p,CameraType.FIRST_PERSON,"fabulous");
        if(ticks==160) {
            for(var mob:p.serverLevel().getEntitiesOfClass(net.minecraft.world.entity.Mob.class,new AABB(-40,178,-40,40,194,40)))
                if(mob!=enemy&&mob!=attacker)mob.discard();
            // 固定终幕基伤为零，使均分份额可独立精确检查。
            enemy.setNoAi(true);enemy.setPos(3,181,0);enemy.setDeltaMovement(Vec3.ZERO);
            wall.discard();ally.discard();attacker.setPos(30,181,0);
            set(original,"finaleBase",0F);pool(original).record(100000);
            set(state(original),"end",p.serverLevel().getGameTime()+1);
        }
        if(ticks==163) {
            finaleTick=state(original).finaleStart();beforePool=pool(original).stored();beforeHealth=enemy.getHealth();
            float actual=hit(enemy,4);
            check(state(original).links().isEmpty()&&state(original).finaleStart()>=0,"到期解除链接，进入终幕");
            check(pool(original).stored()==beforePool,"冻结后外部伤害不入池");
            beforeHealth=enemy.getHealth();
            state(original).queueDeath(enemy.getUUID(),new CrimsonGardenState.Point(3,0,0),p.serverLevel().getGameTime());
            check(state(original).nodes().size()==beforeNodes,"终幕不成长");
        }
        if(ticks==182) {
            System.out.println("[CrimsonNetwork] burst actual="+(beforeHealth-enemy.getHealth())+" stored="+pool(original).stored()+" age="+(p.serverLevel().getGameTime()-state(original).finaleStart())+" pos="+enemy.position());
            check(pool(original).stored()==0&&Math.abs(beforeHealth-enemy.getHealth()-200)<.05,"第20刻单次释放200生命点");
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
            Collections.sort(frameMs);if(!frameMs.isEmpty())System.out.println("[CrimsonNetwork] renderCPU median="+frameMs.get(frameMs.size()/2)+" p95="+frameMs.get((int)(frameMs.size()*.95))+" samples="+frameMs.size());
            System.out.println("[CrimsonNetwork] RESULT="+(passed?"PASS":"FAIL")+" checks="+checks);
            Minecraft.getInstance().execute(()->Minecraft.getInstance().stop());
        }
    }
}
