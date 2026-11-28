package cn.mcai.client;

import cn.mcai.item.McItems;
import cn.mcai.item.RefreshState;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.item.ItemStack;

/**
 * 手持刷新圣镐时的持续特效（纯客户端，服务端零负担）。
 *
 * <p>每 4 tick 在玩家身边放两颗粒子：未锁定时是紫罗兰附魔光 + 青白光刺；
 * 锁定后换成烟雾，给“这把镐暂时废了”一个看得见的提示。</p>
 */
public final class ClientRefreshFx {
    private static int tick;

    private ClientRefreshFx() {
    }

    public static void tick(Minecraft client) {
        if (client.level == null || client.player == null) {
            return;
        }
        if (++tick % 4 != 0) {
            return;
        }
        ItemStack held = client.player.getMainHandItem();
        if (!McItems.isRefreshPickaxe(held)) {
            return;
        }

        double px = client.player.getX();
        double py = client.player.getY();
        double pz = client.player.getZ();
        boolean locked = RefreshState.isLocked(held);

        for (int i = 0; i < 2; i++) {
            double x = px + (Math.random() - 0.5) * 1.4;
            double y = py + 0.6 + Math.random() * 1.2;
            double z = pz + (Math.random() - 0.5) * 1.4;
            client.level.addParticle(locked ? ParticleTypes.SMOKE : ParticleTypes.ENCHANT,
                    x, y, z, 0.0, 0.04, 0.0);
            if (!locked) {
                client.level.addParticle(ParticleTypes.END_ROD,
                        x, y, z, 0.0, 0.02, 0.0);
            }
        }
    }
}
