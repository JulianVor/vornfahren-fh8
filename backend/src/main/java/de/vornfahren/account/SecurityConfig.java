package de.vornfahren.account;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.rememberme.TokenBasedRememberMeServices;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Alles unter /api verlangt eine Anmeldung, ausser Ersteinrichtung, Registrieren, Anmelden und dem Verbinden des Plugins.
 * Angemeldet bleibt man ueber eine Sitzung und eine unterschriebene Kennung, die auch einen Neustart der Anwendung
 * ueberdauert; das Plugin sendet mit seinem Schluessel.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    static final int REMEMBER_DAYS = 30;

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService userDetailsService(AccountService accounts) {
        return email -> accounts.findByEmail(email).orElseThrow(() -> new UsernameNotFoundException("Unbekanntes Konto"));
    }

    @Bean
    TokenBasedRememberMeServices rememberMeServices(JdbcClient jdbc, UserDetailsService users) {
        var services = new TokenBasedRememberMeServices(rememberKey(jdbc), users);
        services.setAlwaysRemember(true);
        services.setCookieName("VFREMEMBER");
        services.setTokenValiditySeconds(REMEMBER_DAYS * 24 * 60 * 60);
        services.setCookieCustomizer(cookie -> cookie.setAttribute("SameSite", "Lax"));
        return services;
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, TokenBasedRememberMeServices rememberMe, PluginKeyService keys) throws Exception {
        PathPatternRequestMatcher.Builder paths = PathPatternRequestMatcher.withDefaults();
        // Das Plugin meldet sich nicht an: Verbinden ist offen, Senden und Nachfragen gehen nur mit seinem Schluessel
        RequestMatcher pluginSync = paths.matcher(HttpMethod.POST, "/api/fh/sync");
        RequestMatcher pluginProgress = paths.matcher(HttpMethod.GET, "/api/fh/sync/progress");
        RequestMatcher fileList = paths.matcher(HttpMethod.GET, "/api/fh/files");
        RequestMatcher fileUpload = paths.matcher(HttpMethod.PUT, "/api/fh/files");
        RequestMatcher withKey = new OrRequestMatcher(pluginSync, pluginProgress, fileList, fileUpload);
        RequestMatcher connect = paths.matcher(HttpMethod.POST, "/api/fh/connect");
        RequestMatcher collectKey = paths.matcher(HttpMethod.POST, "/api/fh/connect/key");
        // Ohne CSRF-Kennung nur, was ohne Sitzung auskommt
        RequestMatcher signedSync = request -> (pluginSync.matches(request) || fileUpload.matches(request))
                && PluginKeyFilter.bearer(request) != null;
        return http
                .addFilterBefore(new PluginKeyFilter(withKey, keys), AuthorizationFilter.class)
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/auth/status", "/api/auth/login", "/api/auth/setup", "/api/auth/register", "/error")
                        .permitAll()
                        .requestMatchers(connect, collectKey).permitAll()
                        .requestMatchers(withKey).access((auth, context) -> new AuthorizationDecision(
                                context.getRequest().getAttribute(PluginKeyFilter.AUTHENTICATED) != null))
                        .anyRequest().authenticated())
                .csrf(csrf -> csrf.spa().ignoringRequestMatchers(signedSync, connect, collectKey))
                .rememberMe(r -> r.rememberMeServices(rememberMe).key(rememberMe.getKey()))
                .logout(logout -> logout.logoutUrl("/api/auth/logout")
                        .logoutSuccessHandler((request, response, auth) -> response.setStatus(HttpServletResponse.SC_NO_CONTENT)))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((request, response, failure) ->
                                problem(response, 401, "Nicht angemeldet", "Bitte anmelden."))
                        .accessDeniedHandler((request, response, failure) -> problem(response, 403, "Nicht erlaubt",
                                "Die Anfrage wurde abgewiesen. Bitte laden Sie die Seite neu.")))
                .build();
    }

    /** Fehler im selben Format wie in ApiExceptionHandler; die Texte stehen fest und brauchen keine Maskierung. */
    private static void problem(HttpServletResponse response, int status, String title, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"status\":" + status + ",\"title\":\"" + title + "\",\"detail\":\"" + detail + "\"}");
    }

    private static String rememberKey(JdbcClient jdbc) {
        byte[] random = new byte[48];
        new SecureRandom().nextBytes(random);
        jdbc.sql("INSERT INTO app_secrets (name, value) VALUES ('remember-me', :value) ON CONFLICT (name) DO NOTHING")
                .param("value", Base64.getUrlEncoder().withoutPadding().encodeToString(random)).update();
        return jdbc.sql("SELECT value FROM app_secrets WHERE name = 'remember-me'").query(String.class).single();
    }
}
