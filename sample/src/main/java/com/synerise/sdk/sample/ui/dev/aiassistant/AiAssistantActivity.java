package com.synerise.sdk.sample.ui.dev.aiassistant;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Nullable;

import com.synerise.sdk.sample.R;
import com.synerise.sdk.sample.ui.BaseActivity;
import com.synerise.sdk.sample.util.ToolbarHelper;

public class AiAssistantActivity extends BaseActivity {

    public static Intent createIntent(Context context) {
        return new Intent(context, AiAssistantActivity.class);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dev_ai_assistant);
        ToolbarHelper.setUpChildToolbar(this, R.string.ai_assistant);

        findViewById(R.id.btn_chat).setOnClickListener(view ->
                startActivity(AiAssistantChatActivity.createIntent(this)));
        findViewById(R.id.btn_conversations).setOnClickListener(view ->
                startActivity(AiAssistantConversationsActivity.createIntent(this)));
        findViewById(R.id.btn_two_chats).setOnClickListener(view ->
                startActivity(AiAssistantTwoChatsActivity.createIntent(this)));
        findViewById(R.id.btn_client_context).setOnClickListener(view ->
                startActivity(AiAssistantClientContextActivity.createIntent(this)));
        findViewById(R.id.btn_inapp_bridge).setOnClickListener(view ->
                startActivity(AiAssistantInAppBridgeActivity.createIntent(this)));
        findViewById(R.id.btn_inline_chat).setOnClickListener(view ->
                startActivity(AiAssistantInlineChatActivity.createIntent(this)));
        findViewById(R.id.btn_verification).setOnClickListener(view ->
                startActivity(AiAssistantVerificationActivity.createIntent(this)));
    }
}
