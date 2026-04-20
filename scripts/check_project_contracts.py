#!/usr/bin/env python3
from __future__ import annotations

from pathlib import Path
import re
import sys


REPO = Path(__file__).resolve().parent.parent
PROJECT_ROOT = REPO / "api-server" / "src" / "main" / "java" / "com" / "java" / "bukae" / "project"

EXPECTED_SIGNAL_NAMES = {
    "submitBenchmark",
    "submitReferenceSelection",
    "selectCategory",
    "submitIntake",
    "submitPlanningMessage",
    "approveBrief",
    "requestBriefRevision",
    "requestGeneration",
}

EXPECTED_ACTIVITY_NAMES = {
    "fetchBenchmarkContext",
    "persistBenchmarkAnalysis",
    "fetchPlanningContext",
    "persistPlanningResult",
    "fetchGenerationContext",
    "persistGenerationResult",
    "recordProjectFailure",
}

EXPECTED_RECORD_FIELDS = {
    "dto/response/ProjectDetailResponse.java": {
        "status",
        "currentStep",
        "activeBriefVersionId",
        "activeWorkflowId",
        "activeRunId",
        "briefStatus",
        "generationStatus",
        "lastSummary",
        "failure",
    },
    "dto/response/BenchmarkAnalysisResponse.java": {
        "benchmarkProfile",
        "benchmarkDna",
        "riskReport",
        "adaptableElements",
        "doNotCopyElements",
        "hookSummary",
        "persuasionStructureSummary",
    },
    "dto/response/PlanningResponse.java": {
        "candidateAngles",
        "decisionCards",
        "clarifyingQuestions",
        "canonicalSlotState",
        "planningArtifacts",
        "messages",
        "readyForApproval",
        "failure",
    },
    "dto/response/BriefDetailResponse.java": {
        "projectBrief",
        "adaptationRules",
        "riskReport",
        "planningSummary",
    },
    "dto/response/GenerationResponse.java": {
        "guideUrl",
        "scriptUrl",
        "guidePreview",
        "scriptPreview",
        "generationQualityReview",
        "variantBundle",
        "artifacts",
        "failure",
    },
    "dto/response/FailureSurfaceResponse.java": {
        "stage",
        "category",
        "summary",
        "retryable",
        "suggestedAction",
        "source",
        "occurredAt",
        "code",
        "message",
    },
    "dto/internal/request/PlanningResultUpsertRequest.java": {
        "planningSessionId",
        "planningMode",
        "planningStatus",
        "candidateAngles",
        "decisionCards",
        "clarifyingQuestions",
        "canonicalSlotState",
        "planningArtifacts",
        "readyForApproval",
        "assistantMessage",
    },
    "dto/internal/request/ProjectFailureRecordRequest.java": {
        "signalName",
        "operationName",
        "failureStage",
        "failureCategory",
        "failureSummary",
        "retryable",
        "suggestedAction",
        "source",
        "occurredAt",
        "errorCode",
        "errorMessage",
        "planningSessionId",
        "generationRequestId",
    },
    "dto/internal/response/BenchmarkExecutionContextResponse.java": {
        "benchmarkSubmissionId",
        "sourceUrl",
        "normalizedSourceUrl",
        "platformType",
    },
    "dto/internal/response/PlanningExecutionContextResponse.java": {
        "planningSessionId",
        "planningMode",
        "benchmarkProfile",
        "benchmarkDna",
        "benchmarkRiskReport",
        "analysisRawPayload",
        "selectedDimensions",
        "selectionNotes",
        "intakeContext",
        "productFactSheet",
        "latestBrief",
        "latestGenerationFeedback",
    },
    "dto/internal/response/GenerationExecutionContextResponse.java": {
        "generationRequestId",
        "briefVersionId",
        "generationMode",
        "variantCount",
        "projectBrief",
        "adaptationRules",
        "riskReport",
        "canonicalSlotState",
        "benchmarkProfile",
        "benchmarkDna",
        "analysisRawPayload",
        "productFactSheet",
    },
}

