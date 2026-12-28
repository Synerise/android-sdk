package com.synerise.sdk.sample.ui.dev.aiassistant;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.synerise.sdk.event.Tracker;
import com.synerise.sdk.event.model.CustomEvent;
import com.synerise.sdk.injector.Injector;
import com.synerise.sdk.injector.inapp.InAppMessageData;
import com.synerise.sdk.injector.inapp.OnInAppListener;
import com.synerise.sdk.injector.inapp.ui.inline.InlineInAppView;
import com.synerise.sdk.sample.R;
import com.synerise.sdk.sample.ui.BaseActivity;
import com.synerise.sdk.sample.util.ToolbarHelper;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;

public class AiAssistantInAppBridgeActivity extends BaseActivity {

    static final String PLACEMENT_KEY = "aiassistant";
    static final String THREAD_ID_CONTEXT_KEY = "aiAssistantThreadId";
    static final String ASSISTANT_ID_CONTEXT_KEY = "aiAssistantAssistantId";
    private static final String OVERLAY_TRIGGER_EVENT_ACTION = "aiassistant.overlay";
    private static final String OVERLAY_TRIGGER_EVENT_LABEL = "AI assistant overlay";

    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private EditText threadIdInput;
    private CheckBox passThreadIdCheckbox;
    private EditText assistantIdInput;
    private CheckBox passAssistantIdCheckbox;
    private FrameLayout inlineContainer;
    private TextView logText;
    private ScrollView logScroll;
    private InlineInAppView inlineInAppView;

    public static Intent createIntent(Context context) {
        return new Intent(context, AiAssistantInAppBridgeActivity.class);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ai_assistant_inapp_bridge);
        ToolbarHelper.setUpChildToolbar(this, R.string.ai_assistant_inapp_bridge);

        threadIdInput = findViewById(R.id.input_thread_id);
        passThreadIdCheckbox = findViewById(R.id.checkbox_pass_thread_id);
        assistantIdInput = findViewById(R.id.input_assistant_id);
        passAssistantIdCheckbox = findViewById(R.id.checkbox_pass_assistant_id);
        inlineContainer = findViewById(R.id.inline_container);
        logText = findViewById(R.id.log_text);
        logScroll = findViewById(R.id.log_scroll);
        passThreadIdCheckbox.setOnCheckedChangeListener((checkbox, isChecked) ->
                applyContextValue(THREAD_ID_CONTEXT_KEY, threadIdInput, passThreadIdCheckbox, isChecked));
        passAssistantIdCheckbox.setOnCheckedChangeListener((checkbox, isChecked) ->
                applyContextValue(ASSISTANT_ID_CONTEXT_KEY, assistantIdInput, passAssistantIdCheckbox, isChecked));
        findViewById(R.id.btn_trigger_overlay).setOnClickListener(view -> triggerOverlay());
        findViewById(R.id.btn_open_inline).setOnClickListener(view -> openInlinePlacement());
        findViewById(R.id.btn_reload_inline).setOnClickListener(view -> reloadInlinePlacement());
        findViewById(R.id.btn_clear_context).setOnClickListener(view -> clearContext());
        Injector.setOnInAppListener(createOverlayLogListener());
        appendLog("overlay listener set; inAppContext " + Injector.inAppContext);
    }

    @Override
    protected void onDestroy() {
        Injector.removeInAppListener();
        releaseInlineView();
        super.onDestroy();
    }

    private void applyContextValue(@NonNull String contextKey, @NonNull EditText valueInput, @NonNull CheckBox passValueCheckbox,
                                   boolean shouldPassValue) {
        HashMap<String, Object> context = new HashMap<>(Injector.inAppContext);
        if (!shouldPassValue) {
            context.remove(contextKey);
            Injector.setInAppContext(context);
            appendLog("setInAppContext without " + contextKey + " " + context);
            return;
        }
        String value = valueInput.getText() == null ? "" : valueInput.getText().toString().trim();
        if (TextUtils.isEmpty(value)) {
            appendLog("enter a value for " + contextKey + " first");
            passValueCheckbox.setChecked(false);
            return;
        }
        context.put(contextKey, value);
        Injector.setInAppContext(context);
        appendLog("setInAppContext " + context);
    }

    private void clearContext() {
        passThreadIdCheckbox.setChecked(false);
        passAssistantIdCheckbox.setChecked(false);
        Injector.setInAppContext(new HashMap<>());
        appendLog("setInAppContext {}");
    }

    private void triggerOverlay() {
        Tracker.send(new CustomEvent(OVERLAY_TRIGGER_EVENT_ACTION, OVERLAY_TRIGGER_EVENT_LABEL));
        appendLog("sent event " + OVERLAY_TRIGGER_EVENT_ACTION);
    }

    private void openInlinePlacement() {
        if (inlineInAppView != null) {
            appendLog("inline view exists, render()");
            inlineInAppView.render();
            return;
        }
        inlineInAppView = Injector.createInlineInAppView(this, PLACEMENT_KEY);
        inlineInAppView.setOnInlineInAppViewListener(new AiAssistantInlineViewLogListener("inline", this::appendLog));
        inlineContainer.addView(inlineInAppView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        appendLog("created inline view key=" + PLACEMENT_KEY);
    }

    private void reloadInlinePlacement() {
        releaseInlineView();
        appendLog("inline view released, creating a new one");
        openInlinePlacement();
    }

    private void releaseInlineView() {
        if (inlineInAppView == null) {
            return;
        }
        inlineInAppView.release();
        inlineContainer.removeView(inlineInAppView);
        inlineInAppView = null;
    }

    @NonNull
    private OnInAppListener createOverlayLogListener() {
        return new OnInAppListener() {
            @Override
            public boolean shouldShow(InAppMessageData inAppMessageData) {
                appendLog("overlay shouldShow " + describeCampaign(inAppMessageData) + " -> true");
                return true;
            }

            @Override
            public void onShown(InAppMessageData inAppMessageData) {
                appendLog("overlay onShown " + describeCampaign(inAppMessageData));
            }

            @Override
            public void onDismissed(InAppMessageData inAppMessageData) {
                appendLog("overlay onDismissed " + describeCampaign(inAppMessageData));
            }

            @Override
            public void onHandledOpenUrl(InAppMessageData inAppMessageData) {
                appendLog("overlay onHandledOpenUrl " + describeCampaign(inAppMessageData));
            }

            @Override
            public void onHandledOpenDeepLink(InAppMessageData inAppMessageData) {
                appendLog("overlay onHandledOpenDeepLink " + describeCampaign(inAppMessageData));
            }

            @Override
            public HashMap<String, Object> onContextFromAppRequired(InAppMessageData inAppMessageData) {
                appendLog("overlay onContextFromAppRequired " + describeCampaign(inAppMessageData) + " -> " + Injector.inAppContext);
                return new HashMap<>(Injector.inAppContext);
            }

            @Override
            public void onCustomAction(String identifier, HashMap<String, Object> params, InAppMessageData inAppMessageData) {
                appendLog("overlay onCustomAction " + identifier + " params=" + params);
            }
        };
    }

    @NonNull
    private static String describeCampaign(@Nullable InAppMessageData inAppMessageData) {
        return inAppMessageData == null ? "" : "hash=" + inAppMessageData.getCampaignHash();
    }

    private void appendLog(@NonNull String message) {
        Date loggedAt = new Date();
        runOnUiThread(() -> {
            logText.append(timeFormat.format(loggedAt) + " " + message + "\n");
            logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
        });
    }
}
