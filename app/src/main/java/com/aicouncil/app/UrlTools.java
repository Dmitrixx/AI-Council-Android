package com.aicouncil.app;

import org.json.JSONObject;

/**
 * Инструмент read_url: чтение публичной веб-страницы. Безопасность (только публичные адреса, DNS pinning,
 * проверка редиректов, лимит размера) уже реализована в WebPageFetchClient и WebPageFetchPolicy.
 */
final class UrlTools {
    private static final int MAX_CHARS = 6000;

    private UrlTools() { }

    static Tool readUrl(final WebSearchService service, final WebPageFetchClient fetcher) {
        if (service == null || fetcher == null) throw new IllegalArgumentException("service and fetcher are required");
        final JSONObject schema;
        try {
            schema = new JSONObject("{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\","
                    + "\"description\":\"Полный https-адрес публичной страницы\"}},\"required\":[\"url\"]}");
        } catch (Exception e) {
            throw new IllegalStateException("schema", e);
        }
        return new Tool() {
            @Override public String name() { return "read_url"; }

            @Override public String description() {
                return "Читает текст одной публичной веб-страницы по https-адресу (например, из результатов web_search). "
                        + "Локальные и закрытые адреса недоступны; длинные страницы обрезаются.";
            }

            @Override public JSONObject inputSchema() { return schema; }

            @Override public boolean requiresConfirmation() { return false; }

            @Override
            public String execute(JSONObject arguments, final ChatCompletionsClient.Cancellation cancellation) {
                String url = arguments == null ? "" : arguments.optString("url", "").trim();
                if (url.isEmpty()) return "Ошибка: не указан адрес.";
                if (!WebPageFetchPolicy.isAllowedUrl(url)) {
                    return "Ошибка: адрес не разрешён (нужен публичный https-адрес).";
                }
                WebPageFetchClient.PageResponse page = fetcher.fetchHtml(url, new WebPageFetchClient.Cancellation() {
                    @Override public boolean isCancelled() { return cancellation != null && cancellation.isCancelled(); }
                });
                if (page == null || page.isEmpty()) {
                    return "Страница недоступна, не является HTML или превышает лимит размера.";
                }
                String text = service.htmlToReadableText(page.html);
                if (text == null || text.trim().isEmpty()) return "На странице нет читаемого текста.";
                if (text.length() > MAX_CHARS) text = text.substring(0, MAX_CHARS) + "\n…[текст обрезан]";
                return "Источник: " + page.finalUrl + "\n" + text;
            }
        };
    }
}