EXPECTED_DOC_SNIPPETS = {
    "docs/generated/api-shapes.md": {
        "ProjectDetailResponse",
        "BenchmarkAnalysisResponse",
        "PlanningResponse",
        "BriefDetailResponse",
        "GenerationResponse",
        "FailureSurfaceResponse",
        "canonicalSlotState",
        "generationQualityReview",
        "variantBundle",
    },
    "docs/generated/workflow-signals.md": {
        "refresh_request",
        "faceExposurePlan",
        "targetDurationSec",
        "shootPlanned",
        "coreMaterial",
        "faceExposureCustom",
        "categoryCustom",
    },
    "docs/architecture/agent-test-runtime.md": {
        "agent-test-analysis.html",
        "agent-test-intake.html",
        "agent-test-chat.html",
        "agent-test-guide.html",
        "canonicalSlotState",
        "reopened_slots",
        "productionSurface.revision_focus",
    },
}

EXPECTED_AGENT_TEST_RUNTIME_SNIPPETS = {
    "agent-test.html",
    "agent-test-url.html",
    "agent-test-analysis.html",
    "agent-test-intake.html",
    "agent-test-chat.html",
    "agent-test-guide.html",
    "/projects/${state.projectId}/benchmark-analysis",
    "/projects/${state.projectId}/reference-selection",
    "/projects/${state.projectId}/planning/messages",
    "/projects/${state.projectId}/planning/refresh-options",
    "/projects/${state.projectId}/briefs",
    "/projects/${state.projectId}/generations",
}

EXPECTED_AGENT_TEST_UI_SNIPPETS = {
    "hookSummary",
    "persuasionStructureSummary",
    "editPace",
    "subtitleStyleSummary",
    "narrationStyleSummary",
    "adaptableElements",
    "canonicalSlotState",
    "reopened_slots",
    "requested_values",
    "productionSurface.revision_focus",
    "generation-prepare-brief-revision",
    "brief-revise",
    "briefRevisionNote",
}


