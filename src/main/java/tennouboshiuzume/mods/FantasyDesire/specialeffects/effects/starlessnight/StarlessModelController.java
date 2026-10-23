package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight;

import mods.flammpfeil.slashblade.event.SlashBladeEvent;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import mods.flammpfeil.slashblade.util.TimeValueHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.items.fantasyslashblade.ItemFantasySlashBlade;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessStar;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 普通 SA 与星阵共用巨型模型；持久标记只用于清理，不作为恢复巨型需求的凭证。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID)
public final class StarlessModelController {
    private static final ResourceLocation SMALL = FantasyDesire.prefix("models/sn.obj");
    private static final ResourceLocation HUGE = FantasyDesire.prefix("models/sn_huge.obj");
    private static final String TEMPORARY_MODEL = "FDStarlessTemporaryModel";
    private static final Map<UUID, Demand> DEMANDS = new HashMap<>();

    private StarlessModelController() { }

    private static final class Demand {
        final ServerPlayer owner;
        final ItemStack blade;
        final UUID bladeId;
        final ResourceLocation dimension;
        boolean normalSa;
        long normalDeadline;
        ResourceLocation slashCombo;
        long slashActionTick, slashEndTick;

        Demand(ServerPlayer owner, ItemStack blade) {
            this.owner = owner;
            this.blade = blade;
            this.bladeId = blade.getOrCreateTag().getUUID(StarlessStar.BLADE_ID_TAG);
            this.dimension = owner.level().dimension().location();
        }
    }

