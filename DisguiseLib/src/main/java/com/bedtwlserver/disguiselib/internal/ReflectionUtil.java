package com.bedtwlserver.disguiselib.internal;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import org.bukkit.Bukkit;

/**
 * Common reflection utilities used by both modern and legacy handlers.
 */
public final class ReflectionUtil {

    private static String PACKAGE_VERSION;

    private ReflectionUtil() {}

    /** Detect the CraftBukkit package version (null on Paper 1.18+). */
    public static String detectPackageVersion() {
        if (PACKAGE_VERSION == null) {
            try {
                String name = Bukkit.getServer().getClass().getName();
                name = name.substring(0, name.lastIndexOf('.'));
                name = name.substring(name.lastIndexOf('.') + 1);
                PACKAGE_VERSION = "craftbukkit".equals(name) ? null : name;
            } catch (Exception e) {
                PACKAGE_VERSION = null;
            }
        }
        return PACKAGE_VERSION;
    }

    /** Format an OBC class path, optionally with the detected package version. */
    public static String obcClass(String path) {
        String pv = detectPackageVersion();
        return pv == null
            ? "org.bukkit.craftbukkit." + path
            : "org.bukkit.craftbukkit." + pv + "." + path;
    }

    /** Format an NMS class path. For 1.18+ (Mojang mapping) no version prefix. */
    public static String nmsClass(String path) {
        String pv = detectPackageVersion();
        return pv == null
            ? "net.minecraft.server." + path
            : "net.minecraft.server." + pv + "." + path;
    }

    /** Lookup a method by name (ignore case) and parameter count. */
    public static Method findMethod(Class<?> clazz, String name, int paramCount, Class<?> returnTypeHint) {
        for (Method m : clazz.getMethods()) {
            if (m.getName().equalsIgnoreCase(name) && m.getParameterCount() == paramCount) {
                if (returnTypeHint == null || returnTypeHint.isAssignableFrom(m.getReturnType())) {
                    return m;
                }
            }
        }
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.getName().equalsIgnoreCase(name) && m.getParameterCount() == paramCount) {
                if (returnTypeHint == null || returnTypeHint.isAssignableFrom(m.getReturnType())) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        return null;
    }

    /** Lookup a method by name (accept multiple possible names). */
    public static Method findMethodByNames(Class<?> clazz, String... names) {
        for (Method m : clazz.getMethods()) {
            for (String name : names) {
                if (m.getName().equals(name)) {
                    return m;
                }
            }
        }
        for (Method m : clazz.getDeclaredMethods()) {
            for (String name : names) {
                if (m.getName().equals(name)) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        return null;
    }

    /** Lookup a field by name (accept multiple possible names). */
    public static Field findFieldByNames(Class<?> clazz, String... names) {
        for (Field f : clazz.getFields()) {
            for (String name : names) {
                if (f.getName().equals(name)) {
                    return f;
                }
            }
        }
        for (Field f : clazz.getDeclaredFields()) {
            for (String name : names) {
                if (f.getName().equals(name)) {
                    f.setAccessible(true);
                    return f;
                }
            }
        }
        return null;
    }

    /** Get a field from a class, even if private. */
    public static Field getField(Class<?> clazz, String name) throws NoSuchFieldException {
        try {
            Field f = clazz.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (NoSuchFieldException e) {
            Field f = clazz.getField(name);
            f.setAccessible(true);
            return f;
        }
    }

    /** Check if a class exists. */
    public static boolean classExists(String name) {
        try {
            Class.forName(name);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
