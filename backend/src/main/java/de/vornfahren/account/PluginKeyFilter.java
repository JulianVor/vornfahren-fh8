package de.vornfahren.account;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Meldet eine Anfrage des Plugins mit seinem Schluessel an, nur fuer diesen einen Aufruf und nur zum Senden (Daten und
 * Dateien) und zum Nachfragen dazu. Ueberall sonst gilt der Schluessel nichts.
 */
class PluginKeyFilter extends OncePerRequestFilter {

    static final String AUTHENTICATED = PluginKeyFilter.class.getName();

    private final RequestMatcher target;
    private final PluginKeyService keys;

    PluginKeyFilter(RequestMatcher target, PluginKeyService keys) {
        this.target = target;
        this.keys = keys;
    }

    static String bearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        return header != null && header.startsWith("Bearer ") ? header.substring(7).strip() : null;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = bearer(request);
        if (key != null && target.matches(request)) {
            keys.authenticate(key).ifPresent(account -> {
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(account, null, account.getAuthorities()));
                SecurityContextHolder.setContext(context);
                request.setAttribute(AUTHENTICATED, true);
            });
        }
        chain.doFilter(request, response);
    }
}
