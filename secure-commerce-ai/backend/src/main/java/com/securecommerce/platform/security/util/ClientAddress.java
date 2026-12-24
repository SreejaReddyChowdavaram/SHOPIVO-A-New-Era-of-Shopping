package com.securecommerce.platform.security.util;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.util.matcher.IpAddressMatcher;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds the visitor's address behind the hosting proxies.
 *
 * Each proxy appends the address it received the request from, so the chain is only reliable from the
 * right: the first entry that is neither internal nor a Cloudflare edge is the visitor, and anything
 * further left may have been invented by the visitor.
 */
public final class ClientAddress {

    /** Published at https://www.cloudflare.com/ips/. Thousands of visitors share each of these addresses. */
    private static final List<IpAddressMatcher> CLOUDFLARE = Stream.of(
            "173.245.48.0/20", "103.21.244.0/22", "103.22.200.0/22", "103.31.4.0/22", "141.101.64.0/18",
            "108.162.192.0/18", "190.93.240.0/20", "188.114.96.0/20", "197.234.240.0/22", "198.41.128.0/17",
            "162.158.0.0/15", "104.16.0.0/13", "104.24.0.0/14", "172.64.0.0/13", "131.0.72.0/22",
            "2400:cb00::/32", "2606:4700::/32", "2803:f800::/32", "2405:b500::/32", "2405:8100::/32",
            "2a06:98c0::/29", "2c0f:f248::/32").map(IpAddressMatcher::new).toList();

    private static final Pattern INTERNAL = Pattern.compile(
            "localhost|::1|0:0:0:0:0:0:0:1|f[cd][0-9a-f]{2}:.*|fe[89ab][0-9a-f]:.*"
                    + "|(127|10)\\..*|192\\.168\\..*|169\\.254\\..*|172\\.(1[6-9]|2\\d|3[01])\\..*"
                    + "|100\\.(6[4-9]|[7-9]\\d|1[01]\\d|12[0-7])\\..*",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern IP_LITERAL =
            Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}|(?=.*:.*:)[0-9a-fA-F:.]{2,45}");

    private static final String UNKNOWN = "127.0.0.1";

    private ClientAddress() {
    }

    /**
     * @param trustedProxy whether every request is known to arrive through a proxy that appends to
     *                     X-Forwarded-For. A Cloudflare peer is recognised without it.
     */
    public static String resolve(HttpServletRequest request, boolean trustedProxy) {
        String peer = clean(request.getRemoteAddr());
        if (!trustedProxy && !isCloudflare(peer)) {
            return peer;
        }

        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            String[] chain = forwardedFor.split(",");
            for (int i = chain.length - 1; i >= 0; i--) {
                String candidate = clean(chain[i]);
                if (identifiesVisitor(candidate)) {
                    return candidate;
                }
            }
        }
        if (!trustedProxy) {
            return peer;
        }
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return clean(forwardedFor.split(",")[0]);
        }
        String realIp = request.getHeader("X-Real-IP");
        return realIp != null && !realIp.isBlank() ? clean(realIp) : peer;
    }

    /** False for internal and Cloudflare addresses, which say nothing about who the visitor is. */
    public static boolean identifiesVisitor(String ip) {
        return ip != null && IP_LITERAL.matcher(ip).matches()
                && !INTERNAL.matcher(ip).matches() && !isCloudflare(ip);
    }

    public static boolean isCloudflare(String ip) {
        if (ip == null || !IP_LITERAL.matcher(ip).matches()) {
            return false;
        }
        try {
            return CLOUDFLARE.stream().anyMatch(range -> range.matches(ip));
        } catch (IllegalArgumentException notAnAddress) {
            return false;
        }
    }

    /** Drops a port and IPv6 brackets; anything that is not an address becomes {@value #UNKNOWN}. */
    private static String clean(String raw) {
        if (raw == null) {
            return UNKNOWN;
        }
        String ip = raw.trim();
        if (ip.startsWith("[") && ip.contains("]")) {
            ip = ip.substring(1, ip.indexOf(']'));
        } else if (ip.contains(".") && ip.indexOf(':') == ip.lastIndexOf(':') && ip.contains(":")) {
            ip = ip.substring(0, ip.indexOf(':'));
        }
        return IP_LITERAL.matcher(ip).matches() ? ip : UNKNOWN;
    }
}
