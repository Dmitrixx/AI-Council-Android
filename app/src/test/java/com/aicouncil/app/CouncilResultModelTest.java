package com.aicouncil.app;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Pure-Java contract tests for the structured result model consumed by Compose and Views. */
public class CouncilResultModelTest {
    private static String report() {
        return "✦ ИИ №1 · Основной эксперт\n\nПервый эксперт рекомендует вариант А. Он совпадает с исходными ограничениями.\n\n"
                + "────────────────────\n\n"
                + "✦ ИИ №2 · Независимый эксперт\n\nНезависимый эксперт проверил расчёт.\n\n"
                + "────────────────────\n\n"
                + "✦ ИИ №3 · Аудитор доказательств\n\nНеизвестно, изменится ли результат при новом условии.\n\n"
                + "────────────────────\n\n"
                + "🏁 ИТОГ КООРДИНАТОРА\n\nИтоговый вывод: вариант А надёжнее.";
    }

    @Test
    public void separatesThreeIndependentExpertsFromCoordinator() {
        long[] durations = {1200L, 900L, 1100L, 1500L};
        CouncilResultModel result = CouncilResultModel.parse("Сравнить варианты", 1, report(), durations);

        assertEquals(1, result.mode);
        assertEquals(3, result.experts.size());
        assertEquals("Основной эксперт", result.experts.get(0).role);
        assertEquals("Независимый эксперт", result.experts.get(1).role);
        assertEquals("Аудитор доказательств", result.experts.get(2).role);
        assertNotNull(result.coordinator);
        assertEquals("Координатор", result.coordinator.role);
        assertTrue(result.coordinator.coordinator);
        assertEquals("complete", result.experts.get(0).status);
        assertEquals(1200L, result.experts.get(0).durationMs);
        assertEquals(900L, result.experts.get(1).durationMs);
        assertEquals(1100L, result.experts.get(2).durationMs);
        assertEquals(1500L, result.coordinator.durationMs);
    }

    @Test
    public void preservesUncertaintyMarkersAndInterruptedStatus() {
        CouncilResultModel normal = CouncilResultModel.parse("Проверить условие", 1, report());
        assertTrue(normal.experts.get(0).markers.contains("Совпадает"));
        assertTrue(normal.experts.get(2).markers.contains("Неизвестно"));

        CouncilResultModel interrupted = CouncilResultModel.parse(
                "Проверить условие",
                3,
                "■ Остановлено пользователем. Ниже частичные ответы.\n\n✦ ИИ №1 · Основной эксперт\n\nЧастичный текст."
        );
        assertTrue(interrupted.interrupted);
        assertEquals("interrupted", interrupted.experts.get(0).status);
    }

    @Test
    public void marksCutOffExpertAnswerAsPartial() {
        CouncilResultModel result = CouncilResultModel.parse(
                "Длинная задача",
                3,
                "✦ ИИ №2 · Независимый эксперт\n\nОтвет частично обрезан лимитом токенов."
        );
        assertEquals("partial", result.experts.get(0).status);
        assertTrue(result.experts.get(0).truncated);
    }
}
