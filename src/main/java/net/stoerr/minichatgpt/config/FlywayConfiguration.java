package net.stoerr.minichatgpt.config;

import net.stoerr.minichatgpt.service.DatabaseInitializationService;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class FlywayConfiguration {

    private final DatabaseInitializationService databaseInitializationService;

    public FlywayConfiguration(DatabaseInitializationService databaseInitializationService) {
        this.databaseInitializationService = databaseInitializationService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initialize() {
        databaseInitializationService.ensureDefaultProject();
    }
}
