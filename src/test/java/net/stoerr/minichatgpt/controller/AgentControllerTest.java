package net.stoerr.minichatgpt.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import net.stoerr.minichatgpt.service.AgentConfigService;
import net.stoerr.minichatgpt.service.AgentService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AgentControllerTest {

    private final AgentService agentService = mock(AgentService.class);
    private final AgentConfigService agentConfigService = mock(AgentConfigService.class);
    private final AgentController controller = new AgentController(agentService, agentConfigService);

    @Test
    void deleteAgentReturnsNoContentAndDelegatesToService() {
        ResponseEntity<Void> response = controller.deleteAgent("critic");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(response.getBody()).isNull();
        verify(agentConfigService).deleteAgent("critic");
    }
}
