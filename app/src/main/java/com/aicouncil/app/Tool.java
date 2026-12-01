package com.aicouncil.app;

import org.json.JSONObject;

/**
 * Инструмент, который агент может вызвать. Android-независимый контракт.
 * Имя должно соответствовать ^[a-zA-Z0-9_-]{1,64}$ (требование OpenAI-совместимых API).
 */
public interface Tool {
    String name();

    /** Понятное модели описание: что делает инструмент и когда его вызывать. */
    String description();

    /** JSON Schema параметров (type=object). */
    JSONObject inputSchema();

    /** true — перед выполнением нужно подтверждение пользователя (запись, отправка, удаление). */
    boolean requiresConfirmation();

    /** Выполняет инструмент. Возвращаемый текст считается НЕДОВЕРЕННЫМ и передаётся модели как данные. */
    String execute(JSONObject arguments, ChatCompletionsClient.Cancellation cancellation) throws Exception;
}