def _read_text(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def _split_top_level_csv(raw: str) -> list[str]:
    parts: list[str] = []
    current: list[str] = []
    angle_depth = 0
    paren_depth = 0
    brace_depth = 0
    bracket_depth = 0
    for char in raw:
        if char == "<":
            angle_depth += 1
        elif char == ">" and angle_depth > 0:
            angle_depth -= 1
        elif char == "(":
            paren_depth += 1
        elif char == ")" and paren_depth > 0:
            paren_depth -= 1
        elif char == "{":
            brace_depth += 1
        elif char == "}" and brace_depth > 0:
            brace_depth -= 1
        elif char == "[":
            bracket_depth += 1
        elif char == "]" and bracket_depth > 0:
            bracket_depth -= 1
        elif char == "," and angle_depth == paren_depth == brace_depth == bracket_depth == 0:
            token = "".join(current).strip()
            if token:
                parts.append(token)
            current = []
            continue
        current.append(char)
    tail = "".join(current).strip()
    if tail:
        parts.append(tail)
    return parts


def _parse_record_fields(path: Path) -> set[str]:
    text = _read_text(path)
    match = re.search(r"public\s+record\s+\w+\s*\((.*?)\)\s*\{", text, re.DOTALL)
    if not match:
        raise ValueError(f"record declaration not found: {path}")
    fields: set[str] = set()
    for component in _split_top_level_csv(match.group(1)):
        normalized = " ".join(component.split())
        if not normalized:
            continue
        fields.add(normalized.rsplit(" ", 1)[-1])
    return fields


def _parse_string_constants(path: Path) -> set[str]:
    text = _read_text(path)
    return set(re.findall(r'public\s+static\s+final\s+String\s+\w+\s*=\s*"([^"]+)"', text))


def _parse_activity_names(path: Path) -> set[str]:
    text = _read_text(path)
    return set(re.findall(r'@ActivityMethod\(name = "([^"]+)"\)', text))


def _assert_contains_all(label: str, actual: set[str], expected: set[str], failures: list[str]) -> None:
    missing = sorted(expected - actual)
    if missing:
        failures.append(f"{label} missing entries: {', '.join(missing)}")


def _check_record_fields(failures: list[str]) -> None:
    for relative_path, expected_fields in EXPECTED_RECORD_FIELDS.items():
        path = PROJECT_ROOT / relative_path
        if not path.exists():
            failures.append(f"missing record file: {path.relative_to(REPO)}")
            continue
        actual_fields = _parse_record_fields(path)
        _assert_contains_all(str(path.relative_to(REPO)), actual_fields, expected_fields, failures)


def _check_docs(failures: list[str]) -> None:
    for relative_path, expected_snippets in EXPECTED_DOC_SNIPPETS.items():
        path = REPO / relative_path
        if not path.exists():
            failures.append(f"missing doc file: {relative_path}")
            continue
        text = _read_text(path)
        missing = sorted(snippet for snippet in expected_snippets if snippet not in text)
        if missing:
            failures.append(f"{relative_path} missing snippets: {', '.join(missing)}")


def _check_agent_test_runtime(failures: list[str]) -> None:
    runtime_path = REPO / "api-server/src/main/resources/static/agent-test-runtime.js"
    if not runtime_path.exists():
        failures.append(f"missing runtime file: {runtime_path.relative_to(REPO)}")
        return
    text = _read_text(runtime_path)
    missing = sorted(snippet for snippet in EXPECTED_AGENT_TEST_RUNTIME_SNIPPETS if snippet not in text)
    if missing:
        failures.append(
            "agent-test runtime missing flow snippets: " + ", ".join(missing)
        )

    modern_ui_sources = [
        REPO / "api-server/src/main/resources/static/agent-test-modern-ui.js",
        REPO / "api-server/src/main/resources/static/agent-test-page-chat.js",
        REPO / "api-server/src/main/resources/static/agent-test-page-guide.js",
        REPO / "api-server/src/main/resources/static/agent-test-page-analysis.js",
        REPO / "api-server/src/main/resources/static/agent-test-view-common.js",
    ]
    missing_sources = [
        str(path.relative_to(REPO))
        for path in modern_ui_sources
        if not path.exists()
    ]
    if missing_sources:
        failures.append("missing runtime file: " + ", ".join(missing_sources))
        return
    modern_ui_text = "\n".join(_read_text(path) for path in modern_ui_sources)
    missing_ui = sorted(
        snippet for snippet in EXPECTED_AGENT_TEST_UI_SNIPPETS
        if snippet not in text and snippet not in modern_ui_text
    )
    if missing_ui:
        failures.append(
            "agent-test ui missing handoff snippets: " + ", ".join(missing_ui)
        )


def main() -> int:
    failures: list[str] = []

    signals_path = PROJECT_ROOT / "workflow/ProjectWorkflowSignals.java"
    activities_path = PROJECT_ROOT / "workflow/ProjectTemporalActivities.java"

    if not signals_path.exists():
        failures.append(f"missing workflow signals file: {signals_path.relative_to(REPO)}")
    else:
        _assert_contains_all(
            str(signals_path.relative_to(REPO)),
            _parse_string_constants(signals_path),
            EXPECTED_SIGNAL_NAMES,
            failures,
        )

    if not activities_path.exists():
        failures.append(f"missing activity interface file: {activities_path.relative_to(REPO)}")
    else:
        _assert_contains_all(
            str(activities_path.relative_to(REPO)),
            _parse_activity_names(activities_path),
            EXPECTED_ACTIVITY_NAMES,
            failures,
        )

    _check_record_fields(failures)
    _check_docs(failures)
    _check_agent_test_runtime(failures)

    if failures:
        print("FAIL: project contract drift detected")
        for failure in failures:
            print(f"- {failure}")
        return 1

    print("PASS: project contracts, DTO surfaces, and agent-test runtime are aligned")
    return 0


if __name__ == "__main__":
    sys.exit(main())
