package com.aicouncil.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Pattern;

/** Реестр инструментов агента: встроенные и MCP-коннекторы в одном месте. */
public final class ToolRegistry {
    private static final Pattern NAME = Pattern.compile("^[a-zA-Z0-9_-]{1,64}$");
    private final LinkedHashMap<String, Tool> tools = new LinkedHashMap<String, Tool>();

    public synchronized void register(Tool tool) {
        if (tool == null || tool.name() == null || !NAME.matcher(tool.name()).matches()) {
            throw new IllegalArgumentException("Недопустимое имя инструмента");
        }
        tools.put(tool.name(), tool);
    }

    public synchronized Tool get(String name) {
        return name == null ? null : tools.get(name);
    }

    public synchronized List<Tool> all() {
        return new ArrayList<Tool>(tools.values());
    }

    public synchronized int size() {
        return tools.size();
    }

    /** Удаляет все инструменты с данным префиксом (например, при отключении MCP-сервера). */
    public synchronized void unregisterPrefix(String prefix) {
        if (prefix == null || prefix.isEmpty()) return;
        java.util.Iterator<String> it = tools.keySet().iterator();
        while (it.hasNext()) if (it.next().startsWith(prefix)) it.remove();
    }

    /** Список инструментов в формате OpenAI function calling. */
    public synchronized JSONArray toOpenAiTools() throws Exception {
        JSONArray array = new JSONArray();
        for (Tool tool : tools.values()) {
            JSONObject function = new JSONObject();
            function.put("name", tool.name());
            function.put("description", tool.description());
            function.put("parameters", tool.inputSchema());
            JSONObject wrapper = new JSONObject();
            wrapper.put("type", "function");
            wrapper.put("function", function);
            array.put(wrapper);
        }
        return array;
    }
}
