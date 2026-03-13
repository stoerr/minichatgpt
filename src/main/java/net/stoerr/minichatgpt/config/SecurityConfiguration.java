package net.stoerr.minichatgpt.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.stoerr.minichatgpt.auth.AppTokenAuthenticationFilter;
import net.stoerr.minichatgpt.auth.AuthenticationFailureHandler;
import net.stoerr.minichatgpt.auth.SyncTokenAuthenticationFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Configures Spring Security for token-based API access.
 */
@Configuration
public class SecurityConfiguration {

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            AppTokenAuthenticationFilter appTokenAuthenticationFilter,
            SyncTokenAuthenticationFilter syncTokenAuthenticationFilter
    ) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable);
        http.formLogin(AbstractHttpConfigurer::disable);
        http.httpBasic(AbstractHttpConfigurer::disable);
        http.logout(AbstractHttpConfigurer::disable);
        http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        http.addFilterBefore(syncTokenAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        http.addFilterBefore(appTokenAuthenticationFilter, SyncTokenAuthenticationFilter.class);
        http.headers(Customizer.withDefaults());
        return http.build();
    }

    @Bean
    AuthenticationFailureHandler authenticationFailureHandler(ObjectMapper objectMapper) {
        return new AuthenticationFailureHandler(objectMapper);
    }
}
