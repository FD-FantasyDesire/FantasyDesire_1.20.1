package tennouboshiuzume.mods.FantasyDesire.utils;

import java.util.concurrent.ThreadLocalRandom;

public class MathUtils {
    public static boolean RandomCheck(float chance) {
        // 限制范围 [0, 100]
        if (chance <= 0)
            return false;
        if (chance >= 100)
            return true;
        // 生成 [0.0, 100.0) 的随机浮点数
        return ThreadLocalRandom.current().nextFloat() * 100.0f < chance;
    }
}
