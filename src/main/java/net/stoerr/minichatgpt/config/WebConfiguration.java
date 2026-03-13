package net.stoerr.minichatgpt.config;

import java.io.IOException;
import java.nio.file.Files;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Configures static resources and MVC settings for the web application.
 */
@Configuration
public class WebConfiguration implements WebMvcConfigurer {

    private final MiniChatGptProperties properties;

    public WebConfiguration(MiniChatGptProperties properties) {
        this.properties = properties;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        try {
            Files.createDirectories(properties.getServer().getStaticDir());
        } catch (IOException ignored) {
            // Defer filesystem issues to request time.
        }
        String staticLocation = properties.getServer().getStaticDir().toAbsolutePath().normalize().toUri().toString();
        registry.addResourceHandler("/static/**").addResourceLocations(staticLocation);
        registry.addResourceHandler("/favicon.ico").addResourceLocations(staticLocation);
    }
}
