package io.github.alexbosch3000.tasktracker.platform;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

class MissingSettingsAnalyzer extends AbstractFailureAnalyzer<MissingSettingsException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, MissingSettingsException cause) {
        return new FailureAnalysis("Mandatory settings are missing:\n\n" + cause.getMessage(),
                "Set these environment variables. README.md describes each one.", cause);
    }
}
