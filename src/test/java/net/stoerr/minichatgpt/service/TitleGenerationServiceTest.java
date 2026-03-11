package net.stoerr.minichatgpt.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TitleGenerationServiceTest {

    private final TitleGenerationService service = new TitleGenerationService();

    @Test
    void usesFirstLineAndLimitsToFiveWords() {
        String title = service.titleFor("One two three four five six\nsecond line");

        assertThat(title).isEqualTo("One two three four five");
    }

    @Test
    void trimsWhitespaceAndFallsBackForBlankInput() {
        assertThat(service.titleFor("   many   spaces here   ")).isEqualTo("many spaces here");
        assertThat(service.titleFor("   ")).isEqualTo("Untitled conversation");
        assertThat(service.titleFor(null)).isEqualTo("Untitled conversation");
    }
}
