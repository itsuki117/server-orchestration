package io.github.itsuki117.homeserver.client;

import io.github.itsuki117.homeserver.common.AddressMatcher;
import io.github.itsuki117.homeserver.mixin.DisconnectedScreenAccessor;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import static io.github.itsuki117.homeserver.HomeServerMod.LOG;

/**
 * 「接続」を押して失敗したときだけ、接続失敗の画面を起動待ちの画面に差し替える。
 * <ul>
 *   <li>サーバー一覧の ping（一覧を開いたときの応答確認）では何もしない</li>
 *   <li>接続先が設定 {@code serverAddresses} のどれかと一致するときだけ</li>
 *   <li>つながらなかった失敗（{@code disconnect.genericReason}）のときだけ。
 *       サーバーに入れたうえで蹴られた場合（MOD 不一致など）は元の画面のまま</li>
 * </ul>
 */
public final class ConnectFailureHandler {
    /** 接続を押してから失敗画面が出るまでの上限。接続のタイムアウトより十分長く */
    private static final long MAX_CONNECT_AGE_MS = 5 * 60_000;

    @SubscribeEvent
    public void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        // 入れたら、その後のゲーム中の切断では起動依頼をしない
        ConnectTracker.clear();
    }

    @SubscribeEvent
    public void onScreenOpening(ScreenEvent.Opening event) {
        if (!(event.getNewScreen() instanceof DisconnectedScreen screen)) return;
        ConnectTracker.Target target = ConnectTracker.take(MAX_CONNECT_AGE_MS);
        if (target == null) return;

        DisconnectedScreenAccessor acc = (DisconnectedScreenAccessor) screen;
        Component reason = acc.homeserver$getReason();
        if (!isUnreachable(reason)) return;
        if (!AddressMatcher.matches(target.host(), target.port(), ClientConfig.SERVER_ADDRESSES.get())) return;

        String baseUrl = ClientConfig.API_BASE_URL.get().trim();
        String secret = ClientConfig.CLIENT_SECRET.get().trim();
        if (baseUrl.isEmpty() || secret.isEmpty()) {
            LOG.warn("[homeserver] joining the home server failed, but apiBaseUrl or clientSecret is empty in config/homeserver-client.toml");
            return;
        }
        LOG.info("[homeserver] could not reach the home server; asking it to start");
        event.setNewScreen(new ServerStartScreen(acc.homeserver$getParent(), target, reason, baseUrl, secret));
    }

    /** 接続そのものに失敗した（拒否・タイムアウトなど）ときの理由か */
    static boolean isUnreachable(Component reason) {
        return reason != null
                && reason.getContents() instanceof TranslatableContents tc
                && "disconnect.genericReason".equals(tc.getKey());
    }
}
