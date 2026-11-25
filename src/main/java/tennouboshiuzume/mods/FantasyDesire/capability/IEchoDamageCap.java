package tennouboshiuzume.mods.FantasyDesire.capability;

import java.util.Map;
import java.util.UUID;

public interface IEchoDamageCap {
    void addDamage(UUID attacker, float amount);

    float getDamage(UUID attacker);

    Map<UUID, Float> getAllDamage();

    void clearDamage();

    /** 回响延迟引爆剩余 tick（服务端权威状态，穿透药水免疫）。 */
    int getEchoTimerTicks();

    void setEchoTimerTicks(int ticks);

    /** 虚空强袭权威层数与剩余 tick（服务端权威状态，穿透药水免疫）。 */
    int getVoidStrikeStacks();

    void setVoidStrikeStacks(int stacks);

    int getVoidStrikeTicks();

    void setVoidStrikeTicks(int ticks);
}
