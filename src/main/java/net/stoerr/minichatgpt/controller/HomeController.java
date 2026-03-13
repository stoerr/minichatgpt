package net.stoerr.minichatgpt.controller;

import java.nio.file.Files;
import java.nio.file.Path;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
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
        return resource("index.html");
    }

    @GetMapping("/favicon.ico")
    public ResponseEntity<Resource> favicon() {
        return resource("favicon.ico");
    }

    private ResponseEntity<Resource> resource(String name) {
        Path path = properties.getServer().getStaticDir().resolve(name);
        if (!Files.exists(path)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(new FileSystemResource(path));
    }
}
