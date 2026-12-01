package com.aicouncil.app;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Тесты read_url без сети: только валидация адресов и схема. */
public class UrlToolsTest {
    private static final ChatCompletionsClient.Cancellation NEVER = new ChatCompletionsClient.Cancellation() {
        @Override public boolean isCancelled() { return false; }
    };

    private ExecutorService pool;
    private Tool tool;

    @Before
    public void setUp() {
        pool = Executors.newSingleThreadExecutor();
        WebPageFetchClient fetcher = new WebPageFetchClient();
        tool = UrlTools.readUrl(new WebSearchService(pool, new WebSearchClient(), fetcher), fetcher);
    }

    @After
    public void tearDown() {
        pool.shutdownNow();
    }

    @Test
    public void toolContractIsStable() throws Exception {
        assertEquals("read_url", tool.name());
        assertFalse(tool.requiresConfirmation());
        assertEquals("url", tool.inputSchema().getJSONArray("required").getString(0));
    }

    @Test
    public void emptyUrlIsRejected() throws Exception {
        assertTrue(tool.execute(new JSONObject(), NEVER).startsWith("Ошибка"));
    }

    @Test
    public void localAndPlainHttpAddressesNeverReachTheNetwork() throws Exception {
        String[] blocked = {
                "http://example.com/",
                "http://127.0.0.1/",
                "https://localhost/",
                "https://192.168.1.10/admin",
                "file:///etc/passwd"
        };
        for (String url : blocked) {
            JSONObject args = new JSONObject();
            args.put("url", url);
            String result = tool.execute(args, NEVER);
            assertFalse("must not return page content for " + url, result.startsWith("Источник:"));
        }
    }
}
