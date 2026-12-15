package net.stoerr.minichatgpt.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import net.stoerr.minichatgpt.dto.AdvisorAnalyzeRequestDto;
import net.stoerr.minichatgpt.dto.AdvisorAnalyzeResponseDto;
import net.stoerr.minichatgpt.dto.AdvisorDto;
import net.stoerr.minichatgpt.dto.AdvisorMessageDto;
import net.stoerr.minichatgpt.service.AdvisorConfigService;
import net.stoerr.minichatgpt.service.AdvisorService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AdvisorControllerTest {

    private final AdvisorService advisorService = mock(AdvisorService.class);
    private final AdvisorConfigService advisorConfigService = mock(AdvisorConfigService.class);
    private final AdvisorController controller = new AdvisorController(advisorService, advisorConfigService);

    private static final String PROJECT = "project-1";

    @Test
    void deleteAdvisorReturnsNoContentAndDelegatesToService() {
        ResponseEntity<Void> response = controller.deleteAdvisor(PROJECT, "critic");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(response.getBody()).isNull();
        verify(advisorConfigService).deleteAdvisor(PROJECT, "critic");
    }

    @Test
    void analyzeForwardsMessagesSystemPromptsAndCanvasToService() {
        when(advisorService.analyze(org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn("advisor reply");

        AdvisorAnalyzeRequestDto request = new AdvisorAnalyzeRequestDto(
                List.of(new AdvisorMessageDto("user", "hello")),
                "advisor-specific prompt",
                "project system prompt",
                "# canvas content"
        );

        AdvisorAnalyzeResponseDto response = controller.analyze(request);

        assertThat(response.reply()).isEqualTo("advisor reply");
        verify(advisorService).analyze(request.messages(), "advisor-specific prompt", "project system prompt", "# canvas content");
    }

    @Test
    void getDefaultAdvisorsDelegatesToService() {
        List<AdvisorDto> defaults = List.of(
                new AdvisorDto("critic", "🧐", "Critic", "prompt", false)
        );
        when(advisorConfigService.getDefaultAdvisors()).thenReturn(defaults);

        List<AdvisorDto> result = controller.getDefaultAdvisors(PROJECT);

        assertThat(result).isEqualTo(defaults);
        verify(advisorConfigService).getDefaultAdvisors();
    }
}
