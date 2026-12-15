package com.aicouncil.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure readiness gate for AgentOS four-slot demo teams.
 * Mirrors the constraints enforced by MainActivity before Deep Analysis starts.
 */
public final class AgentOSTeamReadiness {
    public static final int SLOT_COUNT = 4;

    public static final class Report {
        private final int configuredCount;
        private final List<Integer> missingSlots;
        private final List<Integer> invalidSlots;
        private final List<Integer> nonLocalSlots;
        private final List<Integer> notFreeSlots;
        private final boolean localOnlyEnabled;

        private Report(int configuredCount, List<Integer> missingSlots, List<Integer> invalidSlots,
                       List<Integer> nonLocalSlots, List<Integer> notFreeSlots, boolean localOnlyEnabled) {
            this.configuredCount = configuredCount;
            this.missingSlots = immutable(missingSlots);
            this.invalidSlots = immutable(invalidSlots);
            this.nonLocalSlots = immutable(nonLocalSlots);
            this.notFreeSlots = immutable(notFreeSlots);
            this.localOnlyEnabled = localOnlyEnabled;
        }

        private static List<Integer> immutable(List<Integer> values) {
            return Collections.unmodifiableList(new ArrayList<>(values));
        }

        public int getConfiguredCount() { return configuredCount; }
        public List<Integer> getMissingSlots() { return missingSlots; }
        public List<Integer> getInvalidSlots() { return invalidSlots; }
        public List<Integer> getNonLocalSlots() { return nonLocalSlots; }
        public List<Integer> getNotFreeSlots() { return notFreeSlots; }
        public boolean isLocalOnlyEnabled() { return localOnlyEnabled; }

        public boolean isReady() {
            return missingSlots.isEmpty() && invalidSlots.isEmpty()
                    && nonLocalSlots.isEmpty() && notFreeSlots.isEmpty();
        }

        public String getSummary() {
            if (isReady()) return "4/4 URL и моделей заполнены; ограничения бесплатного и локального режимов соблюдены.";
            List<String> reasons = new ArrayList<>();
            if (!missingSlots.isEmpty()) reasons.add("Не настроены: " + format(missingSlots));
            if (!invalidSlots.isEmpty()) reasons.add("Недопустимые URL: " + format(invalidSlots));
            if (!notFreeSlots.isEmpty()) reasons.add("Не отмечены бесплатными: " + format(notFreeSlots));
            if (!nonLocalSlots.isEmpty()) reasons.add("Не локальные для Local Only: " + format(nonLocalSlots));
            return join(reasons, " · ");
        }

        private static String format(List<Integer> zeroBased) {
            List<String> labels = new ArrayList<>();
            for (Integer slot : zeroBased) labels.add("ИИ №" + (slot + 1));
            return join(labels, ", ");
        }

        /** Avoid String.join(): Android added it only at API 26 while this app supports API 23. */
        private static String join(List<String> values, String delimiter) {
            StringBuilder result = new StringBuilder();
            for (String value : values) {
                if (result.length() > 0) result.append(delimiter);
                result.append(value);
            }
            return result.toString();
        }
    }

    private AgentOSTeamReadiness() { }

    public static Report evaluate(String[] endpoints, String[] models, boolean freeOnly,
                                 boolean[] freeProviders, boolean localOnly) {
        List<Integer> missing = new ArrayList<>();
        List<Integer> invalid = new ArrayList<>();
        List<Integer> nonLocal = new ArrayList<>();
        List<Integer> notFree = new ArrayList<>();
        int configuredCount = 0;

        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            String endpoint = valueAt(endpoints, slot);
            String model = valueAt(models, slot);
            boolean hasFields = !endpoint.trim().isEmpty() && !model.trim().isEmpty();
            if (!hasFields) {
                missing.add(slot);
                continue;
            }
            configuredCount++;
            if (!EndpointPolicy.isAllowedApiBase(endpoint)) {
                invalid.add(slot);
                continue;
            }
            if (freeOnly && !booleanAt(freeProviders, slot)) notFree.add(slot);
            if (localOnly && !EndpointPolicy.isLocalEndpoint(endpoint)) nonLocal.add(slot);
        }
        return new Report(configuredCount, missing, invalid, nonLocal, notFree, localOnly);
    }

    private static String valueAt(String[] values, int index) {
        return values != null && index < values.length && values[index] != null ? values[index] : "";
    }

    private static boolean booleanAt(boolean[] values, int index) {
        return values != null && index < values.length && values[index];
    }
}
