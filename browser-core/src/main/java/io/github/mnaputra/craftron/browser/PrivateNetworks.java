package io.github.mnaputra.craftron.browser;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Locale;
import java.util.Set;

/**
 * Recognizes addresses inside a player's or server's own network, so a shared screen cannot be used to reach them.
 * <p>
 * Purely textual, never resolving names: a public name whose DNS record points at a private address is not detected.
 */
public final class PrivateNetworks {
    private static final Set<String> LOCAL_SUFFIXES = Set.of(
            "localhost", "local", "localdomain", "internal", "intranet", "lan", "home", "corp", "private", "home.arpa");

    private PrivateNetworks() {}

    /**
     * @return whether the URL points into a private network; {@code false} for URLs without a host
     */
    public static boolean isPrivateUrl(String url) {
        String host = hostOf(url);
        return host != null && isPrivateHost(host);
    }

    /**
     * @return lower-case host of a URL without IPv6 brackets or trailing dot, or {@code null} if it has none
     */
    public static String hostOf(String url) {
        int schemeEnd = url == null ? -1 : url.indexOf("://");
        if (schemeEnd <= 0) {
            return null;
        }
        // Not java.net.URI: it finds no host in addresses browsers open, such as my_site.example or 0x7f.1
        String authority = url.substring(schemeEnd + 3).split("[/\\\\?#]", 2)[0];
        String host = authority.substring(authority.lastIndexOf('@') + 1);
        int bracket = host.startsWith("[") ? host.indexOf(']') : -1;
        int port = host.indexOf(':', bracket + 1);
        host = normalizeHost(port >= 0 ? host.substring(0, port) : host);
        return host.isEmpty() ? null : host;
    }

    public static boolean isPrivateHost(String rawHost) {
        String host = normalizeHost(rawHost);
        if (host.isEmpty()) {
            return true;
        }
        if (host.indexOf(':') >= 0) {
            return isPrivateIpv6(host);
        }
        long ipv4 = parseIpv4(host);
        if (ipv4 != NOT_IPV4) {
            return isPrivateIpv4(ipv4);
        }
        if (host.indexOf('.') < 0) {
            return true; // Names such as "router" only exist in local networks
        }
        for (int dot = host.indexOf('.'); dot >= 0; dot = host.indexOf('.', dot + 1)) {
            if (LOCAL_SUFFIXES.contains(host.substring(dot + 1))) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeHost(String rawHost) {
        String host = rawHost.trim().toLowerCase(Locale.ROOT);
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        while (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        return host;
    }

    private static final long NOT_IPV4 = -1L;

    /**
     * Parses every spelling browsers accept as IPv4: fewer than four parts, hexadecimal, and octal
     * ({@code 127.1}, {@code 0x7f000001}, {@code 0177.0.0.1}, {@code 2130706433}).
     */
    private static long parseIpv4(String host) {
        String[] parts = host.split("\\.", -1);
        if (parts.length > 4) {
            return NOT_IPV4;
        }
        long address = 0;
        for (int i = 0; i < parts.length; i++) {
            long value = parseNumber(parts[i]);
            boolean last = i == parts.length - 1;
            long max = last ? (1L << (8 * (5 - parts.length))) - 1 : 255;
            if (value < 0 || value > max) {
                return NOT_IPV4;
            }
            address = last ? address | value : address | value << (24 - 8 * i);
        }
        return address;
    }

    private static long parseNumber(String part) {
        int radix = 10;
        String digits = part;
        if (part.startsWith("0x")) {
            radix = 16;
            digits = part.substring(2);
        } else if (part.length() > 1 && part.startsWith("0")) {
            radix = 8;
            digits = part.substring(1);
        }
        if (digits.isEmpty()) {
            return radix == 16 ? 0 : -1;
        }
        for (int i = 0; i < digits.length(); i++) {
            char c = digits.charAt(i);
            if (c > 'f' || Character.digit(c, radix) < 0) {
                return -1;
            }
        }
        try {
            return Long.parseLong(digits, radix);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static boolean isPrivateIpv4(long address) {
        int a = (int) (address >> 24) & 0xFF;
        int b = (int) (address >> 16) & 0xFF;
        int c = (int) (address >> 8) & 0xFF;
        return a == 0
                || a == 10
                || a == 127
                || a == 100 && b >= 64 && b <= 127 // Carrier-grade NAT, also used by VPN overlays
                || a == 169 && b == 254            // Link-local, including cloud metadata services
                || a == 172 && b >= 16 && b <= 31
                || a == 192 && b == 168
                || a == 192 && b == 0 && c == 0
                || a == 198 && (b == 18 || b == 19)
                || a >= 224;                       // Multicast, reserved, broadcast
    }

    private static boolean isPrivateIpv6(String host) {
        InetAddress address;
        try {
            int zone = host.indexOf('%');
            address = InetAddress.ofLiteral(zone < 0 ? host : host.substring(0, zone));
        } catch (IllegalArgumentException e) {
            return true;
        }
        byte[] raw = address.getAddress();
        if (!(address instanceof Inet6Address)) {
            return isPrivateIpv4(ipv4At(raw, 0)); // IPv4-mapped addresses are returned as IPv4
        }
        boolean nat64 = raw[0] == 0 && raw[1] == 0x64 && (raw[2] & 0xFF) == 0xFF && (raw[3] & 0xFF) == 0x9B;
        if (nat64) {
            return isPrivateIpv4(ipv4At(raw, 12));
        }
        boolean embedsIpv4 = true; // ::, ::1 and the deprecated ::a.b.c.d
        for (int i = 0; i < 12; i++) {
            embedsIpv4 &= raw[i] == 0;
        }
        if (embedsIpv4) {
            return isPrivateIpv4(ipv4At(raw, 12));
        }
        return address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()
                || (raw[0] & 0xFE) == 0xFC; // Unique local addresses, fc00::/7
    }

    private static long ipv4At(byte[] raw, int offset) {
        return (raw[offset] & 0xFFL) << 24 | (raw[offset + 1] & 0xFFL) << 16
                | (raw[offset + 2] & 0xFFL) << 8 | raw[offset + 3] & 0xFFL;
    }
}
