package net.stoerr.minichatgpt.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import net.stoerr.minichatgpt.dto.AgentAnalyzeRequestDto;
import net.stoerr.minichatgpt.dto.AgentAnalyzeResponseDto;
import net.stoerr.minichatgpt.dto.AgentDto;
import net.stoerr.minichatgpt.dto.AgentMessageDto;
import net.stoerr.minichatgpt.service.AgentConfigService;
import net.stoerr.minichatgpt.service.AgentService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AgentControllerTest {

    private final AgentService agentService = mock(AgentService.class);
    private final AgentConfigService agentConfigService = mock(AgentConfigService.class);
    private final AgentController controller = new AgentController(agentService, agentConfigService);

    private static final String PROJECT = "project-1";

    @Test
    void deleteAgentReturnsNoContentAndDelegatesToService() {
        ResponseEntity<Void> response = controller.deleteAgent(PROJECT, "critic");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(response.getBody()).isNull();
        verify(agentConfigService).deleteAgent(PROJECT, "critic");
    }

    @Test
    void analyzeForwardsMessagesSystemPromptsAndCanvasToService() {
        when(agentService.analyze(org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn("agent reply");

        AgentAnalyzeRequestDto request = new AgentAnalyzeRequestDto(
                List.of(new AgentMessageDto("user", "hello")),
                "agent-specific prompt",
                "project system prompt",
                "# canvas content"
        );

        AgentAnalyzeResponseDto response = controller.analyze(request);

        assertThat(response.reply()).isEqualTo("agent reply");
        verify(agentService).analyze(request.messages(), "agent-specific prompt", "project system prompt", "# canvas content");
    }

    @Test
    void getDefaultAgentsDelegatesToService() {
        List<AgentDto> defaults = List.of(
                new AgentDto("critic", "🧐", "Critic", "prompt", false)
        );
        when(agentConfigService.getDefaultAgents()).thenReturn(defaults);

        List<AgentDto> result = controller.getDefaultAgents(PROJECT);

        assertThat(result).isEqualTo(defaults);
        verify(agentConfigService).getDefaultAgents();
    }
}
