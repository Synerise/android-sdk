package com.synerise.sdk.sample.ui.dev.aiassistant;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.synerise.sdk.ai.assistant.AiAssistant;
import com.synerise.sdk.ai.assistant.model.AiAssistantConversationInfo;
import com.synerise.sdk.core.net.IDataApiCall;
import com.synerise.sdk.sample.R;
import com.synerise.sdk.sample.ui.BaseActivity;
import com.synerise.sdk.sample.util.ToolbarHelper;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;

public class AiAssistantConversationsActivity extends BaseActivity {

    private static final int ROW_PADDING_PX = 24;

    private LinearLayout conversationsContainer;
    private TextView statusText;
    private IDataApiCall<List<AiAssistantConversationInfo>> conversationsCall;

    public static Intent createIntent(Context context) {
        return new Intent(context, AiAssistantConversationsActivity.class);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ai_assistant_conversations);
        ToolbarHelper.setUpChildToolbar(this, R.string.ai_assistant_conversations);

        conversationsContainer = findViewById(R.id.conversations_container);
        statusText = findViewById(R.id.conversations_status);
        findViewById(R.id.btn_refresh).setOnClickListener(view -> refreshConversations());
        refreshConversations();
    }

    @Override
    protected void onDestroy() {
        if (conversationsCall != null) {
            conversationsCall.cancel();
        }
        super.onDestroy();
    }

    private void refreshConversations() {
        if (conversationsCall != null) {
            conversationsCall.cancel();
        }
        statusText.setText("getConversations() -> sending");
        conversationsCall = AiAssistant.getConversations();
        conversationsCall.execute(
                this::showConversations,
                apiError -> statusText.setText("getConversations() -> err " + AiAssistantChatPaneView.describeApiError(apiError)));
    }

    private void showConversations(@NonNull List<AiAssistantConversationInfo> conversations) {
        statusText.setText("getConversations() -> " + conversations.size() + " conversations, tap one to resume");
        conversationsContainer.removeAllViews();
        for (AiAssistantConversationInfo conversation : conversations) {
            conversationsContainer.addView(createConversationRow(conversation));
        }
    }

    @NonNull
    private TextView createConversationRow(@NonNull AiAssistantConversationInfo conversation) {
        TextView row = new TextView(this);
        row.setPadding(ROW_PADDING_PX, ROW_PADDING_PX, ROW_PADDING_PX, ROW_PADDING_PX);
        row.setText(conversation.getThreadId()
                            + "\ntitle: " + conversation.getTitle()
                            + "\ncreatedAt: " + formatCreatedAt(conversation.getCreatedAt())
                            + "\nmeta: " + conversation.getMeta());
        row.setOnClickListener(view -> startActivity(AiAssistantChatActivity.createIntent(this, conversation.getThreadId())));
        return row;
    }

    @NonNull
    private String formatCreatedAt(@Nullable Date createdAt) {
        return createdAt == null ? "-" : DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM).format(createdAt);
    }
}
