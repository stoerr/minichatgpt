package net.stoerr.minichatgpt.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates sync API requests that use the sync token.
 */
@Component
public class SyncTokenAuthenticationFilter extends OncePerRequestFilter {

    private final MiniChatGptProperties properties;
    private final AuthenticationFailureHandler failureHandler;

    public SyncTokenAuthenticationFilter(
            MiniChatGptProperties properties,
            AuthenticationFailureHandler failureHandler
    ) {
        this.properties = properties;
        this.failureHandler = failureHandler;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().contains("/files");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String configuredToken = properties.getSync().getToken();
        if (configuredToken == null || configuredToken.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }
        String suppliedToken = request.getHeader("X-Sync-Token");
        if (!constantEquals(configuredToken, suppliedToken)) {
            failureHandler.writeUnauthorized(response, "Invalid or missing X-Sync-Token header");
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean constantEquals(String left, String right) {
        if (right == null) {
            return false;
        }
        return MessageDigest.isEqual(left.getBytes(StandardCharsets.UTF_8), right.getBytes(StandardCharsets.UTF_8));
    }
}
