# AgentOS 5.0.0-alpha.1

AgentOS is the single Android agent workspace. The 5.0 migration starts with the AgentOS launcher, Home workspace, a durable run-state contract, and a phased plan to replace legacy execution paths without discarding user data.

Architecture: [AGENTOS_5_ARCHITECTURE_RU.md](AGENTOS_5_ARCHITECTURE_RU.md). Migration plan: [AGENTOS_5_MIGRATION_PLAN_RU.md](AGENTOS_5_MIGRATION_PLAN_RU.md).

The previous AI Council engines remain as internal compatibility components until their useful capabilities are migrated and covered by tests.

---

# AI Council 4.0.1

The agent's MCP calls now require explicit user approval even when a remote server advertises `readOnlyHint`; in-flight MCP requests are cancellable, and mismatched JSON-RPC IDs or oversized responses are rejected. GitHub Actions now runs the agent JVM tests and explicitly enables the emulator's software CPU mode on Linux runners without KVM. Version: `4.0.1` / versionCode `269`.

# AI Council 4.0.0

The local council now ranks open frame gaps and names a single highest-leverage next observation instead of treating every caveat as equal. A verdict that closes without that observation, or without marking it unknown, stays a hypothesis. Naming the gap is not itself an error. The same note is injected before the models speak and shown again on the result. Version matches Gradle: `4.0.0` / versionCode `268`.

# AI Council 3.99.0

A local alternative models / model pluralism check now flags a verdict that treats one preferred model, mechanism, or explanatory framework as sufficient to close the decision without naming alternative models, checking robustness to model choice, or noting where models disagree. Naming the gap is not itself an error. The coordinator cannot close solely on a single model when model uncertainty is material. Version matches Gradle: `3.99.0` / versionCode `267`.

# AI Council 3.98.0

A local strategic anticipation / theory-of-mind check now flags a verdict that treats other agents' behavior as fixed or non-strategic (they will not change their actions, information, or incentives in response to our decision) without naming likely adaptive responses, the incentives they face, or higher-order beliefs. Naming the gap is not itself an error. The coordinator cannot close solely on a static reaction function when strategic interaction is material. Version matches Gradle: `3.98.0` / versionCode `266`.

# AI Council 3.97.0

A local unknown-unknowns / higher-order uncertainty check now flags a verdict that treats the decision problem as fully specified and known (all relevant factors, risks, and responses are in the model) without naming residual unknown unknowns, black-swan possibilities, model incompleteness, or the need for humility about what has not been considered. Naming the gap is not itself an error. The coordinator cannot close solely on a fully enumerated risk list when higher-order uncertainty is material. Version matches Gradle: `3.97.0` / versionCode `265`.

# AI Council 3.96.0

A local feedback / second-order effects check now flags a verdict that closes a decision on a direct first-order effect without naming feedback loops, adaptive responses of agents, or second-order consequences that could reverse or amplify the intended outcome. Naming the gap is not itself an error. The coordinator cannot close solely on first-order expected effects when system feedback is material. Version matches Gradle: `3.96.0` / versionCode `264`.

# AI Council 3.95.0

A local scenario / stress-test check now flags a verdict that closes a decision on a single expected or base-case forecast without naming alternative plausible scenarios, stress cases, or how robust the conclusion is under different futures. Naming the gap is not itself an error. The coordinator cannot close solely on one point forecast when residual uncertainty is material. Version matches Gradle: `3.95.0` / versionCode `263`.

# AI Council 3.94.0

The coordinator map is restored: on-device cues again tell the synthesizer which open gap blocks a label, instead of a blank placeholder. A new local check flags a verdict that closes a choice without saying which mistake is more expensive — a false start or a missed chance. The decision frame now lists that asymmetry as a closable gap. A «стоит ли …?» prompt still becomes action versus status quo, but the request to close the choice is no longer swallowed into the action. Naming the gap is not itself an error. Fluency and rhyme still cannot close a choice by themselves. Version matches Gradle: `3.94.0` / versionCode `262`.

# AI Council 3.93.0

A local rhyme-as-reason / processing-fluency check now flags a verdict that treats a fluent, easy-to-process, catchy, or rhyming claim as more true or decisive solely because of its form or fluency, without independent evidence or mechanism. Naming that gap is not itself an error. The coordinator cannot close solely on processing fluency or rhyme. Version matches Gradle: `3.93.0` / versionCode `261`.

# AI Council 3.92.0

Decision frame gains two more closable gaps for decision tasks: opportunity cost (what is given up / next-best alternative) and pre-mortem / kill criterion (failure mode + stop condition). Binary prompts of the form «стоит ли X?» / «should we X?» now extract the action and status quo as the two live options. The on-device check surfaces the stronger frame without a network call. A verdict that still closes while the top gap is open remains only a hypothesis. Naming the gap is not itself an error. Version matches Gradle: `3.92.0` / versionCode `260`.

# AI Council 3.91.0

A local decision frame is now computed from the question itself before any model speaks. It names the asked question, extracts explicit alternatives and magnitudes, and lists the missing ingredients of a closable choice: options (including leaving things as they are), scale, time horizon, who bears the loss, base rate, and a success metric. Experts receive that frame, and the on-device check shows it without a network call. A verdict that still closes while the top gap is open is only a hypothesis. Naming the gap is not itself an error. Key-assumption and threshold-effect signals now also reach the coordinator, which previously ignored them. Version matches Gradle: `3.91.0` / versionCode `259`.
