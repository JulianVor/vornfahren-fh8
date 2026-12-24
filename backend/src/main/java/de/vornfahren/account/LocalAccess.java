package de.vornfahren.account;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Kommt die Anfrage von diesem Rechner selbst? Weitergeleitete Anfragen zaehlen nicht, und der Name in der Adresse
 * muss localhost sein, damit keine fremde Webseite ihren eigenen Namen auf diesen Rechner zeigen lassen kann.
 */
@Component
public class LocalAccess {

    private static final Set<String> HOSTS = Set.of("localhost", "127.0.0.1", "[::1]", "::1", "0:0:0:0:0:0:0:1");

    private final boolean enabled;

    public LocalAccess(@Value("${vornfahren.auth.local-access:true}") boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isLocal(HttpServletRequest request) {
        if (!enabled || request.getHeader("X-Forwarded-For") != null || request.getHeader("Forwarded") != null
                || request.getHeader("X-Real-IP") != null || !HOSTS.contains(request.getServerName().toLowerCase())) {
            return false;
        }
        try {
            // remoteAddr ist eine Zahlenadresse, es wird also nichts nachgeschlagen
            return InetAddress.getByName(request.getRemoteAddr()).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
