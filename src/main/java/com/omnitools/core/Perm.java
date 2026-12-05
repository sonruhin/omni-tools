package com.omnitools.core;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

/** Permission checks: vanilla op levels plus a simple node list for LuckPerms-style setups. */
public final class Perm {
    public static final int PLAYER = 0;
    public static final int STAFF = 1;
    public static final int ADMIN = 2;

    private Perm() {}

    public static boolean admin(CommandSourceStack src) {
        return src.hasPermission(Cfg.get().admin.permissionLevel);
    }

    public static boolean staff(CommandSourceStack src) {
        return src.hasPermission(STAFF);
    }

    public static boolean admin(ServerPlayer player) {
        return player.hasPermissions(Cfg.get().admin.permissionLevel);
    }

    public static boolean staff(ServerPlayer player) {
        return player.hasPermissions(STAFF);
    }
}