    private static boolean isStarless(ItemStack blade) {
        return blade.getItem() instanceof ItemFantasySlashBlade && blade.getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> "item.fantasydesire.starless_night".equals(state.getTranslationKey())).orElse(false);
    }

    private static boolean normalCombo(ResourceLocation combo) {
        return combo != null && FantasyDesire.MODID.equals(combo.getNamespace()) && switch (combo.getPath()) {
            case "echoing_void", "echoing_void_0", "echoing_void_1", "echoing_void_2", "echoing_void_end" -> true;
            default -> false;
        };
    }

    private static Demand acquire(ServerPlayer owner) {
        ItemStack blade = owner.getMainHandItem();
        if (!owner.isAlive() || owner.isSpectator() || !isStarless(blade)) return null;
        Demand old = DEMANDS.get(owner.getUUID());
        if (old != null && old.blade != blade) release(owner);
        if (!blade.getOrCreateTag().hasUUID(StarlessStar.BLADE_ID_TAG))
            blade.getTag().putUUID(StarlessStar.BLADE_ID_TAG, UUID.randomUUID());
        return DEMANDS.computeIfAbsent(owner.getUUID(), ignored -> new Demand(owner, blade));
    }

    /** 普通 SA 仍在原第 30 帧请求变大；超时仅作异常链路兜底。 */
    public static void beginNormalSa(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer owner)) return;
        Demand demand = acquire(owner);
        if (demand == null) return;
        demand.normalSa = true;
        demand.normalDeadline = owner.level().getGameTime() + 200;
        reconcile(owner);
    }

    /** 巨型剑刃只覆盖本次被接受的选星挥刀动画，不延续到后摇等待或整个汇聚期。 */
    public static void beginConstellation(ServerPlayer owner, ComboState combo) {
        if (owner == null || combo == null) return;
        ResourceLocation id = ComboState.getRegistryKey(combo);
        float speed = combo.getSpeed();
        if (id == null || !Float.isFinite(speed) || speed <= 0) return;
        double ticks = TimeValueHelper.getTicksFromFrames(
                Math.abs((double) combo.getEndFrame() - combo.getStartFrame())) / speed;
        // 异常动作最多保留两秒；正常动作使用实际动画长度，排除 timeout 额外等待。
        int duration = (int) Math.max(1, Math.min(40, Math.ceil(ticks)));
        Demand demand = acquire(owner);
        if (demand == null) return;
        owner.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
            demand.slashCombo = id;
            demand.slashActionTick = state.getLastActionTime();
            demand.slashEndTick = owner.level().getGameTime() + duration;
        });
        reconcile(owner);
    }

    /** BladeMotionEvent 尚可被取消；只有实际 clickAction 执行后才释放普通 SA 的需求。 */
    public static void onAcceptedCombo(LivingEntity entity, ResourceLocation combo) {
        if (!(entity instanceof ServerPlayer owner)) return;
        Demand demand = DEMANDS.get(owner.getUUID());
        if (demand != null) {
            demand.slashCombo = null;
            if (!normalCombo(combo)) demand.normalSa = false;
        }
        reconcile(owner);
    }

    public static void reconcile(ServerPlayer owner) {
        Demand demand = DEMANDS.get(owner.getUUID());
        if (demand == null) {
            repairOrphan(owner.getMainHandItem());
            return;
        }
        ItemStack blade = demand.blade;
        boolean held = demand.owner == owner && owner.isAlive() && !owner.isSpectator()
                && owner.getMainHandItem() == blade && !blade.isEmpty() && isStarless(blade)
                && owner.level().dimension().location().equals(demand.dimension)
                && blade.getTag() != null && blade.getTag().hasUUID(StarlessStar.BLADE_ID_TAG)
                && demand.bladeId.equals(blade.getTag().getUUID(StarlessStar.BLADE_ID_TAG));
        if (!held) {
            release(demand.owner);
            return;
        }
        boolean normal = demand.normalSa && owner.level().getGameTime() < demand.normalDeadline
                && blade.getCapability(ItemSlashBlade.BLADESTATE)
                        .map(state -> normalCombo(state.getComboSeq()) && !state.isBroken() && !state.isSealed()).orElse(false);
        demand.normalSa = normal;
        boolean constellation = demand.slashCombo != null && owner.level().getGameTime() < demand.slashEndTick
                && blade.getCapability(ItemSlashBlade.BLADESTATE)
                        .map(state -> demand.slashCombo.equals(state.getComboSeq())
                                && demand.slashActionTick == state.getLastActionTime()
                                && !state.isBroken() && !state.isSealed()).orElse(false);
        if (!constellation) demand.slashCombo = null;
        if (!normal && !constellation) {
            DEMANDS.remove(owner.getUUID());
            apply(blade, false);
        } else apply(blade, true);
    }

    private static void apply(ItemStack blade, boolean huge) {
        blade.getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
            ResourceLocation model = huge ? HUGE : SMALL;
            if (!state.getModel().filter(model::equals).isPresent()) state.setModel(model);
        });
        if (huge) {
            if (!blade.getOrCreateTag().getBoolean(TEMPORARY_MODEL)) blade.getTag().putBoolean(TEMPORARY_MODEL, true);
        } else if (blade.getTag() != null) blade.getTag().remove(TEMPORARY_MODEL);
    }

    /** 重登、重启、旧存档或复制物品不继承临时需求；同时兼容旧代码留下的巨型模型。 */
    private static void repairOrphan(ItemStack blade) {
        if (isStarless(blade) && (blade.getTag() != null && blade.getTag().getBoolean(TEMPORARY_MODEL)
                || blade.getCapability(ItemSlashBlade.BLADESTATE).map(state -> state.getModel().filter(HUGE::equals).isPresent()).orElse(false)))
            apply(blade, false);
    }

    private static void release(ServerPlayer owner) {
        Demand demand = DEMANDS.remove(owner.getUUID());
        if (demand != null) apply(demand.blade, false);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END)
            for (Demand demand : List.copyOf(DEMANDS.values())) reconcile(demand.owner);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onInventoryUpdate(SlashBladeEvent.UpdateEvent event) {
        if (event.getLevel().isClientSide()) return;
        Demand demand = event.getEntity() instanceof ServerPlayer owner ? DEMANDS.get(owner.getUUID()) : null;
        if (demand != null && demand.blade == event.getBlade()) reconcile(demand.owner);
        else repairOrphan(event.getBlade());
    }

    @SubscribeEvent
    public static void onItemJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof ItemEntity item) {
            for (Demand demand : List.copyOf(DEMANDS.values()))
                if (demand.blade == item.getItem()) release(demand.owner);
            repairOrphan(item.getItem());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) release(owner);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) release(owner);
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) release(owner);
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        for (Demand demand : List.copyOf(DEMANDS.values())) release(demand.owner);
    }
}
