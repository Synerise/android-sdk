package com.synerise.sdk.sample.ui.dev.aiassistant;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.synerise.sdk.sample.R;
import com.synerise.sdk.sample.ui.BaseActivity;
import com.synerise.sdk.sample.ui.dev.aiassistant.AiAssistantVerificationRun.Status;
import com.synerise.sdk.sample.ui.dev.aiassistant.AiAssistantVerificationScenarios.Scenario;
import com.synerise.sdk.sample.ui.dev.aiassistant.AiAssistantVerificationScenarios.TestAccountCredentials;
import com.synerise.sdk.sample.util.ToolbarHelper;

import java.util.EnumMap;
import java.util.Map;

public class AiAssistantVerificationActivity extends BaseActivity
        implements AiAssistantVerificationScenarios.ScenarioStatusListener,
        AiAssistantVerificationScenarios.TestAccountCredentialsProvider,
        AiAssistantVerificationScenarios.TestAssistantIdsProvider {

    private static final String CLIPBOARD_LABEL = "AI Assistant verification log";
    private static final String RUN_BUTTON_PREFIX = "Run ";
    private static final String STATUS_DESCRIPTION_PREFIX = "Status ";
    private static final int COLOR_NOT_RUN = Color.parseColor("#9E9E9E");
    private static final int COLOR_RUNNING = Color.parseColor("#1E88E5");
    private static final int COLOR_PASS = Color.parseColor("#43A047");
    private static final int COLOR_FAIL = Color.parseColor("#E53935");
    private static final int COLOR_SKIP = Color.parseColor("#FB8C00");

    private final Map<Scenario, TextView> statusViewsByScenario = new EnumMap<>(Scenario.class);
    private final StringBuilder logLines = new StringBuilder();
    private EditText accountALoginInput;
    private EditText accountAPasswordInput;
    private EditText accountBLoginInput;
    private EditText accountBPasswordInput;
    private EditText assistantIdAInput;
    private EditText assistantIdBInput;
    private TextView logText;
    private ScrollView logScroll;
    private AiAssistantVerificationScenarios scenarios;

    public static Intent createIntent(Context context) {
        return new Intent(context, AiAssistantVerificationActivity.class);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ai_assistant_verification);
        ToolbarHelper.setUpChildToolbar(this, R.string.ai_assistant_verification);

        accountALoginInput = findViewById(R.id.input_account_a_login);
        accountAPasswordInput = findViewById(R.id.input_account_a_password);
        accountBLoginInput = findViewById(R.id.input_account_b_login);
        accountBPasswordInput = findViewById(R.id.input_account_b_password);
        assistantIdAInput = findViewById(R.id.input_assistant_id_a);
        assistantIdBInput = findViewById(R.id.input_assistant_id_b);
        logText = findViewById(R.id.text_log);
        logScroll = findViewById(R.id.scroll_log);
        scenarios = new AiAssistantVerificationScenarios(this, this, this);
        findViewById(R.id.btn_run_all).setOnClickListener(view -> scenarios.runAll());
        findViewById(R.id.btn_copy_log).setOnClickListener(view -> copyLogToClipboard());
        findViewById(R.id.btn_clear_log).setOnClickListener(view -> clearLog());
        addScenarioRows(findViewById(R.id.scenario_rows));
    }

    @Override
    protected void onDestroy() {
        scenarios.release();
        super.onDestroy();
    }

    @Override
    public void onScenarioStatusChanged(@NonNull Scenario scenario, @NonNull Status status) {
        TextView statusView = statusViewsByScenario.get(scenario);
        if (statusView != null) {
            showStatus(statusView, status);
        }
    }

    @Override
    public void onLogLine(@NonNull String line) {
        logLines.append(line).append('\n');
        logText.setText(logLines);
        logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
    }

    @Nullable
    @Override
    public TestAccountCredentials getAccountA() {
        return readCredentials(accountALoginInput, accountAPasswordInput);
    }

    @Nullable
    @Override
    public TestAccountCredentials getAccountB() {
        return readCredentials(accountBLoginInput, accountBPasswordInput);
    }

    @Nullable
    @Override
    public String getAssistantIdA() {
        return readOptionalText(assistantIdAInput);
    }

    @Nullable
    @Override
    public String getAssistantIdB() {
        return readOptionalText(assistantIdBInput);
    }

    private void addScenarioRows(@NonNull LinearLayout scenarioRows) {
        LayoutInflater inflater = LayoutInflater.from(this);
        for (Scenario scenario : AiAssistantVerificationScenarios.RUN_ALL_ORDER) {
            View row = inflater.inflate(R.layout.item_ai_assistant_verification_scenario, scenarioRows, false);
            TextView titleView = row.findViewById(R.id.text_scenario_title);
            TextView statusView = row.findViewById(R.id.text_scenario_status);
            Button runButton = row.findViewById(R.id.btn_run_scenario);
            titleView.setText(scenario.name() + " " + scenario.title);
            statusView.setContentDescription(STATUS_DESCRIPTION_PREFIX + scenario.name());
            runButton.setText(RUN_BUTTON_PREFIX + scenario.name());
            runButton.setOnClickListener(view -> scenarios.runSingle(scenario));
            showStatus(statusView, Status.NOT_RUN);
            statusViewsByScenario.put(scenario, statusView);
            scenarioRows.addView(row);
        }
    }

    private static void showStatus(@NonNull TextView statusView, @NonNull Status status) {
        statusView.setText(status == Status.NOT_RUN ? "NOT RUN" : status.name());
        statusView.setBackgroundColor(colorOf(status));
    }

    private static int colorOf(@NonNull Status status) {
        switch (status) {
            case RUNNING:
                return COLOR_RUNNING;
            case PASS:
                return COLOR_PASS;
            case FAIL:
                return COLOR_FAIL;
            case SKIP:
                return COLOR_SKIP;
            default:
                return COLOR_NOT_RUN;
        }
    }

    @Nullable
    private static TestAccountCredentials readCredentials(@NonNull EditText loginInput, @NonNull EditText passwordInput) {
        String login = loginInput.getText() == null ? "" : loginInput.getText().toString().trim();
        String password = passwordInput.getText() == null ? "" : passwordInput.getText().toString();
        return TextUtils.isEmpty(login) || TextUtils.isEmpty(password) ? null : new TestAccountCredentials(login, password);
    }

    @Nullable
    private static String readOptionalText(@NonNull EditText input) {
        String text = input.getText() == null ? "" : input.getText().toString().trim();
        return TextUtils.isEmpty(text) ? null : text;
    }

    private void copyLogToClipboard() {
        ClipboardManager clipboardManager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboardManager == null) {
            return;
        }
        clipboardManager.setPrimaryClip(ClipData.newPlainText(CLIPBOARD_LABEL, logLines.toString()));
        Toast.makeText(this, "Log copied", Toast.LENGTH_SHORT).show();
    }

    private void clearLog() {
        logLines.setLength(0);
        logText.setText("");
    }
}
