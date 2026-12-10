package net.stoerr.minichatgpt.config;

import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.config.annotation.ContentNegotiationConfigurer;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Configures static resources and MVC settings for the web application.
 */
@Configuration
public class WebConfiguration implements WebMvcConfigurer {

    private final MiniChatGptProperties properties;

    public WebConfiguration(MiniChatGptProperties properties) {
        this.properties = properties;
    }

    /** Runs chat replies off the request thread so the controller can send keepalives meanwhile. */
    @Bean(destroyMethod = "shutdown")
    ExecutorService chatExecutor() {
        return Executors.newCachedThreadPool();
    }

    @Override
    public void configureContentNegotiation(ContentNegotiationConfigurer configurer) {
        // This is a JSON API: ignore the request's Accept header and select the media type from
        // what the handler/converter can actually produce. Otherwise a request sent with
        // "Accept: text/html" (e.g. to an HTML-producing controller) would fail to write the
        // JSON error body with an HttpMediaTypeNotAcceptableException.
        //
        // A default content type is required here (ignoreAcceptHeader removes the Accept-header
        // strategy, leaving ContentNegotiationManager with none). JSON is the fallback; routes
        // that must serve something else (the frontend index.html) set their type explicitly.
        configurer.ignoreAcceptHeader(true);
        configurer.defaultContentType(MediaType.APPLICATION_JSON);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        try {
            Files.createDirectories(properties.getServer().getStaticDir());
        } catch (IOException ignored) {
            // Defer filesystem issues to request time.
        }
        String staticLocation = properties.getServer().getStaticDir().toAbsolutePath().normalize().toUri().toString();
        // Serve static assets without browser caching so that edits to the HTML/JS take effect
        // immediately on reload instead of showing a stale cached version.
        registry.addResourceHandler("/static/**")
                .addResourceLocations(staticLocation)
                .setCachePeriod(0);
        registry.addResourceHandler("/favicon.ico")
                .addResourceLocations(staticLocation)
                .setCachePeriod(0);
        // SPA fallback for the REST-style client-side routes (e.g. /project/<id>/chat/<id>),
        // so that reloading a deep link reopens the app instead of returning 404. This handler
        // is registered under /** so the more specific /static/** handler above takes precedence,
        // while API paths are handled by their own controllers. Anything not found falls back to
        // the SPA entry point; API and static paths are explicitly excluded.
        registry.addResourceHandler("/**")
                .addResourceLocations(staticLocation)
                .resourceChain(true)
                .addResolver(new PathResourceResolver() {
                    @Override
                    protected Resource getResource(String resourcePath, Resource location) throws IOException {
                        if (resourcePath.startsWith("api/") || resourcePath.startsWith("static/")
                                || resourcePath.equals("favicon.ico")) {
                            return null;
                        }
                        Resource requested = super.getResource(resourcePath, location);
                        if (requested != null && requested.exists()) {
                            return requested;
                        }
                        Resource index = super.getResource("index.html", location);
                        return index != null && index.exists() ? index : null;
                    }
                });
    }
}
