package com.synerise.sdk.sample.ui.dev.aiassistant;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.synerise.sdk.injector.Injector;
import com.synerise.sdk.injector.inapp.ui.inline.InlineInAppView;
import com.synerise.sdk.sample.R;
import com.synerise.sdk.sample.ui.BaseActivity;
import com.synerise.sdk.sample.util.ToolbarHelper;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class AiAssistantInlineChatActivity extends BaseActivity {

    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private TextView logText;
    private ScrollView logScroll;
    private FrameLayout firstContainer;
    private InlineInAppView firstInlineView;
    private InlineInAppView secondInlineView;

    public static Intent createIntent(Context context) {
        return new Intent(context, AiAssistantInlineChatActivity.class);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ai_assistant_inline_chat);
        ToolbarHelper.setUpChildToolbar(this, R.string.ai_assistant_inline_chat);

        logText = findViewById(R.id.log_text);
        logScroll = findViewById(R.id.log_scroll);
        firstContainer = findViewById(R.id.first_container);
        firstInlineView = createAndAttachInlineView(firstContainer, "first");
        secondInlineView = createAndAttachInlineView(findViewById(R.id.second_container), "second");
        findViewById(R.id.btn_render_both).setOnClickListener(view -> renderBoth());
        findViewById(R.id.btn_detach_first).setOnClickListener(view -> detachFirstView());
        findViewById(R.id.btn_reattach_first).setOnClickListener(view -> reattachFirstView());
        appendLog("inAppContext " + Injector.inAppContext);
    }

    @Override
    protected void onDestroy() {
        firstInlineView.release();
        secondInlineView.release();
        super.onDestroy();
    }

    @NonNull
    private InlineInAppView createAndAttachInlineView(@NonNull FrameLayout container, @NonNull String viewLabel) {
        InlineInAppView inlineView = Injector.createInlineInAppView(this, AiAssistantInAppBridgeActivity.PLACEMENT_KEY);
        inlineView.setOnInlineInAppViewListener(new AiAssistantInlineViewLogListener(viewLabel, this::appendLog));
        container.addView(inlineView, createFillParentLayoutParams());
        appendLog(viewLabel + " created key=" + AiAssistantInAppBridgeActivity.PLACEMENT_KEY);
        return inlineView;
    }

    private void renderBoth() {
        appendLog("render() on both views");
        firstInlineView.render();
        secondInlineView.render();
    }

    private void detachFirstView() {
        if (firstInlineView.getParent() == null) {
            appendLog("first view already detached");
            return;
        }
        firstContainer.removeView(firstInlineView);
        appendLog("first view detached");
    }

    private void reattachFirstView() {
        if (firstInlineView.getParent() != null) {
            appendLog("first view already attached");
            return;
        }
        firstContainer.addView(firstInlineView, createFillParentLayoutParams());
        appendLog("first view re-attached");
    }

    @NonNull
    private static FrameLayout.LayoutParams createFillParentLayoutParams() {
        return new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
    }

    private void appendLog(@NonNull String message) {
        String line = timeFormat.format(new Date()) + " " + message + "\n";
        runOnUiThread(() -> {
            logText.append(line);
            logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
        });
    }
}
