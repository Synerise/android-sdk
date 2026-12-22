package com.synerise.sdk.sample.ui.dev.injector;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.synerise.sdk.event.Tracker;
import com.synerise.sdk.event.model.CustomEvent;
import com.synerise.sdk.sample.R;
import com.synerise.sdk.sample.ui.BaseActivity;
import com.synerise.sdk.sample.util.ToolbarHelper;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class InlineInAppDeeplinkTargetActivity extends BaseActivity {

    private static final String OVERLAY_TRIGGER_EVENT = "overlay.test";
    private static final String OVERLAY_TRIGGER_LABEL = "Overlay queue block repro";

    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private TextView overlayTriggerLog;

    public static Intent createIntent(Context context) {
        return new Intent(context, InlineInAppDeeplinkTargetActivity.class);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_inline_inapp_deeplink_target);
        ToolbarHelper.setUpChildToolbar(this, R.string.inline_inapp_deeplink_target);
        overlayTriggerLog = findViewById(R.id.overlay_trigger_log);
        findViewById(R.id.send_overlay_trigger).setOnClickListener(view -> sendOverlayTrigger());
    }

    private void sendOverlayTrigger() {
        Tracker.send(new CustomEvent(OVERLAY_TRIGGER_EVENT, OVERLAY_TRIGGER_LABEL));
        overlayTriggerLog.append(timeFormat.format(new Date()) + " Sent " + OVERLAY_TRIGGER_EVENT + "\n");
    }
}
