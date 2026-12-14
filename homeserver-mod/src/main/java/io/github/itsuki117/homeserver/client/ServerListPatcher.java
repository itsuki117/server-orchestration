package io.github.itsuki117.homeserver.client;

import io.github.itsuki117.homeserver.common.AddressMatcher;
import io.github.itsuki117.homeserver.common.ServerListCache;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.status.ServerStatus;
import net.minecraftforge.client.ExtendedServerListData;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import static io.github.itsuki117.homeserver.HomeServerMod.LOG;

/**
 * サーバー一覧で、自宅サーバーが止まっていても（ping に失敗しても）オンラインに見せる。
 * <ul>
 *   <li>本物の ping が通ったときの MOTD・バージョン・最大人数・ping 値を覚えておく</li>
 *   <li>ping の結果を待っている間（ping 中）からそれを出しておく。止まっているサーバーへの ping は
 *       タイムアウトまで待たされるので、失敗してから出すと遅いため</li>
 *   <li>本物の応答が来たらそれに任せ、失敗（接続できません）ならそのまま覚えた見た目を出す</li>
 *   <li>覚えたものがなければ、バニラの既定（MOTD「A Minecraft Server」、0/20 人、ping 30ms）</li>
 *   <li>人数はいつも 0 人として出す</li>
 *   <li>ping そのものは何も変えない（起動も依頼しない）。一覧を描く直前に、失敗の表示を書き換えるだけ</li>
 * </ul>
 */
public final class ServerListPatcher {
    private static final String CANNOT_CONNECT_KEY = "multiplayer.status.cannot_connect";
    private static final int DEFAULT_MAX_PLAYERS = 20;
    private static final long DEFAULT_PING_MS = 30;

    private final ServerListCache cache =
            ServerListCache.load(FMLPaths.CONFIGDIR.get().resolve("homeserver-serverlist-cache.json"));
    /** ping 中を表す ServerData.ping の値（バニラ） */
    private static final long PINGING = -2;

    /** こちらで書き換えた ServerData と、そのとき入れた MOTD。本物の応答は MOTD を新しく作るので、同じものかで見分ける */
    private final Map<ServerData, Component> faked = new WeakHashMap<>();

    @SubscribeEvent
    public void onRender(ScreenEvent.Render.Pre event) {
        if (!(event.getScreen() instanceof JoinMultiplayerScreen screen)) return;
        List<? extends String> addresses = ClientConfig.SERVER_ADDRESSES.get();
        if (addresses.isEmpty()) return;
        ServerList list = screen.getServers();
        for (int i = 0; i < list.size(); i++) {
            ServerData d = list.get(i);
            AddressMatcher.HostPort hp = AddressMatcher.parse(d.ip);
            if (hp == null || !AddressMatcher.matches(hp.host(), hp.port(), addresses)) continue;
            if (!d.pinged) continue; // まだ ping を始めていない（ping・motd は初期値）
            String key = ServerListCache.key(hp);
            boolean ours = d.motd != null && faked.get(d) == d.motd;
            if (d.ping == PINGING && !ours) {
                // ping 中: 結果を待たずに、覚えた見た目を出しておく
                faked.put(d, fake(d, cache.get(key)));
            } else if (d.ping == -1 && isCannotConnect(d.motd)) {
                // 接続できなかった: 覚えた見た目に戻す
                faked.put(d, fake(d, cache.get(key)));
            } else if (d.ping >= 0 && !ours && d.motd != null) {
                // 本物の応答: 覚えておく
                faked.remove(d);
                remember(key, d);
            }
        }
    }

    private void remember(String key, ServerData d) {
        try {
            ExtendedServerListData f = d.forgeData;
            ServerListCache.Forge forge = f == null ? null
                    : new ServerListCache.Forge(f.type(), f.isCompatible(), f.numberOfMods(), f.extraReason(), f.truncated());
            ServerListCache.Entry e = new ServerListCache.Entry(
                    d.motd == null ? null : Component.Serializer.toJson(d.motd),
                    d.version == null ? null : Component.Serializer.toJson(d.version),
                    d.protocol,
                    d.players != null ? d.players.max() : DEFAULT_MAX_PLAYERS,
                    d.ping,
                    forge);
            cache.remember(key, e);
        } catch (IOException | RuntimeException ex) {
            LOG.debug("[homeserver] could not save the server list cache", ex);
        }
    }

    /** 書き換えて、入れた MOTD を返す */
    private static Component fake(ServerData d, ServerListCache.Entry e) {
        int max = e != null && e.maxPlayers() > 0 ? e.maxPlayers() : DEFAULT_MAX_PLAYERS;
        Component motd = e != null ? parse(e.motdJson()) : null;
        Component version = e != null ? parse(e.versionJson()) : null;
        d.motd = motd != null ? motd : Component.literal("A Minecraft Server");
        d.version = version != null ? version : Component.literal(SharedConstants.getCurrentVersion().getName());
        d.protocol = e != null && e.protocol() > 0 ? e.protocol() : SharedConstants.getCurrentVersion().getProtocolVersion();
        d.players = new ServerStatus.Players(max, 0, List.of());
        d.status = playerCount(0, max);
        d.playerList = List.of();
        d.ping = e != null && e.ping() >= 0 ? e.ping() : DEFAULT_PING_MS;
        if (e != null && e.forge() != null) {
            ServerListCache.Forge f = e.forge();
            d.forgeData = new ExtendedServerListData(f.type(), f.compatible(), f.mods(), f.extraReason(), f.truncated());
        }
        return d.motd;
    }

    private static Component parse(String json) {
        if (json == null) return null;
        try {
            return Component.Serializer.fromJson(json);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** バニラの人数表示（ServerStatusPinger.formatPlayerCount と同じ見た目） */
    private static Component playerCount(int online, int max) {
        return Component.literal(Integer.toString(online))
                .append(Component.literal("/").withStyle(ChatFormatting.DARK_GRAY))
                .append(Integer.toString(max))
                .withStyle(ChatFormatting.GRAY);
    }

    static boolean isCannotConnect(Component motd) {
        return motd != null && motd.getContents() instanceof TranslatableContents tc
                && CANNOT_CONNECT_KEY.equals(tc.getKey());
    }
}
