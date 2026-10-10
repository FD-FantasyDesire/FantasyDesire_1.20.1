package tennouboshiuzume.mods.FantasyDesire.slasharts;

import mods.flammpfeil.slashblade.capability.slashblade.CapabilitySlashBlade;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import mods.flammpfeil.slashblade.slasharts.SlashArts;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;

/** 保留的举剑立誓试作；维持原有资源、时长与每施放者一次的立誓音效。 */
public final class MotionOathAction {
    public static final ResourceLocation COMBO_ID = FantasyDesire.prefix("motion_test_oath");
    public static final ResourceLocation BLADE_MOTION = FantasyDesire.prefix("motion/motion_test/oath/blade.vmd");
    public static final int END_FRAME = 84;
    private static final String EVENT_TAG = "FD_MotionOathEvents";

    private MotionOathAction() { }

    public static ComboState build() {
        return ComboState.Builder.newInstance().startAndEnd(0, END_FRAME).priority(50)
                .motionLoc(BLADE_MOTION)
                .next(ComboState.TimeoutNext.buildFromFrame(END_FRAME,
                        entity -> ComboStateRegistry.NONE.getId()))
                .nextOfTimeout(entity -> ComboStateRegistry.NONE.getId())
                .clickAction(MotionOathAction::begin)
                .addTickAction(MotionOathAction::tick).build();
    }

    public static SlashArts arts() {
        return new FDSlashArts(user -> COMBO_ID)
                .setComboStateJust(user -> COMBO_ID)
                .setComboStateSuper(user -> COMBO_ID)
                .setProudSoulCost(0);
    }

    private static void begin(LivingEntity user) {
        if (user.level().isClientSide()) return;
        user.getMainHandItem().getCapability(CapabilitySlashBlade.BLADESTATE).ifPresent(state -> {
            CompoundTag timing = new CompoundTag();
            timing.putString("Combo", COMBO_ID.toString());
            timing.putLong("Started", state.getLastActionTime());
            timing.putInt("Fired", 0);
            user.getPersistentData().put(EVENT_TAG, timing);
        });
    }

    private static void tick(LivingEntity user) {
        if (user.level().isClientSide()) return;
        user.getMainHandItem().getCapability(CapabilitySlashBlade.BLADESTATE).ifPresent(state -> {
            CompoundTag data = user.getPersistentData();
            if (!data.contains(EVENT_TAG, Tag.TAG_COMPOUND)) return;
            CompoundTag timing = data.getCompound(EVENT_TAG);
            if (!timing.contains("Started", Tag.TAG_LONG) || !timing.contains("Fired", Tag.TAG_INT)
                    || timing.getLong("Started") != state.getLastActionTime()
                    || !timing.getString("Combo").equals(state.getComboSeq().toString())
                    || !state.getComboSeq().equals(COMBO_ID)) return;
            long elapsed = state.getElapsedTime(user);
            if (elapsed < 28 || elapsed > END_FRAME * 2L / 3L || (timing.getInt("Fired") & 1) != 0) return;
            timing.putInt("Fired", timing.getInt("Fired") | 1);
            user.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, .45F, 1.2F);
        });
    }
}
