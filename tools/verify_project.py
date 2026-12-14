#!/usr/bin/env python3
"""Static verification for AI-Council-Android.

Checks version consistency between app/build.gradle, key policy presence,
and that the local brain modules are wired. Exit 0 on success.
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
GRADLE = ROOT / "app" / "build.gradle"
SIGNALS = ROOT / "app" / "src" / "main" / "java" / "com" / "aicouncil" / "app" / "DeliberationSignals.java"

EXPECTED_VERSION = "5.0.0-alpha.1"
EXPECTED_CODE = 277

REQUIRED_POLICIES = [
    "VerdictClosurePolicy",
    "WinnersCursePolicy",
    "InformationCascadePolicy",
    "FreeRiderPolicy",
    "PathDependencePolicy",
    "LucasCritiquePolicy",
    "AdverseSelectionPolicy",
    "MoralHazardPolicy",
    "AutomationBiasPolicy",
    "JustWorldBiasPolicy",
    "ProjectionBiasPolicy",
    "DunningKrugerPolicy",
    "OptimismBiasPolicy",
    "NaiveRealismPolicy",
    "CruxPolicy",
    "EndowmentEffectPolicy",
    "MysideBiasPolicy",
    "FalsePrecisionPolicy",
    "IKEAEffectPolicy",
    "FocusingIllusionPolicy",
    "PeakEndRulePolicy",
    "ActionBiasPolicy",
    "NormalcyBiasPolicy",
    "BandwagonBiasPolicy",
    "IllusionOfControlPolicy",
    "ReactiveDevaluationPolicy",
    "ReversibilityPolicy",
    "StrawManPolicy",
    "ZeroSumBiasPolicy",
    "UnderdeterminationPolicy",
    "MotteAndBaileyPolicy",
    "AssumptionLedgerPolicy",
    "SemmelweisReflexPolicy",
    "ReactancePolicy",
    "SlipperySlopePolicy",
    "AdHominemPolicy",
    "WhataboutismPolicy",
    "MovingTheGoalpostsPolicy",
    "CircularReasoningPolicy",
    "PostHocPolicy",
    "ConfusionOfTheInversePolicy",
    "MiddleGroundFallacyPolicy",
    "AppealToConsequencesPolicy",
    "NoTrueScotsmanPolicy",
    "HastyGeneralizationPolicy",
    "CherryPickingPolicy",
    "TexasSharpshooterPolicy",
    "AppealToEmotionPolicy",
    "NirvanaFallacyPolicy",
    "GeneticFallacyPolicy",
    "DisconfirmationPolicy",
    "BurdenOfProofPolicy",
    "SpecialPleadingPolicy",
    "FalseEquivalencePolicy",
    "PropositionalFallacyPolicy",
    "EquivocationPolicy",
    "AppealToNaturePolicy",
    "AppealToTraditionPolicy",
    "AppealToPityPolicy",
    "RedHerringPolicy",
    "TuQuoquePolicy",
    "AppealToNoveltyPolicy",
    "SeenAndUnseenPolicy",
    "StreetlightPolicy",
    "AppealToFearPolicy",
    "PersonalIncredulityPolicy",
    "CompositionDivisionPolicy",
    "WeakAnalogyPolicy",
    "AppealToForcePolicy",
    "LoadedQuestionPolicy",
    "IsOughtPolicy",
    "RelativePrivationPolicy",
    "FallacyFallacyPolicy",
    "GishGallopPolicy",
    "IdentifiableVictimPolicy",
    "PoisoningTheWellPolicy",
    "WoozleEffectPolicy",
    "MoralLicensingPolicy",
    "DataDredgingPolicy",
    "CausalOversimplificationPolicy",
    "ImpactBiasPolicy",
    "LossAversionPolicy",
    "StatusQuoPolicy",
    "SunkCostPolicy",
    "OutsideViewPolicy",
    "PremortemPolicy",
    "CalibrationPolicy",
    "TailRiskPolicy",
    "ExpectedUtilityPolicy",
    "FrequencyIllusionPolicy",
    "GroupthinkPolicy",
    "IllusionOfExplanatoryDepthPolicy",
    "KillCriterionPolicy",
    "MissingMechanismPolicy",
    "CurseOfKnowledgePolicy",
    "PracticalSignificancePolicy",
    "AvailabilityCascadePolicy",
    "SurrogateEndpointPolicy",
    "ClusteringIllusionPolicy",
    "NegativityBiasPolicy",
    "BeliefPerseverancePolicy",
    "ConfoundingPolicy",
    "SkinInTheGamePolicy",
    "PublicationBiasPolicy",
    "IllusoryCorrelationPolicy",
    "AttributeSubstitutionPolicy",
    "AnswerContractPolicy",
    "WishfulThinkingPolicy",
    "BackfireEffectPolicy",
    "BetterThanAveragePolicy",
    "HotHandFallacyPolicy",
    "McNamaraFallacyPolicy",
    "SampleSizeNeglectPolicy",
    "ProbabilityNeglectPolicy",
    "DenominatorNeglectPolicy",
    "MentalAccountingPolicy",
    "IllusionOfValidityPolicy",
    "DecoyEffectPolicy",
    "ValueOfInformationPolicy",
    "ExternalValidityPolicy",
    "HyperbolicDiscountingPolicy",
    "CompromiseEffectPolicy",
    "CertaintyEffectPolicy",
    "ContrastEffectPolicy",
    "DefaultEffectPolicy",
    "ChoiceOverloadPolicy",
    "DurationNeglectPolicy",
    "EscalationOfCommitmentPolicy",
    "DisagreementDiagnosisPolicy",
    "HiddenProfilePolicy",
    "UnitBiasPolicy",
    "AnecdotalEvidencePolicy",
    "SurvivorshipBiasPolicy",
    "OutcomeBiasPolicy",
    "ComplexityBiasPolicy",
    "ReferenceClassForecastingPolicy",
    "ColliderBiasPolicy",
    "ThisTimeIsDifferentPolicy",
    "LawOfSmallNumbersPolicy",
    "RhymeAsReasonPolicy",
    "ErrorCostAsymmetryPolicy",
    "MotivatedReasoningPolicy",
    "AbsoluteRiskNeglectPolicy",
    "SteelmanPolicy",
    "InversionPolicy",
    "FermiDecompositionPolicy",
    "MultipleComparisonsPolicy",
    "DecisionFramePolicy",
    "ScenarioStressTestPolicy",
    "FeedbackEffectsPolicy",
    "UnknownUnknownsPolicy",
    "StrategicAnticipationPolicy",
    "AlternativeModelsPolicy",
    "NextObservationPolicy",
]

def main() -> int:
    errors: list[str] = []

    if not GRADLE.is_file():
        errors.append(f"missing {GRADLE}")
    else:
        text = GRADLE.read_text(encoding="utf-8")
        m_name = re.search(r"versionName\s+'([^']+)'", text)
        # Keep a stable local baseline while CI assigns a unique, monotonic versionCode.
        m_code = re.search(r"baseVersionCode\s*=\s*(\d+)", text)
        if not m_code:
            m_code = re.search(r"versionCode\s+(\d+)", text)
        name = m_name.group(1) if m_name else None
        code = int(m_code.group(1)) if m_code else None
        if name != EXPECTED_VERSION:
            errors.append(f"versionName mismatch: got {name!r}, expected {EXPECTED_VERSION!r}")
        if code != EXPECTED_CODE:
            errors.append(f"base versionCode mismatch: got {code}, expected {EXPECTED_CODE}")
        if "System.getenv('GITHUB_RUN_NUMBER')" not in text or "Math.max(baseVersionCode, ciBuildNumber)" not in text:
            errors.append("CI versionCode must increase monotonically using GITHUB_RUN_NUMBER")

    if not SIGNALS.is_file():
        errors.append(f"missing {SIGNALS}")
    else:
        signals = SIGNALS.read_text(encoding="utf-8")
        for policy in REQUIRED_POLICIES:
            if f"{policy}.detect" not in signals:
                errors.append(f"{policy} not wired into DeliberationSignals.detectAll")

    for name in ("MysideBiasPolicy.java", "FalsePrecisionPolicy.java", "EndowmentEffectPolicy.java", "IKEAEffectPolicy.java", "FocusingIllusionPolicy.java", "PeakEndRulePolicy.java", "ActionBiasPolicy.java", "NormalcyBiasPolicy.java", "BandwagonBiasPolicy.java", "IllusionOfControlPolicy.java", "ReactiveDevaluationPolicy.java", "ReversibilityPolicy.java", "StrawManPolicy.java", "ZeroSumBiasPolicy.java", "UnderdeterminationPolicy.java", "MotteAndBaileyPolicy.java", "AssumptionLedgerPolicy.java", "SemmelweisReflexPolicy.java", "ReactancePolicy.java", "SlipperySlopePolicy.java", "AdHominemPolicy.java", "WhataboutismPolicy.java", "MovingTheGoalpostsPolicy.java", "CircularReasoningPolicy.java", "PostHocPolicy.java", "ConfusionOfTheInversePolicy.java", "MiddleGroundFallacyPolicy.java", "AppealToConsequencesPolicy.java", "NoTrueScotsmanPolicy.java", "HastyGeneralizationPolicy.java", "CherryPickingPolicy.java", "TexasSharpshooterPolicy.java", "AppealToEmotionPolicy.java", "NirvanaFallacyPolicy.java", "GeneticFallacyPolicy.java", "DisconfirmationPolicy.java", "BurdenOfProofPolicy.java", "SpecialPleadingPolicy.java", "FalseEquivalencePolicy.java", "PropositionalFallacyPolicy.java", "EquivocationPolicy.java", "AppealToNaturePolicy.java", "AppealToTraditionPolicy.java", "AppealToPityPolicy.java", "RedHerringPolicy.java", "TuQuoquePolicy.java", "AppealToNoveltyPolicy.java", "SeenAndUnseenPolicy.java", "StreetlightPolicy.java", "AppealToFearPolicy.java", "PersonalIncredulityPolicy.java", "CompositionDivisionPolicy.java", "WeakAnalogyPolicy.java", "AppealToForcePolicy.java", "LoadedQuestionPolicy.java", "IsOughtPolicy.java", "RelativePrivationPolicy.java", "FallacyFallacyPolicy.java", "GishGallopPolicy.java", "IdentifiableVictimPolicy.java", "PoisoningTheWellPolicy.java", "WoozleEffectPolicy.java", "MoralLicensingPolicy.java", "DataDredgingPolicy.java", "CausalOversimplificationPolicy.java", "ImpactBiasPolicy.java", "FrequencyIllusionPolicy.java", "GroupthinkPolicy.java", "CoordinatorCue.java", "AvailabilityCascadePolicy.java", "SurrogateEndpointPolicy.java", "ClusteringIllusionPolicy.java", "NegativityBiasPolicy.java", "BeliefPerseverancePolicy.java", "ConfoundingPolicy.java", "SkinInTheGamePolicy.java", "PublicationBiasPolicy.java", "IllusoryCorrelationPolicy.java", "AttributeSubstitutionPolicy.java", "AnswerContractPolicy.java", "WishfulThinkingPolicy.java", "BackfireEffectPolicy.java", "BetterThanAveragePolicy.java", "HotHandFallacyPolicy.java", "McNamaraFallacyPolicy.java", "SampleSizeNeglectPolicy.java", "ProbabilityNeglectPolicy.java", "DenominatorNeglectPolicy.java",
            "MentalAccountingPolicy.java", "IllusionOfValidityPolicy.java", "DecoyEffectPolicy.java", "ValueOfInformationPolicy.java", "ExternalValidityPolicy.java", "HyperbolicDiscountingPolicy.java", "CompromiseEffectPolicy.java", "CertaintyEffectPolicy.java", "ContrastEffectPolicy.java", "DefaultEffectPolicy.java", "ChoiceOverloadPolicy.java", "DurationNeglectPolicy.java", "EscalationOfCommitmentPolicy.java", "DisagreementDiagnosisPolicy.java", "HiddenProfilePolicy.java", "UnitBiasPolicy.java", "AnecdotalEvidencePolicy.java", "SurvivorshipBiasPolicy.java", "OutcomeBiasPolicy.java", "ComplexityBiasPolicy.java", "ReferenceClassForecastingPolicy.java", "ColliderBiasPolicy.java", "ThisTimeIsDifferentPolicy.java", "LawOfSmallNumbersPolicy.java", "RhymeAsReasonPolicy.java", "ErrorCostAsymmetryPolicy.java", "MotivatedReasoningPolicy.java", "AbsoluteRiskNeglectPolicy.java", "SteelmanPolicy.java", "InversionPolicy.java", "FermiDecompositionPolicy.java", "MultipleComparisonsPolicy.java", "UnknownUnknownsPolicy.java", "NextObservationPolicy.java"):
        policy_path = ROOT / "app" / "src" / "main" / "java" / "com" / "aicouncil" / "app" / name
        if not policy_path.is_file():
            errors.append(f"missing {policy_path.name}")

    intel_path = ROOT / "app" / "src" / "main" / "java" / "com" / "aicouncil" / "app" / "DeliberationIntelligence.java"
    if not intel_path.is_file():
        errors.append("missing DeliberationIntelligence.java")
    else:
        intel = intel_path.read_text(encoding="utf-8")
        if "possible signal" not in intel or "isHypothesisSignal" not in intel:
            errors.append("confidence ceiling ignores English possible signal markers")
        if "CoordinatorCue.append" not in intel:
            errors.append("coordinator map does not apply CoordinatorCue")

    engine = ROOT / "app" / "src" / "main" / "java" / "com" / "aicouncil" / "app" / "CouncilExecutionEngine.java"
    if not engine.is_file():
        errors.append("missing CouncilExecutionEngine.java")
    elif "DecisionFramePolicy.block" not in engine.read_text(encoding="utf-8"):
        errors.append("decision frame is not injected before the models speak")

    activity = ROOT / "app" / "src" / "main" / "java" / "com" / "aicouncil" / "app" / "MainActivity.java"
    if not activity.is_file():
        errors.append("missing MainActivity.java")
    else:
        activity_text = activity.read_text(encoding="utf-8")
        if f'APP_VERSION = "{EXPECTED_VERSION}"' not in activity_text:
            errors.append(f"MainActivity APP_VERSION is not {EXPECTED_VERSION}")

    if errors:
        print("verify_project.py FAILED:")
        for e in errors:
            print(f"  - {e}")
        return 1

    print(f"verify_project.py OK — {EXPECTED_VERSION} / versionCode {EXPECTED_CODE}, {len(REQUIRED_POLICIES)} core policies wired")
    return 0

if __name__ == "__main__":
    sys.exit(main())
