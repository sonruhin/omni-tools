package com.omnitools.core;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.permissions.Permissions;

/** Permission helpers on top of the 1.21.11 PermissionSet API. */
public final class Perm {
    public static final int PLAYER = 0;
    public static final int STAFF = 1;
    public static final int ADMIN = 2;

    private Perm() {}

    public static Permission forLevel(int level) {
        return switch (level) {
            case 4 -> Permissions.COMMANDS_OWNER;
            case 3 -> Permissions.COMMANDS_ADMIN;
            case 2 -> Permissions.COMMANDS_GAMEMASTER;
            default -> Permissions.COMMANDS_MODERATOR;
        };
    }

    public static boolean has(PermissionSet set, int level) {
        if (set == null) return false;
        return set.hasPermission(forLevel(level));
    }

    public static boolean admin(CommandSourceStack src) {
        return has(src.permissions(), Cfg.get().admin.permissionLevel);
    }

    public static boolean staff(CommandSourceStack src) {
        return has(src.permissions(), STAFF);
    }

    public static boolean admin(ServerPlayer player) {
        return has(player.permissions(), Cfg.get().admin.permissionLevel);
    }

    public static boolean staff(ServerPlayer player) {
        return has(player.permissions(), STAFF);
    }

    public static boolean owner(CommandSourceStack src) {
        return has(src.permissions(), 4);
    }
}
