package io.github.itsuki117.homeserver.server;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * サーバー側の設定 {@code config/homeserver-server.toml}。
 * 専用サーバーでだけ登録する（クライアントにはこのファイルを作らない）。
 */
public final class ServerConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.ConfigValue<String> API_BASE_URL;
    public static final ForgeConfigSpec.ConfigValue<String> SERVER_TOKEN;
    public static final ForgeConfigSpec.IntValue REPORT_INTERVAL_SECONDS;

    public static final ForgeConfigSpec.IntValue IDLE_SHUTDOWN_MINUTES;
    public static final ForgeConfigSpec.IntValue BOOT_GRACE_MINUTES;
    public static final ForgeConfigSpec.BooleanValue AUTO_POWEROFF;
    public static final ForgeConfigSpec.ConfigValue<String> POWEROFF_FLAG_PATH;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.comment("Status reports to the home-server API (Cloud Run)").push("api");
        API_BASE_URL = b.comment("Base URL of the API, e.g. https://home-server-api-xxxx.a.run.app (empty = reports off)")
                .define("apiBaseUrl", "");
        SERVER_TOKEN = b.comment("SERVER_TOKEN of the API. Keep this file private; never give it to players")
                .define("serverToken", "");
        REPORT_INTERVAL_SECONDS = b.comment("Seconds between periodic 'running' reports")
                .defineInRange("reportIntervalSeconds", 60, 10, 3600);
        b.pop();

        b.comment("Stop the server when nobody is online").push("idleShutdown");
        IDLE_SHUTDOWN_MINUTES = b.comment("Minutes with no players before stopping (0 = never)")
                .defineInRange("idleShutdownMinutes", 90, 0, 1440);
        BOOT_GRACE_MINUTES = b.comment("Never stop within this many minutes after start")
                .defineInRange("bootGraceMinutes", 15, 0, 1440);
        AUTO_POWEROFF = b.comment("After an idle stop, write the flag file so systemd powers the machine off")
                .define("autoPoweroff", true);
        POWEROFF_FLAG_PATH = b.comment("Flag file shared with systemd (mc-auto-poweroff). Relative to the server directory")
                .define("poweroffFlagPath", "auto-poweroff.flag");
        b.pop();

        SPEC = b.build();
    }

    private ServerConfig() {}
}
