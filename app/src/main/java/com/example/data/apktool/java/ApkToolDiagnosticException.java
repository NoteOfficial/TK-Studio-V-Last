package com.example.data.apktool.java;

import java.io.File;

/**
 * Structured exception carrying exact step, target, root cause, and actionable fix
 * for TK Studio's APK Tool Diagnostic Indicator.
 */
public class ApkToolDiagnosticException extends Exception {
    private final String failedStep;
    private final String missingOrInvalidItem;
    private final String whatWentWrong;
    private final String whyItHappened;
    private final String suggestedFix;

    public ApkToolDiagnosticException(
            String failedStep,
            String missingOrInvalidItem,
            String whatWentWrong,
            String whyItHappened,
            String suggestedFix
    ) {
        super(whatWentWrong);
        this.failedStep = failedStep;
        this.missingOrInvalidItem = missingOrInvalidItem;
        this.whatWentWrong = whatWentWrong;
        this.whyItHappened = whyItHappened;
        this.suggestedFix = suggestedFix;
    }

    public ApkToolDiagnosticException(
            String failedStep,
            String missingOrInvalidItem,
            String whatWentWrong,
            String whyItHappened,
            String suggestedFix,
            Throwable cause
    ) {
        super(whatWentWrong, cause);
        this.failedStep = failedStep;
        this.missingOrInvalidItem = missingOrInvalidItem;
        this.whatWentWrong = whatWentWrong;
        this.whyItHappened = whyItHappened;
        this.suggestedFix = suggestedFix;
    }

    public String getFailedStep() {
        return failedStep;
    }

    public String getMissingOrInvalidItem() {
        return missingOrInvalidItem;
    }

    public String getWhatWentWrong() {
        return whatWentWrong;
    }

    public String getWhyItHappened() {
        return whyItHappened;
    }

    public String getSuggestedFix() {
        return suggestedFix;
    }

    public interface ApkSignerBridge {
        File signApk(File alignedInputApk, File signedOutputApk) throws Exception;
    }

    public interface ApkAlignBridge {
        void alignApk(File inputApk, File outputApk) throws Exception;
    }

    public interface ProgressCallback {
        void onLog(String level, String message);
        void onProgress(String stageLabel, float fraction);
    }
}
