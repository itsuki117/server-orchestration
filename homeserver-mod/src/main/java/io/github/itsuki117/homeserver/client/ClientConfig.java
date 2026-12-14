package io.github.itsuki117.homeserver.client;

import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;

/**
 * クライアント側の設定 {@code config/homeserver-client.toml}（友達に配る）。
 * 合言葉・URL・外部アドレスはここにだけ書き、リポジトリには入れない。
 */
public final class ClientConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.ConfigValue<String> API_BASE_URL;
    public static final ForgeConfigSpec.ConfigValue<String> CLIENT_SECRET;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> SERVER_ADDRESSES;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("Ask the home server to start when joining it fails").push("homeServer");
        API_BASE_URL = b.comment("Base URL of the home-server API, e.g. https://home-server-api-xxxx.a.run.app")
                .define("apiBaseUrl", "");
        CLIENT_SECRET = b.comment("Shared passphrase (CLIENT_SECRET of the API)")
                .define("clientSecret", "");
        SERVER_ADDRESSES = b.comment("Addresses of the home server as typed in the server list (host or host:port). Joining any other server is left alone")
                .defineListAllowEmpty(List.of("serverAddresses"), List::of, o -> o instanceof String);
        b.pop();
        SPEC = b.build();
    }

    private ClientConfig() {}
}
