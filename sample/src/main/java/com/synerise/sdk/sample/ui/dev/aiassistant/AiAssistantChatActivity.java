package com.synerise.sdk.sample.ui.dev.aiassistant;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.synerise.sdk.ai.assistant.AiAssistant;
import com.synerise.sdk.ai.assistant.chat.AiAssistantChat;
import com.synerise.sdk.ai.assistant.chat.AiAssistantChatOptions;
import com.synerise.sdk.sample.R;
import com.synerise.sdk.sample.ui.BaseActivity;
import com.synerise.sdk.sample.util.ToolbarHelper;

import java.util.Map;

public class AiAssistantChatActivity extends BaseActivity {

    public static final String EXTRA_THREAD_ID = "aiAssistantThreadId";
    private static final String STATE_THREAD_ID = "aiAssistantChatThreadId";

    private EditText assistantIdInput;
    private EditText threadIdInput;
    private EditText contextItemIdInput;
    private View openSecondChatButton;
    private AiAssistantChatPaneView chatPane;

    public static Intent createIntent(Context context) {
        return new Intent(context, AiAssistantChatActivity.class);
    }

    public static Intent createIntent(Context context, String threadId) {
        return createIntent(context).putExtra(EXTRA_THREAD_ID, threadId);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ai_assistant_chat);
        ToolbarHelper.setUpChildToolbar(this, R.string.ai_assistant_chat);

        assistantIdInput = findViewById(R.id.input_assistant_id);
        threadIdInput = findViewById(R.id.input_thread_id);
        contextItemIdInput = findViewById(R.id.input_context_item_id);
        chatPane = findViewById(R.id.chat_pane);
        openSecondChatButton = findViewById(R.id.btn_open_second_chat);
        chatPane.setThreadIdAssignedCallback(this::showAssignedThreadId);
        findViewById(R.id.btn_start).setOnClickListener(view -> startNewChat());
        findViewById(R.id.btn_resume).setOnClickListener(view -> resumeChatFromInput());
        findViewById(R.id.btn_resume_last).setOnClickListener(view -> resumeLastChat());
        findViewById(R.id.btn_request_welcome).setOnClickListener(view -> chatPane.startWelcomeTurn());
        findViewById(R.id.btn_request_welcome_with_text).setOnClickListener(view -> chatPane.startWelcomeTurnWithMessageInputText());
        findViewById(R.id.btn_resume_last_for_assistant).setOnClickListener(view -> resumeLastChatOfAssistant());
        findViewById(R.id.btn_tap_preview_button).setOnClickListener(view -> chatPane.tapPreviewButton());
        findViewById(R.id.btn_click_preview_product).setOnClickListener(view -> chatPane.clickPreviewProduct());
        findViewById(R.id.btn_get_history).setOnClickListener(view -> chatPane.loadHistory());
        findViewById(R.id.btn_get_messages).setOnClickListener(view -> logLocalMessages());
        findViewById(R.id.btn_clear_log).setOnClickListener(view -> chatPane.clearLog());
        findViewById(R.id.btn_set_context).setOnClickListener(view -> chatPane.applyPageContextItemId(readText(contextItemIdInput)));
        findViewById(R.id.btn_public_settings).setOnClickListener(view -> chatPane.loadPublicSettings());
        openSecondChatButton.setOnClickListener(view -> openAnotherChatScreenOnSameThread());
        refreshOpenSecondChatButton();

