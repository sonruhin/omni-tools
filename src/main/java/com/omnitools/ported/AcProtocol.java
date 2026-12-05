package com.omnitools.ported;

/** Protocol Violations: the handshake's protocol version against the server's. Pure logic. */
final class AcProtocol {
    private AcProtocol() {}

    /** null = fine or unknown (a version nullToEmpty 0 or below means it could not be read). */
    static AcFinding judge(int client, int server) {
        if (client <= 0 || server <= 0 || client == server) return null;
        return new AcFinding("protocol", 1.0, 0.2, "connected with protocol version " + client + ", the server runs " + server + " (a proxy or version translator can cause this)");
    }
}
