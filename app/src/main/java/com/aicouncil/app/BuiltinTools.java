package com.aicouncil.app;

import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.MathContext;

/** Встроенные инструменты агента: калькулятор, веб-поиск, вызов совета. */
public final class BuiltinTools {
    private BuiltinTools() { }

    /** Мост к существующему совету: реализуется в MainActivity (блокирующий вызов в фоновом потоке). */
    public interface CouncilBridge {
        String ask(String question, String mode, ChatCompletionsClient.Cancellation cancellation) throws Exception;
    }

    private abstract static class SimpleTool implements Tool {
        private final String name, description;
        private final JSONObject schema;
        private final boolean confirm;

        SimpleTool(String name, String description, String schemaJson, boolean confirm) {
            this.name = name;
            this.description = description;
            this.confirm = confirm;
            try { this.schema = new JSONObject(schemaJson); }
            catch (Exception e) { throw new IllegalStateException("schema", e); }
        }

        @Override public String name() { return name; }
        @Override public String description() { return description; }
        @Override public JSONObject inputSchema() { return schema; }
        @Override public boolean requiresConfirmation() { return confirm; }
    }

    public static Tool calculator() {
        return new SimpleTool("calculate",
                "Точно вычисляет арифметическое выражение: + - * / ^ и скобки. Единицы измерения не поддерживаются.",
                "{\"type\":\"object\",\"properties\":{\"expression\":{\"type\":\"string\",\"description\":\"Например: (12.5+3)*4/5\"}},\"required\":[\"expression\"]}",
                false) {
            @Override public String execute(JSONObject args, ChatCompletionsClient.Cancellation c) {
                String expr = args.optString("expression", "").trim();
                if (expr.isEmpty() || expr.length() > 200) return "Ошибка: пустое или слишком длинное выражение.";
                try {
                    double value = new Parser(expr.replace(',', '.').replace('×', '*').replace('÷', '/')).parse();
                    if (Double.isNaN(value) || Double.isInfinite(value) || Math.abs(value) > 1e300) {
                        return "Ошибка: результат вне допустимого диапазона.";
                    }
                    return BigDecimal.valueOf(value).round(MathContext.DECIMAL64).stripTrailingZeros().toPlainString();
                } catch (ArithmeticException e) {
                    return "Ошибка: " + e.getMessage();
                } catch (RuntimeException e) {
                    return "Ошибка: неподдерживаемый синтаксис выражения.";
                }
            }
        };
    }

    public static Tool webSearch(final WebSearchService service, final String braveKey, final String tavilyKey) {
        if (service == null) throw new IllegalArgumentException("service");
        return new SimpleTool("web_search",
                "Ищет в интернете (Brave/Tavily при наличии ключей, Wikipedia, DuckDuckGo). Возвращает ранжированные источники со ссылками.",
                "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\",\"description\":\"Короткий поисковый запрос\"}},\"required\":[\"query\"]}",
                false) {
            @Override public String execute(JSONObject args, final ChatCompletionsClient.Cancellation c) {
                String query = args.optString("query", "").trim();
                if (query.isEmpty()) return "Ошибка: пустой запрос.";
                String result = service.search(query, 1, braveKey, tavilyKey, new WebSearchService.Cancellation() {
                    @Override public boolean isCancelled() { return c != null && c.isCancelled(); }
                }, null);
                return result.isEmpty() ? "Поиск не вернул результатов." : result;
            }
        };
    }

    public static Tool askCouncil(final CouncilBridge bridge) {
        if (bridge == null) throw new IllegalArgumentException("bridge");
        return new SimpleTool("ask_council",
                "Запускает многоэкспертный совет (3 независимых эксперта + координатор) для сложного или спорного вопроса. Дорого по времени и токенам.",
                "{\"type\":\"object\",\"properties\":{\"question\":{\"type\":\"string\"},\"mode\":{\"type\":\"string\",\"enum\":[\"quick\",\"council\",\"audit\",\"deep\"]}},\"required\":[\"question\"]}",
                false) {
            @Override public String execute(JSONObject args, ChatCompletionsClient.Cancellation c) throws Exception {
                String question = args.optString("question", "").trim();
                if (question.isEmpty()) return "Ошибка: пустой вопрос.";
                String mode = args.optString("mode", "council");
                return bridge.ask(question, mode, c);
            }
        };
    }

    /** Рекурсивный разбор: + - * / ^ (правоассоциативная), унарный минус, скобки. */
    private static final class Parser {
        private final String s;
        private int pos;

        Parser(String s) { this.s = s; }

        double parse() {
            double v = expression();
            skip();
            if (pos != s.length()) throw new IllegalArgumentException("unexpected");
            return v;
        }

        private void skip() { while (pos < s.length() && s.charAt(pos) == ' ') pos++; }

        private boolean eat(char ch) {
            skip();
            if (pos < s.length() && s.charAt(pos) == ch) { pos++; return true; }
            return false;
        }

        private double expression() {
            double v = term();
            while (true) {
                if (eat('+')) v += term();
                else if (eat('-')) v -= term();
                else return v;
            }
        }

        private double term() {
            double v = factor();
            while (true) {
                if (eat('*')) v *= factor();
                else if (eat('/')) {
                    double d = factor();
                    if (d == 0) throw new ArithmeticException("деление на ноль");
                    v /= d;
                } else return v;
            }
        }

        private double factor() {
            if (eat('+')) return factor();
            if (eat('-')) return -factor();
            double base = primary();
            if (eat('^')) return Math.pow(base, factor());
            return base;
        }

        private double primary() {
            if (eat('(')) {
                double v = expression();
                if (!eat(')')) throw new IllegalArgumentException("paren");
                return v;
            }
            skip();
            int start = pos;
            while (pos < s.length() && (Character.isDigit(s.charAt(pos)) || s.charAt(pos) == '.')) pos++;
            if (start == pos) throw new IllegalArgumentException("number");
            return Double.parseDouble(s.substring(start, pos));
        }
    }
}
