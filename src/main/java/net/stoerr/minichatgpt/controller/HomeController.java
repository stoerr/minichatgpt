package net.stoerr.minichatgpt.controller;

import java.nio.file.Files;
import java.nio.file.Path;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Serves the main frontend entry point.
 */
@Controller
public class HomeController {

    private final MiniChatGptProperties properties;

    public HomeController(MiniChatGptProperties properties) {
        this.properties = properties;
    }

    @GetMapping("/")
    public ResponseEntity<Resource> home() {
        return resource("index.html", MediaType.TEXT_HTML);
    }

    @GetMapping("/favicon.ico")
    public ResponseEntity<Resource> favicon() {
        return resource("favicon.ico", MediaType.parseMediaType("image/x-icon"));
    }

    /**
     * The content type is set explicitly (rather than relying on content negotiation) because this
     * is a JSON API: {@code WebConfiguration} configures {@code application/json} as the default
     * media type so error responses from HTML-producing controllers serialize as JSON. Without an
     * explicit type here the frontend page would be mislabeled as JSON.
     */
    private ResponseEntity<Resource> resource(String name, MediaType mediaType) {
        Path path = properties.getServer().getStaticDir().resolve(name);
        if (!Files.exists(path)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, mediaType.toString())
                .body(new FileSystemResource(path));
    }
}