        AiAssistantChat chatRetainedAcrossRecreation = findChatRetainedAcrossRecreation();
        if (chatRetainedAcrossRecreation != null) {
            rebindRetainedChat(chatRetainedAcrossRecreation);
            return;
        }
        String threadIdToResume = findThreadIdToResume(savedInstanceState);
        if (threadIdToResume != null) {
            resumeChat(threadIdToResume, savedInstanceState != null ? "recreated screen" : "opened with threadId");
        }
    }

    @Nullable
    @Override
    @SuppressWarnings("deprecation")
    public Object onRetainCustomNonConfigurationInstance() {
        return chatPane.getChat();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        AiAssistantChat chat = chatPane.getChat();
        if (chat != null && chat.getThreadId() != null) {
            outState.putString(STATE_THREAD_ID, chat.getThreadId());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        chatPane.claimChatListener();
    }

    @Override
    protected void onDestroy() {
        if (isChangingConfigurations()) {
            chatPane.cancelPendingRequests();
            chatPane.detachChatListener();
        } else {
            chatPane.release();
        }
        super.onDestroy();
    }

    @Nullable
    @SuppressWarnings("deprecation")
    private AiAssistantChat findChatRetainedAcrossRecreation() {
        Object retainedInstance = getLastCustomNonConfigurationInstance();
        return retainedInstance instanceof AiAssistantChat ? (AiAssistantChat) retainedInstance : null;
    }

    private void rebindRetainedChat(@NonNull AiAssistantChat retainedChat) {
        chatPane.bindChat(retainedChat);
        threadIdInput.setText(retainedChat.getThreadId() == null ? "" : retainedChat.getThreadId());
        refreshOpenSecondChatButton();
        chatPane.appendLog("rebound the chat kept across the configuration change");
    }

    @Nullable
    private String findThreadIdToResume(@Nullable Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            return savedInstanceState.getString(STATE_THREAD_ID);
        }
        return getIntent().getStringExtra(EXTRA_THREAD_ID);
    }

    private void startNewChat() {
        chatPane.bindChatDeliveredBy("startChat()", AiAssistant.startChat(buildChatOptions()), this::showBoundChatThreadId);
    }

    private void resumeLastChat() {
        chatPane.bindChatDeliveredBy("resumeLastChat()", AiAssistant.resumeLastChat(buildChatOptionsWithoutAssistantId()),
                                     this::showBoundChatThreadId);
    }

    private void resumeLastChatOfAssistant() {
        String assistantId = readText(assistantIdInput);
        String operationName = "resumeLastChat(options assistantId=" + (assistantId == null ? "none, any assistant" : assistantId) + ")";
        chatPane.bindChatDeliveredBy(operationName, AiAssistant.resumeLastChat(buildChatOptions()),
                                     this::showBoundChatThreadId);
    }

    private void showBoundChatThreadId(@NonNull AiAssistantChat boundChat) {
        threadIdInput.setText(boundChat.getThreadId() == null ? "" : boundChat.getThreadId());
        refreshOpenSecondChatButton();
    }

    private void showAssignedThreadId(@NonNull String threadId) {
        threadIdInput.setText(threadId);
        refreshOpenSecondChatButton();
    }

    private void refreshOpenSecondChatButton() {
        AiAssistantChat chat = chatPane.getChat();
        openSecondChatButton.setEnabled(chat != null && chat.getThreadId() != null);
    }

    private void resumeChatFromInput() {
        String threadId = readText(threadIdInput);
        if (threadId == null) {
            chatPane.appendLog("Resume needs a threadId");
            return;
        }
        resumeChat(threadId, "Resume tapped");
    }

    private void resumeChat(@NonNull String threadId, @NonNull String reason) {
        chatPane.bindChatDeliveredBy("resumeChat() - " + reason,
                                     AiAssistant.resumeChat(threadId, buildChatOptions()),
                                     this::showBoundChatThreadId);
    }

    @NonNull
    private AiAssistantChatOptions buildChatOptions() {
        return new AiAssistantChatOptions(readText(assistantIdInput), buildAdditionalContext());
    }

    @NonNull
    private AiAssistantChatOptions buildChatOptionsWithoutAssistantId() {
        return new AiAssistantChatOptions(null, buildAdditionalContext());
    }

    @Nullable
    private Map<String, Object> buildAdditionalContext() {
        return AiAssistantChatPaneView.createPageContext(readText(contextItemIdInput));
    }

    private void logLocalMessages() {
        AiAssistantChat chat = chatPane.getChat();
        if (chat == null) {
            chatPane.appendLog("Get messages needs a chat");
            return;
        }
        chatPane.logMessages("getMessages", chat.getMessages());
    }

    private void openAnotherChatScreenOnSameThread() {
        AiAssistantChat chat = chatPane.getChat();
        if (chat == null || chat.getThreadId() == null) {
            chatPane.appendLog("The chat has no threadId yet");
            return;
        }
        startActivity(createIntent(this, chat.getThreadId()));
        chatPane.markListenerTakenByAnotherPane();
    }

    @Nullable
    private static String readText(@NonNull EditText input) {
        String text = input.getText() == null ? "" : input.getText().toString().trim();
        return TextUtils.isEmpty(text) ? null : text;
    }
}
