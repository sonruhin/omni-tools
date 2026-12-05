package com.omnitools.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Thin logger so every module logs under one name with a consistent prefix. */
public final class Log {
    private static final Logger LOG = LoggerFactory.getLogger("OmniTools");

    private Log() {}

    public static void info(String msg) { LOG.info(msg); }
    public static void warn(String msg) { LOG.warn(msg); }
    public static void error(String msg) { LOG.error(msg); }
    public static void error(String msg, Throwable t) { LOG.error(msg, t); }
    public static void debug(String msg) { LOG.debug(msg); }
}
