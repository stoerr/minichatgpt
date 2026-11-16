package net.stoerr.minichatgpt;

import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;

/**
 * Bootstraps the Spring Boot application.
 */
@SpringBootApplication
@ConfigurationPropertiesScan(basePackageClasses = MiniChatGptProperties.class)
public class MiniChatGptApplication {

    public static void main(String[] args) {
        SpringApplication.run(MiniChatGptApplication.class, args);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
