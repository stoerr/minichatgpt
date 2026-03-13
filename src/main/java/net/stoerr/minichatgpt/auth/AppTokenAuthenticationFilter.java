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
 * Authenticates API requests that use the application access token.
 */
@Component
public class AppTokenAuthenticationFilter extends OncePerRequestFilter {

    private final MiniChatGptProperties properties;
    private final AuthenticationFailureHandler failureHandler;

    public AppTokenAuthenticationFilter(
            MiniChatGptProperties properties,
            AuthenticationFailureHandler failureHandler
    ) {
        this.properties = properties;
        this.failureHandler = failureHandler;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/api/")
                || path.startsWith("/api/health")
                || path.contains("/files");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String configuredToken = properties.getAuth().getToken();
        if (configuredToken == null || configuredToken.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }
        String suppliedToken = request.getHeader("X-APP-TOKEN");
        if (!constantEquals(configuredToken, suppliedToken)) {
            failureHandler.writeUnauthorized(response, "Invalid or missing X-APP-TOKEN header");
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
