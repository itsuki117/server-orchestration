package io.github.itsuki117.homeserver;

import com.mojang.logging.LogUtils;
import io.github.itsuki117.homeserver.server.ServerConfig;
import io.github.itsuki117.homeserver.server.ServerLifecycle;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;

/**
 * 自宅サーバー用 MOD。
 * <p>
 * 今は専用サーバー側の働き（Cloud Run への状態報告と、無人時の自動停止）だけを持つ。
 * クライアントやシングルプレイ（内蔵サーバー）では何もしない。
 */
@Mod(HomeServerMod.MOD_ID)
public final class HomeServerMod {
    public static final String MOD_ID = "homeserver";
    public static final Logger LOG = LogUtils.getLogger();

    // ModLoadingContext.get() は新しい Forge で非推奨だが、Forge 47 の全版で動く書き方を選ぶ
    @SuppressWarnings("removal")
    public HomeServerMod() {
        if (FMLEnvironment.dist == Dist.DEDICATED_SERVER) {
            ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, ServerConfig.SPEC, "homeserver-server.toml");
            MinecraftForge.EVENT_BUS.register(new ServerLifecycle());
        }
    }
}
