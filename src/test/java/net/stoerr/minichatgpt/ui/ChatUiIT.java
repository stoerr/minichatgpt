package net.stoerr.minichatgpt.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.assertions.PlaywrightAssertions;
import com.microsoft.playwright.options.WaitForSelectorState;
import net.stoerr.minichatgpt.MiniChatGptApplication;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Browser test (Playwright): create a chat, exchange two messages with the real AI, delete the conversation.
 *
 * <p>Default: starts a temporary server (in-memory DB) on a random port; needs {@code OPENAI_API_KEY}.
 * Run with {@code mvn verify -Dit.test=ChatUiIT}.
 *
 * <p>Against an existing installation: {@code -Dui.baseUrl=http://127.0.0.1:3010 -Dui.appToken=<APP_TOKEN>}
 * (that server needs its own working OpenAI key). {@code -Dui.headed=true} shows the browser.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ChatUiIT {

    private static final double REPLY_TIMEOUT_MS = 90_000;

    private ConfigurableApplicationContext server;
    private String baseUrl;
    private String appToken;
    private Playwright playwright;
    private Browser browser;

    @BeforeAll
    void setUp() {
        baseUrl = System.getProperty("ui.baseUrl");
        appToken = System.getProperty("ui.appToken", "test-token");
        if (baseUrl == null || baseUrl.isBlank()) {
            assumeTrue(System.getenv("OPENAI_API_KEY") != null && !System.getenv("OPENAI_API_KEY").isBlank(),
                    "OPENAI_API_KEY not set");
            server = new SpringApplicationBuilder(MiniChatGptApplication.class).run(
                    "--server.port=0",
                    "--spring.datasource.url=jdbc:h2:mem:minichatgpt-ui;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                    "--minichatgpt.auth.token=" + appToken,
                    "--minichatgpt.sync.token=sync-token");
            baseUrl = "http://127.0.0.1:" + server.getEnvironment().getProperty("local.server.port");
        }
        playwright = Playwright.create();
        browser = playwright.chromium().launch(new com.microsoft.playwright.BrowserType.LaunchOptions()
                .setHeadless(!Boolean.getBoolean("ui.headed")));
    }

    @AfterAll
    void tearDown() {
        if (browser != null) browser.close();
        if (playwright != null) playwright.close();
        if (server != null) server.close();
    }

    @Test
    void createChatExchangeTwoMessagesAndDelete() {
        try (BrowserContext context = browser.newContext()) {
            context.addInitScript("localStorage.setItem('minichatgpt_token', " + jsString(appToken) + ");");
            Page page = context.newPage();
            page.setDefaultTimeout(15_000);
            page.onDialog(dialog -> dialog.accept()); // confirm("Delete this conversation permanently?")
            page.navigate(baseUrl + "/");

            Locator items = page.locator("#conversationList .list-group-item");
            page.waitForLoadState(com.microsoft.playwright.options.LoadState.NETWORKIDLE); // initial list load
            int before = items.count();

            page.click("#newConversationBtn");

            send(page, "What is the capital of France? Answer with just the city name.", 1);
            assertThat(reply(page, 0)).containsIgnoringCase("Paris");

            send(page, "And what is the capital of Italy? Answer with just the city name.", 2);
            assertThat(reply(page, 1)).containsIgnoringCase("Rome");

            assertThat(page.locator(".chat-message.user").count()).isEqualTo(2);
            assertThat(page.locator(".chat-message.assistant").count()).isEqualTo(2);
            assertThat(items.count()).isEqualTo(before + 1);

            page.click("#deleteBtn");
            PlaywrightAssertions.assertThat(items).hasCount(before);
            PlaywrightAssertions.assertThat(page.locator("#messageList .chat-message")).hasCount(0);
        }
    }

    private void send(Page page, String text, int expectedAssistantMessages) {
        page.fill("#messageInput", text);
        page.click("#messageForm button[type=submit]");
        page.locator(".chat-message.assistant").nth(expectedAssistantMessages - 1)
                .waitFor(new Locator.WaitForOptions().setTimeout(REPLY_TIMEOUT_MS));
        page.locator("#chatSpinner").waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.HIDDEN).setTimeout(REPLY_TIMEOUT_MS));
    }

    private String reply(Page page, int index) {
        return page.locator(".chat-message.assistant").nth(index).innerText();
    }

    private static String jsString(String value) {
        return "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'";
    }
}
