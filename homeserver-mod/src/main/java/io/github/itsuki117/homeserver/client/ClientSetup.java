package io.github.itsuki117.homeserver.client;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

/** クライアントでだけ呼ばれる初期化。 */
public final class ClientSetup {
    private ClientSetup() {}

    @SuppressWarnings("removal")
    public static void init() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC, "homeserver-client.toml");
        MinecraftForge.EVENT_BUS.register(new ConnectFailureHandler());
        MinecraftForge.EVENT_BUS.register(new ServerListPatcher());
    }
}
