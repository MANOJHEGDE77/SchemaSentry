package com.schemasentry.common;

import org.springframework.stereotype.Component;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;

@Component
public class HostSafetyValidator {

    private final AppProperties properties;

    public HostSafetyValidator(AppProperties properties) {
        this.properties = properties;
    }

    public void validateHost(String host) {
        if (host == null || host.isBlank()) {
            throw ApiException.badRequest("INVALID_HOST", "Database host is required.");
        }
        String trimmed = host.trim();
        if (trimmed.contains("/") || trimmed.contains("://") || trimmed.contains(" ") || trimmed.contains(";")) {
            throw ApiException.badRequest("INVALID_HOST", "Database host must be a valid hostname or IP address.");
        }

        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(trimmed);
        } catch (UnknownHostException e) {
            // Allow validation to defer unreachable errors to connection test if private DNS isn't resolvable yet
            if (!properties.security().allowPrivateDbHosts()) {
                throw ApiException.badRequest("INVALID_HOST", "Database host could not be resolved.");
            }
            return;
        }

        for (InetAddress addr : addresses) {
            if (isCloudMetadataOrLinkLocal(addr)) {
                throw ApiException.badRequest("BLOCKED_HOST", "Link-local and cloud metadata addresses are not allowed.");
            }
            if (!properties.security().allowPrivateDbHosts()) {
                if (addr.isLoopbackAddress() || addr.isSiteLocalAddress() || addr.isAnyLocalAddress()
                        || isIpv6UniqueLocal(addr)) {
                    throw ApiException.badRequest("BLOCKED_HOST",
                            "Private, loopback, and internal network hosts are disabled by policy.");
                }
            }
        }
    }

    private boolean isCloudMetadataOrLinkLocal(InetAddress addr) {
        if (addr.isLinkLocalAddress() || addr.isMulticastAddress()) {
            return true;
        }
        if (addr instanceof Inet4Address ipv4) {
            byte[] b = ipv4.getAddress();
            int first = b[0] & 0xFF;
            int second = b[1] & 0xFF;
            // 169.254.0.0/16 (AWS/GCP/Azure IMDS) and 100.64.0.0/10 carrier-grade NAT metadata range
            if (first == 169 && second == 254) return true;
            if (first == 100 && second == 100 && (b[2] & 0xFF) == 100 && (b[3] & 0xFF) == 200) return true;
        }
        return false;
    }

    private boolean isIpv6UniqueLocal(InetAddress addr) {
        if (addr instanceof Inet6Address ipv6) {
            int first = ipv6.getAddress()[0] & 0xFF;
            return (first & 0xFE) == 0xFC;
        }
        return false;
    }
}
