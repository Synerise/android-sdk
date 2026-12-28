package com.synerise.sdk.sample.ui.dev.aiassistant;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.CheckBox;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.synerise.sdk.ai.assistant.AiAssistant;
import com.synerise.sdk.ai.assistant.chat.AiAssistantChat;
import com.synerise.sdk.sample.R;
import com.synerise.sdk.sample.ui.BaseActivity;
import com.synerise.sdk.sample.util.ToolbarHelper;

public class AiAssistantTwoChatsActivity extends BaseActivity {

    private AiAssistantChatPaneView chatPaneA;
    private AiAssistantChatPaneView chatPaneB;
    private EditText sharedMessageInput;
    private CheckBox sameThreadAsACheckbox;

    public static Intent createIntent(Context context) {
        return new Intent(context, AiAssistantTwoChatsActivity.class);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ai_assistant_two_chats);
        ToolbarHelper.setUpChildToolbar(this, R.string.ai_assistant_two_chats);

        chatPaneA = findViewById(R.id.chat_pane_a);
        chatPaneB = findViewById(R.id.chat_pane_b);
        chatPaneA.hideMessageInput();
        chatPaneB.hideMessageInput();
        chatPaneA.setChatInvalidatedCallback(() -> showChatInvalidatedOnPaneSharingTheChat(chatPaneA, chatPaneB));
        chatPaneB.setChatInvalidatedCallback(() -> showChatInvalidatedOnPaneSharingTheChat(chatPaneB, chatPaneA));
        sharedMessageInput = findViewById(R.id.input_shared_message);
        sameThreadAsACheckbox = findViewById(R.id.checkbox_same_thread_as_a);
        findViewById(R.id.btn_start_a).setOnClickListener(view -> chatPaneA.bindChatDeliveredBy("startChat()", AiAssistant.startChat(null), null));
        findViewById(R.id.btn_start_b).setOnClickListener(view -> startChatB());
        findViewById(R.id.btn_send_a).setOnClickListener(view -> sendSharedMessage(chatPaneA));
        findViewById(R.id.btn_send_b).setOnClickListener(view -> sendSharedMessage(chatPaneB));
        findViewById(R.id.btn_send_both).setOnClickListener(view -> {
            sendSharedMessage(chatPaneA);
            sendSharedMessage(chatPaneB);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (chatPaneA.getChat() != chatPaneB.getChat()) {
            chatPaneA.claimChatListener();
        }
        chatPaneB.claimChatListener();
    }

    @Override
    protected void onDestroy() {
        chatPaneA.release();
        chatPaneB.release();
        super.onDestroy();
    }

    private void startChatB() {
        AiAssistantChat chatA = chatPaneA.getChat();
        if (!sameThreadAsACheckbox.isChecked()) {
            chatPaneB.bindChatDeliveredBy("startChat()", AiAssistant.startChat(null), null);
            return;
        }
        if (chatA == null) {
            chatPaneB.appendLog("Start A first to share its threadId");
            return;
        }
        if (chatA.getThreadId() == null) {
            chatPaneB.appendLog("A has no threadId yet");
            return;
        }
        chatPaneB.bindChatDeliveredBy("resumeChat(A threadId)", AiAssistant.resumeChat(chatA.getThreadId(), null),
                                      resumedChat -> logWhetherResumedChatIsChatA(resumedChat, chatA));
    }

    private void logWhetherResumedChatIsChatA(@NonNull AiAssistantChat resumedChat, @NonNull AiAssistantChat chatA) {
        boolean isSameInstanceAsA = resumedChat == chatA;
        chatPaneB.appendLog("resumeChat(A threadId): same instance as A = " + isSameInstanceAsA);
        if (isSameInstanceAsA) {
            chatPaneA.markListenerTakenByAnotherPane();
        }
    }

    private void showChatInvalidatedOnPaneSharingTheChat(@NonNull AiAssistantChatPaneView invalidatedPane,
                                                         @NonNull AiAssistantChatPaneView otherPane) {
        AiAssistantChat invalidatedChat = invalidatedPane.getChat();
        if (invalidatedChat != null && invalidatedChat == otherPane.getChat()) {
            otherPane.showChatInvalidated();
        }
    }

    private void sendSharedMessage(@NonNull AiAssistantChatPaneView chatPane) {
        String messageText = sharedMessageInput.getText() == null ? "" : sharedMessageInput.getText().toString().trim();
        if (TextUtils.isEmpty(messageText)) {
            chatPane.appendLog("message is empty");
            return;
        }
        chatPane.sendMessageText(messageText);
    }
}
