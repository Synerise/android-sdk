package com.synerise.sdk.sample.ui.dev.aiassistant;

import androidx.annotation.NonNull;
import androidx.core.util.Consumer;

import com.synerise.sdk.injector.inapp.inline.InlineInAppMessageData;
import com.synerise.sdk.injector.inapp.inline.InlineInAppSize;
import com.synerise.sdk.injector.inapp.inline.OnInlineInAppViewListener;

class AiAssistantInlineViewLogListener implements OnInlineInAppViewListener {

    private final String viewLabel;
    private final Consumer<String> logSink;

    AiAssistantInlineViewLogListener(@NonNull String viewLabel, @NonNull Consumer<String> logSink) {
        this.viewLabel = viewLabel;
        this.logSink = logSink;
    }

    @Override
    public void onProcessingStarted() {
        log("onProcessingStarted", "");
    }

    @Override
    public void onLoaded(InlineInAppMessageData data) {
        log("onLoaded", data == null ? "" : "hash=" + data.getCampaignHash());
    }

    @Override
    public void onUpdated(InlineInAppMessageData data) {
        log("onUpdated", data == null ? "" : "hash=" + data.getCampaignHash());
    }

    @Override
    public void onFailed(InlineInAppMessageData data, String error) {
        log("onFailed", error);
    }

    @Override
    public void onRemove(InlineInAppMessageData data) {
        log("onRemove", data == null ? "" : "hash=" + data.getCampaignHash());
    }

    @Override
    public void onSizeChanged(InlineInAppMessageData data, InlineInAppSize size) {
        log("onSizeChanged", "dp=" + size.getWidthDp() + "x" + size.getHeightDp());
    }

    private void log(@NonNull String callbackName, @NonNull String details) {
        logSink.accept(viewLabel + " " + callbackName + " " + details);
    }
}
