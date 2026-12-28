package com.synerise.sdk.sample.ui.dev.aiassistant;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.synerise.sdk.ai.assistant.AiAssistant;
import com.synerise.sdk.client.Client;
import com.synerise.sdk.core.net.IApiCall;
import com.synerise.sdk.core.types.enums.ClientSignOutMode;
import com.synerise.sdk.sample.R;
import com.synerise.sdk.sample.ui.BaseActivity;
import com.synerise.sdk.sample.util.ToolbarHelper;

public class AiAssistantClientContextActivity extends BaseActivity {

    private static final boolean SIGN_OUT_FROM_ALL_DEVICES = false;

    private EditText loginInput;
    private EditText passwordInput;
    private AiAssistantChatPaneView chatPane;
    private IApiCall<?> clientCall;

    public static Intent createIntent(Context context) {
        return new Intent(context, AiAssistantClientContextActivity.class);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ai_assistant_client_context);
        ToolbarHelper.setUpChildToolbar(this, R.string.ai_assistant_client_context);

        loginInput = findViewById(R.id.input_login);
        passwordInput = findViewById(R.id.input_password);
        chatPane = findViewById(R.id.chat_pane);
        findViewById(R.id.btn_sign_in).setOnClickListener(view -> signInWithTestAccount());
        findViewById(R.id.btn_sign_in_anonymously).setOnClickListener(view -> regenerateAnonymousClient());
        findViewById(R.id.btn_sign_out).setOnClickListener(view -> signOut());
        findViewById(R.id.btn_destroy_session).setOnClickListener(view -> destroySession());
        findViewById(R.id.btn_start).setOnClickListener(view -> chatPane.bindChatDeliveredBy("startChat()", AiAssistant.startChat(null), null));
        findViewById(R.id.btn_request_welcome).setOnClickListener(view -> chatPane.startWelcomeTurn());
        findViewById(R.id.btn_get_history).setOnClickListener(view -> chatPane.loadHistory());
        findViewById(R.id.btn_clear_log).setOnClickListener(view -> chatPane.clearLog());
        logClientState("opened");
    }

    @Override
    protected void onDestroy() {
        cancelClientCall();
        chatPane.release();
        super.onDestroy();
    }

    private void signInWithTestAccount() {
        String login = loginInput.getText() == null ? "" : loginInput.getText().toString().trim();
        String password = passwordInput.getText() == null ? "" : passwordInput.getText().toString();
        if (TextUtils.isEmpty(login) || TextUtils.isEmpty(password)) {
            chatPane.appendLog("Sign in needs the test account email and password");
            return;
        }
        executeClientCall("signIn", Client.signIn(login, password));
    }

    private void regenerateAnonymousClient() {
        boolean isRegenerated = Client.regenerateUuid();
        logClientState("regenerateUuid() -> " + (isRegenerated ? "new anonymous uuid" : "skipped, client is signed in"));
    }

    private void signOut() {
        executeClientCall("signOut", Client.signOut(ClientSignOutMode.SIGN_OUT, SIGN_OUT_FROM_ALL_DEVICES));
    }

    private void destroySession() {
        Client.destroySession();
        logClientState("destroySession() done");
    }

    private void executeClientCall(@NonNull String operationName, @NonNull IApiCall<?> call) {
        cancelClientCall();
        chatPane.appendLog(operationName + "() -> sending");
        clientCall = call;
        clientCall.execute(
                () -> logClientState(operationName + "() -> ok"),
                apiError -> chatPane.appendLog(operationName + "() -> err " + AiAssistantChatPaneView.describeApiError(apiError)));
    }

    private void cancelClientCall() {
        if (clientCall != null) {
            clientCall.cancel();
        }
    }

    private void logClientState(@NonNull String event) {
        chatPane.appendLog(event + " | signedIn=" + Client.isSignedIn() + " clientUuid=" + Client.getUuid());
    }
}
