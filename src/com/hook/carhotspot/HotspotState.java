package com.hook.carhotspot;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.Enumeration;

/**
 * Best-effort hotspot state detection via network interfaces.
 * Pixel hotspot interface is typically swlan0, Samsung ap0.
 * Returns TRUE/FALSE when an interface is found, null when unknown.
 */
final class HotspotState {
    private HotspotState() {}

    static Boolean isHotspotOn() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            if (ifaces == null) return null;
            boolean sawCandidate = false;
            for (NetworkInterface ni : Collections.list(ifaces)) {
                String name = ni.getName();
                if (name == null) continue;
                boolean candidate = name.startsWith("swlan")
                        || name.startsWith("ap")
                        || name.equals("wlan1")
                        || name.startsWith("softap");
                if (!candidate) continue;
                sawCandidate = true;
                if (ni.isUp()) {
                    Enumeration<InetAddress> addrs = ni.getInetAddresses();
                    while (addrs.hasMoreElements()) {
                        InetAddress a = addrs.nextElement();
                        if (a instanceof Inet4Address
                                && !a.isLoopbackAddress() && !a.isLinkLocalAddress()) {
                            return Boolean.TRUE;
                        }
                    }
                }
            }
            return sawCandidate ? Boolean.FALSE : null;
        } catch (Exception e) {
            return null;
        }
    }
}
