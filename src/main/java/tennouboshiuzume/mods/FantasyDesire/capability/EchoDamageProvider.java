package tennouboshiuzume.mods.FantasyDesire.capability;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityManager;
import net.minecraftforge.common.capabilities.CapabilityToken;
import net.minecraftforge.common.capabilities.ICapabilitySerializable;
import net.minecraftforge.common.util.LazyOptional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;

public class EchoDamageProvider implements ICapabilitySerializable<CompoundTag> {
    public static final Capability<IEchoDamageCap> ECHO_DAMAGE = CapabilityManager.get(new CapabilityToken<>() {
    });

    private static final String KEY_ECHO_TIMER = "FDEchoTimerTicks";
    private static final String KEY_VOID_STACKS = "FDVoidStrikeStacks";
    private static final String KEY_VOID_TICKS = "FDVoidStrikeTicks";

    private final IEchoDamageCap instance = new EchoDamageCap();
    private final LazyOptional<IEchoDamageCap> optional = LazyOptional.of(() -> instance);

    @NotNull
    @Override
    public <T> LazyOptional<T> getCapability(@NotNull Capability<T> cap, @Nullable Direction side) {
        if (cap == ECHO_DAMAGE) {
            return optional.cast();
        }
        return LazyOptional.empty();
    }

    @Override
    public CompoundTag serializeNBT() {
        CompoundTag tag = new CompoundTag();
        for (Map.Entry<UUID, Float> entry : instance.getAllDamage().entrySet()) {
            tag.putFloat(entry.getKey().toString(), entry.getValue());
        }
        if (instance.getEchoTimerTicks() > 0) {
            tag.putInt(KEY_ECHO_TIMER, instance.getEchoTimerTicks());
        }
        if (instance.getVoidStrikeStacks() > 0 && instance.getVoidStrikeTicks() > 0) {
            tag.putInt(KEY_VOID_STACKS, instance.getVoidStrikeStacks());
            tag.putInt(KEY_VOID_TICKS, instance.getVoidStrikeTicks());
        }
        return tag;
    }

    @Override
    public void deserializeNBT(CompoundTag nbt) {
        instance.clearDamage();
        instance.setEchoTimerTicks(0);
        instance.setVoidStrikeStacks(0);
        instance.setVoidStrikeTicks(0);
        if (nbt == null) {
            return;
        }
        for (String key : nbt.getAllKeys()) {
            if (KEY_ECHO_TIMER.equals(key) || KEY_VOID_STACKS.equals(key) || KEY_VOID_TICKS.equals(key)) {
                continue;
            }
            try {
                UUID uuid = UUID.fromString(key);
                instance.addDamage(uuid, nbt.getFloat(key));
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (nbt.contains(KEY_ECHO_TIMER, Tag.TAG_ANY_NUMERIC)) {
            instance.setEchoTimerTicks(nbt.getInt(KEY_ECHO_TIMER));
        }
        if (nbt.contains(KEY_VOID_STACKS, Tag.TAG_ANY_NUMERIC) && nbt.contains(KEY_VOID_TICKS, Tag.TAG_ANY_NUMERIC)) {
            instance.setVoidStrikeTicks(nbt.getInt(KEY_VOID_TICKS));
            instance.setVoidStrikeStacks(nbt.getInt(KEY_VOID_STACKS));
        }
    }
}
