package tennouboshiuzume.mods.FantasyDesire.capability;

import tennouboshiuzume.mods.FantasyDesire.potioneffect.VoidStrikeEffect;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class EchoDamageCap implements IEchoDamageCap {
    private final Map<UUID, Float> damageMap = new HashMap<>();
    private int echoTimerTicks;
    private int voidStrikeStacks;
    private int voidStrikeTicks;

    @Override
    public void addDamage(UUID attacker, float amount) {
        if (attacker != null && Float.isFinite(amount) && amount > 0.0F) {
            damageMap.put(attacker, damageMap.getOrDefault(attacker, 0f) + amount);
        }
    }

    @Override
    public float getDamage(UUID attacker) {
        return attacker != null ? damageMap.getOrDefault(attacker, 0f) : 0f;
    }

    @Override
    public Map<UUID, Float> getAllDamage() {
        return damageMap;
    }

    @Override
    public void clearDamage() {
        damageMap.clear();
    }

    @Override
    public int getEchoTimerTicks() {
        return echoTimerTicks;
    }

    @Override
    public void setEchoTimerTicks(int ticks) {
        this.echoTimerTicks = Math.max(0, ticks);
    }

    @Override
    public int getVoidStrikeStacks() {
        return voidStrikeStacks;
    }

    @Override
    public void setVoidStrikeStacks(int stacks) {
        this.voidStrikeStacks = Math.max(0, Math.min(VoidStrikeEffect.MAX_STACKS, stacks));
        if (this.voidStrikeStacks == 0) {
            this.voidStrikeTicks = 0;
        }
    }

    @Override
    public int getVoidStrikeTicks() {
        return voidStrikeTicks;
    }

    @Override
    public void setVoidStrikeTicks(int ticks) {
        this.voidStrikeTicks = Math.max(0, ticks);
        if (this.voidStrikeTicks == 0) {
            this.voidStrikeStacks = 0;
        }
    }
}
