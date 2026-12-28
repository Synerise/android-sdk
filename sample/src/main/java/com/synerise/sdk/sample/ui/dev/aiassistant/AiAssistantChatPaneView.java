package com.synerise.sdk.sample.ui.dev.aiassistant;

import android.content.Context;
import android.graphics.Color;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.core.widget.NestedScrollView;

import com.synerise.sdk.ai.assistant.chat.AiAssistantChat;
import com.synerise.sdk.ai.assistant.chat.error.AiAssistantChatErrorType;
import com.synerise.sdk.ai.assistant.chat.AiAssistantChatListener;
import com.synerise.sdk.ai.assistant.chat.error.AiAssistantChatError;
import com.synerise.sdk.ai.assistant.chat.AiAssistantChatState;
import com.synerise.sdk.ai.assistant.model.AiAssistantFeedback;
import com.synerise.sdk.ai.assistant.model.AiAssistantFeedbackVote;
import com.synerise.sdk.ai.assistant.model.AiAssistantHistory;
import com.synerise.sdk.ai.assistant.model.AiAssistantMessage;
import com.synerise.sdk.ai.assistant.model.AiAssistantPublicSettings;
import com.synerise.sdk.ai.assistant.model.AiAssistantToolStatus;
import com.synerise.sdk.ai.assistant.model.AiAssistantTurn;
import com.synerise.sdk.ai.assistant.model.element.AiAssistantBubbleTextElement;
import com.synerise.sdk.ai.assistant.model.element.AiAssistantButtonAction;
import com.synerise.sdk.ai.assistant.model.element.AiAssistantButtonActionType;
import com.synerise.sdk.ai.assistant.model.element.AiAssistantButtonElement;
import com.synerise.sdk.ai.assistant.model.element.AiAssistantCarouselElement;
import com.synerise.sdk.ai.assistant.model.element.AiAssistantElement;
import com.synerise.sdk.ai.assistant.model.element.AiAssistantTextElement;
import com.synerise.sdk.ai.assistant.model.product.AiAssistantProduct;
import com.synerise.sdk.ai.assistant.model.product.AiAssistantProductLink;
import com.synerise.sdk.core.net.IApiCall;
import com.synerise.sdk.core.net.IDataApiCall;
import com.synerise.sdk.error.ApiError;
import com.synerise.sdk.sample.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public class AiAssistantChatPaneView extends LinearLayout {

    private static final int HUMAN_BUBBLE_COLOR = Color.parseColor("#D6E6FF");
    private static final int ASSISTANT_BUBBLE_COLOR = Color.parseColor("#EEEEEE");
    private static final int PARTIAL_PREVIEW_BUBBLE_COLOR = Color.parseColor("#F5F5F5");
    private static final String PARTIAL_PREVIEW_SUFFIX = "  (partial, typing…)";
    private static final int PRODUCT_CARD_COLOR = Color.parseColor("#FFF6D6");
    private static final int PRODUCT_LINK_COLOR = Color.parseColor("#0B68FF");
    private static final int UNKNOWN_ELEMENT_COLOR = Color.parseColor("#9E9E9E");
    private static final int HISTORY_DIVIDER_COLOR = Color.parseColor("#6B7280");
    private static final int BUBBLE_PADDING_PX = 16;
    private static final int ELEMENT_MARGIN_PX = 6;
    private static final int PRODUCT_CARD_WIDTH_PX = 360;
    private static final String NO_TURN_YET = "-";
    private static final String PAGE_CONTEXT_KEY = "page_context";
    private static final String PAGE_CONTEXT_ITEM_ID_KEY = "itemId";
    private static final String PAGE_CONTEXT_PAGE_TYPE_KEY = "pageType";
    private static final String PRODUCT_PAGE_TYPE = "product";
    private static final String FIRST_PUBLIC_SETTINGS_CALL = "getPublicSettings() first call";
    private static final String SECOND_PUBLIC_SETTINGS_CALL = "getPublicSettings() second call";
    private static final int RESPONSE_FEEDBACK_STATUS_COLOR = Color.parseColor("#6B7280");
    private static final int RESPONSE_FEEDBACK_COMMENT_INPUT_WIDTH_EMS = 10;
    private static final String POSITIVE_VOTE_BUTTON_TEXT = "👍";
    private static final String NEGATIVE_VOTE_BUTTON_TEXT = "👎";
    private static final String RESPONSE_FEEDBACK_COMMENT_HINT = "comment (optional)";
    private static final String NOT_RATED_STATUS = "rating: none stored";

    private final TextView headerText;
    private final LinearLayout messagesContainer;
    private final NestedScrollView messagesScroll;
    private final LinearLayout messageInputRow;
    private final EditText messageInput;
    private final TextView logText;
    private final NestedScrollView logScroll;
    private final List<IApiCall<?>> pendingProductClickCalls = new ArrayList<>();
    private final List<IApiCall<?>> pendingResponseFeedbackCalls = new ArrayList<>();
    private final PaneChatListener paneChatListener = new PaneChatListener();
    private final Map<String, TextView> partialPreviewBubblesByMessageId = new HashMap<>();
    private final Map<String, Integer> partialPreviewCountsByMessageId = new HashMap<>();
    private final Set<String> drawnHumanMessageIds = new HashSet<>();
    private AiAssistantChat chat;
    private IDataApiCall<AiAssistantChat> chatCall;
    private IDataApiCall<AiAssistantHistory> historyCall;
    private IDataApiCall<AiAssistantPublicSettings> publicSettingsCall;
    private AiAssistantChatState chatState;
    private String lastTurnOutcome = NO_TURN_YET;
    private boolean isListenerOwnedByThisPane;
    private long turnStartedAtMillis = SystemClock.elapsedRealtime();
    private String conversationTitle;
    private String currentToolStatus;
    private Consumer<String> threadIdAssignedCallback;
    private Runnable chatInvalidatedCallback;
    private AiAssistantButtonElement lastPreviewButton;
    private AiAssistantProduct lastPreviewProduct;
    private AiAssistantProductLink lastPreviewProductLink;

    public AiAssistantChatPaneView(@NonNull Context context) {
        this(context, null);
    }

    public AiAssistantChatPaneView(@NonNull Context context, @Nullable AttributeSet attributes) {
        super(context, attributes);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.view_ai_assistant_chat_pane, this, true);
        headerText = findViewById(R.id.ai_assistant_pane_header);
        messagesContainer = findViewById(R.id.ai_assistant_pane_messages);
        messagesScroll = findViewById(R.id.ai_assistant_pane_messages_scroll);
        messageInputRow = findViewById(R.id.ai_assistant_pane_input_row);
        messageInput = findViewById(R.id.ai_assistant_pane_message_input);
        logText = findViewById(R.id.ai_assistant_pane_log);
        logScroll = findViewById(R.id.ai_assistant_pane_log_scroll);
        findViewById(R.id.ai_assistant_pane_send).setOnClickListener(view -> sendMessageFromInput());
        findViewById(R.id.ai_assistant_pane_cancel_turn).setOnClickListener(view -> cancelTurn());
        renderHeader();
    }

    public void bindChat(@NonNull AiAssistantChat chatToBind) {
        release();
        chat = chatToBind;
        lastTurnOutcome = NO_TURN_YET;
        conversationTitle = chatToBind.getTitle();
        currentToolStatus = null;
        drawnHumanMessageIds.clear();
        clearPartialPreviewBubbles();
        clearPreviewInteractiveElements();
        messagesContainer.removeAllViews();
        chatToBind.setListener(paneChatListener);
        isListenerOwnedByThisPane = true;
        showChatState(chatToBind.getState());
        appendLog("bound chat threadId=" + chatToBind.getThreadId() + " instance=" + describeInstance(chatToBind)
                          + " (this pane now owns the chat listener)");
        reattachToRunningTurn();
        renderHeader();
    }

    public void bindChatDeliveredBy(@NonNull String operationName, @NonNull IDataApiCall<AiAssistantChat> chatCallToExecute,
                                    @Nullable Consumer<AiAssistantChat> chatBoundCallback) {
        cancelChatCall();
        appendLog(operationName + " -> requested");
        chatCall = chatCallToExecute;
        chatCall.execute(
                deliveredChat -> bindDeliveredChat(operationName, deliveredChat, chatBoundCallback),
                apiError -> appendLog(operationName + " -> err " + describeApiError(apiError)));
    }

    @Nullable
    public static Map<String, Object> createPageContext(@Nullable String itemId) {
        if (TextUtils.isEmpty(itemId)) {
            return null;
        }
        Map<String, Object> productPageContext = new LinkedHashMap<>();
        productPageContext.put(PAGE_CONTEXT_PAGE_TYPE_KEY, PRODUCT_PAGE_TYPE);
        productPageContext.put(PAGE_CONTEXT_ITEM_ID_KEY, itemId);
        return Collections.<String, Object>singletonMap(PAGE_CONTEXT_KEY, productPageContext);
    }

    public void claimChatListener() {
        if (chat == null) {
            return;
        }
        chat.setListener(paneChatListener);
        isListenerOwnedByThisPane = true;
        showChatState(chat.getState());
        if (chat.isInvalidated()) {
            showChatInvalidated();
        }
    }

    public void detachChatListener() {
        if (chat != null) {
            chat.setListener(null);
        }
        isListenerOwnedByThisPane = false;
    }

    public void markListenerTakenByAnotherPane() {
        isListenerOwnedByThisPane = false;
        renderHeader();
        appendLog("listener taken by another pane: this pane receives no turns until it is resumed or acts on the chat again");
    }

    @Nullable
    public AiAssistantChat getChat() {
        return chat;
    }

    public void setThreadIdAssignedCallback(@Nullable Consumer<String> callback) {
        threadIdAssignedCallback = callback;
    }

    public void setChatInvalidatedCallback(@Nullable Runnable callback) {
        chatInvalidatedCallback = callback;
    }

    public void showChatInvalidated() {
        drawnHumanMessageIds.clear();
        clearPartialPreviewBubbles();
        messagesContainer.removeAllViews();
        setMessageInputEnabled(false);
        conversationTitle = null;
        renderHeader();
        appendLog("chat invalidated: it becomes READY again when its client is the current client again and Do Not Track is off");
    }

    public void hideMessageInput() {
        messageInputRow.setVisibility(GONE);
    }

    public void startWelcomeTurn() {
        if (!isChatBound()) {
            return;
        }
        prepareTurnStart("requestWelcomeMessage");
        chat.requestWelcomeMessage(null);
    }

    public void startWelcomeTurnWithMessageInputText() {
        if (!isChatBound()) {
            return;
        }
        String welcomeText = readMessageInputText();
        if (TextUtils.isEmpty(welcomeText)) {
            appendLog("Welcome with text needs a message in the message input");
            return;
        }
        messageInput.getText().clear();
        prepareTurnStart("requestWelcomeMessage \"" + welcomeText + "\"");
        chat.requestWelcomeMessage(welcomeText);
    }

    public void tapPreviewButton() {
        if (!isChatBound()) {
            return;
        }
        if (lastPreviewButton == null) {
            appendLog("Tap preview button: no BUTTON seen in a partial preview yet");
            return;
        }
        claimChatListener();
        appendLog("sendButtonAction(preview button \"" + lastPreviewButton.getText() + "\" isPartial="
                          + lastPreviewButton.isPartial() + ") - expect onError PARTIAL_ELEMENT endedTurn=false");
        chat.sendButtonAction(lastPreviewButton);
    }

    public void clickPreviewProduct() {
        if (!isChatBound()) {
            return;
        }
        if (lastPreviewProduct != null) {
            appendLog("preview product isPartial=" + lastPreviewProduct.isPartial() + " - expect err (partial message)");
            reportProductClick(lastPreviewProduct);
            return;
        }
        if (lastPreviewProductLink != null) {
            appendLog("preview product link isPartial=" + lastPreviewProductLink.isPartial() + " - expect err (partial message)");
            reportProductClick(lastPreviewProductLink);
            return;
        }
        appendLog("Click preview product: no CAROUSEL product or BUBBLE_TEXT link seen in a partial preview yet");
    }

    public void sendMessageText(@NonNull String messageText) {
        if (!isChatBound()) {
            return;
        }
        prepareTurnStart("sendMessage \"" + messageText + "\"");
        chat.sendMessage(messageText);
    }

    private void bindDeliveredChat(@NonNull String operationName, @NonNull AiAssistantChat deliveredChat,
                                   @Nullable Consumer<AiAssistantChat> chatBoundCallback) {
        chatCall = null;
        bindChat(deliveredChat);
        appendLog(operationName + " -> chat state=" + deliveredChat.getState());
        if (chatBoundCallback != null) {
            chatBoundCallback.accept(deliveredChat);
        }
    }

    private void cancelChatCall() {
        if (chatCall != null) {
            chatCall.cancel();
            chatCall = null;
        }
    }

    private void cancelTurn() {
        if (!isChatBound()) {
            return;
        }
        if (chat.getState() != AiAssistantChatState.RESPONDING) {
            appendLog("cancelTurn(): no turn is running");
            return;
        }
        chat.cancelTurn();
        appendLog("cancelTurn() called on the chat");
    }

    public void loadHistory() {
        if (!isChatBound()) {
            return;
        }
        if (historyCall != null) {
            historyCall.cancel();
        }
        appendLog("getHistory() -> sending");
        historyCall = chat.getHistory();
        historyCall.execute(
                history -> {
                    logMessages("history", history.getMessages());
                    renderHistory(history.getMessages());
                },
                apiError -> appendLog("getHistory() -> err " + describeApiError(apiError)));
    }

    public void applyPageContextItemId(@Nullable String itemId) {
        if (!isChatBound()) {
            return;
        }
        Map<String, Object> additionalContextValues = chat.getAdditionalContext();
        Map<String, Object> pageContext = createPageContext(itemId);
        if (pageContext == null) {
            additionalContextValues.remove(PAGE_CONTEXT_KEY);
        } else {
            additionalContextValues.putAll(pageContext);
        }
        chat.setAdditionalContext(additionalContextValues);
        appendLog("setAdditionalContext(" + chat.getAdditionalContext() + ") - used from the next turn");
        renderHeader();
    }

    public void loadPublicSettings() {
        if (!isChatBound()) {
            return;
        }
        if (publicSettingsCall != null) {
            publicSettingsCall.cancel();
        }
        requestPublicSettings(FIRST_PUBLIC_SETTINGS_CALL, () -> requestPublicSettings(SECOND_PUBLIC_SETTINGS_CALL, null));
    }

    private void requestPublicSettings(@NonNull String callName, @Nullable Runnable onSettingsDelivered) {
        long requestedAtMillis = SystemClock.elapsedRealtime();
        appendLog(callName + " -> sending");
        publicSettingsCall = chat.getPublicSettings();
        publicSettingsCall.execute(
                publicSettings -> {
                    appendLog(callName + " -> " + describePublicSettings(publicSettings) + " in "
                                      + (SystemClock.elapsedRealtime() - requestedAtMillis) + " ms");
                    if (onSettingsDelivered != null) {
                        onSettingsDelivered.run();
                    }
                },
                apiError -> appendLog(callName + " -> err " + describeApiError(apiError) + " in "
                                              + (SystemClock.elapsedRealtime() - requestedAtMillis) + " ms"));
    }

    public void cancelPendingRequests() {
        cancelChatCall();
        if (historyCall != null) {
            historyCall.cancel();
            historyCall = null;
        }
        if (publicSettingsCall != null) {
            publicSettingsCall.cancel();
            publicSettingsCall = null;
        }
        for (IApiCall<?> productClickCall : pendingProductClickCalls) {
            productClickCall.cancel();
        }
        pendingProductClickCalls.clear();
        for (IApiCall<?> responseFeedbackCall : pendingResponseFeedbackCalls) {
            responseFeedbackCall.cancel();
        }
        pendingResponseFeedbackCalls.clear();
    }

    public void release() {
        cancelPendingRequests();
        if (isListenerOwnedByThisPane && chat.getState() == AiAssistantChatState.RESPONDING) {
            chat.cancelTurn();
        }
        detachChatListener();
    }

    public void appendLog(@NonNull String message) {
        String line = isOnMainThread() ? message : message + " [thread=" + Thread.currentThread().getName() + "]";
        post(() -> {
            logText.append(line + "\n");
            logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    public void clearLog() {
        post(() -> logText.setText(""));
    }

    public void logMessages(@NonNull String source, @NonNull List<AiAssistantMessage> messages) {
        appendLog(source + ": " + messages.size() + " messages");
        for (AiAssistantMessage message : messages) {
            appendLog("  " + describeMessage(message));
        }
    }

    @NonNull
    public static String describeInstance(@NonNull AiAssistantChat chatInstance) {
        return Integer.toHexString(System.identityHashCode(chatInstance));
    }

    @NonNull
    public static String describeApiError(@NonNull ApiError apiError) {
        return apiError.getMessage() + ", http " + apiError.getHttpCode() + describeChatErrorHttpStatus(apiError);
    }

    @NonNull
    private static String describeChatErrorHttpStatus(@NonNull ApiError apiError) {
        AiAssistantChatError chatError = AiAssistantChatError.fromApiError(apiError);
        Integer chatErrorHttpStatus = chatError == null ? null : chatError.getHttpStatus();
        return chatErrorHttpStatus == null ? "" : ", chat error http " + chatErrorHttpStatus;
    }

    private boolean isChatBound() {
        if (chat == null) {
            appendLog("no chat bound: tap Start or Resume first");
            return false;
        }
        return true;
    }

    private void reattachToRunningTurn() {
        if (chat.getState() != AiAssistantChatState.RESPONDING) {
            return;
        }
        List<AiAssistantMessage> runningTurnMessages = chat.getRunningTurnMessages();
        for (AiAssistantMessage message : runningTurnMessages) {
            if (message.isHumanMessage()) {
                renderHumanMessageOfTurn(message);
            } else {
                renderMessage(message);
            }
        }
        appendLog("reattached to running turn (" + runningTurnMessages.size() + " messages)");
    }

    private void prepareTurnStart(@NonNull String turnDescription) {
        claimChatListener();
        turnStartedAtMillis = SystemClock.elapsedRealtime();
        logTurnEvent("start", turnDescription + " threadId=" + chat.getThreadId());
    }

    private void showChatState(@NonNull AiAssistantChatState state) {
        chatState = state;
        setMessageInputEnabled(state == AiAssistantChatState.READY);
        renderHeader();
    }

    private void finishTrackedTurn(@NonNull String turnOutcome) {
        lastTurnOutcome = turnOutcome;
        renderHeader();
    }

    private void notifyChatInvalidatedCallback() {
        if (chatInvalidatedCallback != null) {
            chatInvalidatedCallback.run();
        }
    }

    private void setMessageInputEnabled(boolean isEnabled) {
        messageInput.setEnabled(isEnabled);
        findViewById(R.id.ai_assistant_pane_send).setEnabled(isEnabled);
    }

    private void logTurnEvent(@NonNull String callbackName, @NonNull String details) {
        appendLog("+" + (SystemClock.elapsedRealtime() - turnStartedAtMillis) + " " + callbackName + " " + details);
    }

    private void sendMessageFromInput() {
        String messageText = readMessageInputText();
        if (TextUtils.isEmpty(messageText)) {
            appendLog("message is empty");
            return;
        }
        messageInput.getText().clear();
        sendMessageText(messageText);
    }

    @NonNull
    private String readMessageInputText() {
        return messageInput.getText() == null ? "" : messageInput.getText().toString().trim();
    }

    private void sendButtonAction(@NonNull AiAssistantButtonElement buttonElement) {
        if (!isChatBound()) {
            return;
        }
        prepareTurnStart("sendButtonAction \"" + buttonElement.getText() + "\"");
        chat.sendButtonAction(buttonElement);
    }

    private void reportProductClick(@NonNull AiAssistantProduct product) {
        if (!isChatBound()) {
            return;
        }
        String clickDescription = "click " + product.getItemId() + " seqNo=" + product.getSeqNo() + " from=CAROUSEL";
        sendProductClickReport(clickDescription, chat.reportProductClick(product));
    }

    private void reportProductClick(@NonNull AiAssistantProductLink productLink) {
        if (!isChatBound()) {
            return;
        }
        String clickDescription = "click " + productLink.getItemId() + " seqNo=" + productLink.getSeqNo() + " from=BUBBLE_TEXT";
        sendProductClickReport(clickDescription, chat.reportProductClick(productLink));
    }

    private void sendProductClickReport(@NonNull String clickDescription, @NonNull IApiCall<?> productClickCall) {
        appendLog(clickDescription + " -> sending");
        pendingProductClickCalls.add(productClickCall);
        productClickCall.execute(
                () -> {
                    pendingProductClickCalls.remove(productClickCall);
                    appendLog(clickDescription + " -> ok");
                },
                apiError -> {
                    pendingProductClickCalls.remove(productClickCall);
                    appendLog(clickDescription + " -> err " + describeApiError(apiError));
                });
    }

    private void handleButtonTap(@NonNull AiAssistantButtonElement buttonElement) {
        if (buttonElement.getAction().getType() == AiAssistantButtonActionType.MESSAGE) {
            sendButtonAction(buttonElement);
            return;
        }
        sendButtonActionWithoutTurn(buttonElement);
    }

    private void sendButtonActionWithoutTurn(@NonNull AiAssistantButtonElement buttonElement) {
        if (!isChatBound()) {
            return;
        }
        claimChatListener();
        AiAssistantButtonAction action = buttonElement.getAction();
        appendLog("sendButtonAction " + action.getType() + " \"" + buttonElement.getText() + "\" url=" + action.getUrl()
                          + " name=" + action.getName() + " command=" + action.getCommand());
        chat.sendButtonAction(buttonElement);
    }

    private void handleProductClick(@NonNull AiAssistantProduct product) {
        if (!isChatBound()) {
            return;
        }
        claimChatListener();
        AiAssistantButtonAction productAction = product.getAction();
        boolean isActionPassedOn = chat.handleProductClick(product);
        appendLog("handleProductClick " + product.getItemId() + " action=" + (productAction == null ? "none" : productAction.getType())
                          + " -> " + isActionPassedOn);
    }

    private void handleProductClick(@NonNull AiAssistantProductLink productLink) {
        if (!isChatBound()) {
            return;
        }
        boolean isLinkPassedOn = chat.handleProductClick(productLink);
        appendLog("handleProductClick " + productLink.getItemId() + " url=" + productLink.getUrl() + " -> " + isLinkPassedOn);
    }

    private void renderMessage(@NonNull AiAssistantMessage message) {
        if (message.isHumanMessage()) {
            addHumanBubble(describeHumanMessageText(message));
            return;
        }
        for (AiAssistantElement element : message.getElements()) {
            renderAiElement(element);
        }
    }

    private void renderAiElement(@NonNull AiAssistantElement element) {
        if (element instanceof AiAssistantTextElement) {
            addAssistantTextBubble(element, ((AiAssistantTextElement) element).getText());
        } else if (element instanceof AiAssistantBubbleTextElement) {
            addBubbleTextElement((AiAssistantBubbleTextElement) element);
        } else if (element instanceof AiAssistantCarouselElement) {
            addCarousel((AiAssistantCarouselElement) element);
        } else if (element instanceof AiAssistantButtonElement) {
            addButtonChip((AiAssistantButtonElement) element);
        } else {
            addMessageView(createLabel("unknown element: " + element.getTypeName(), UNKNOWN_ELEMENT_COLOR), Gravity.START);
        }
    }

    private void renderHistory(@NonNull List<AiAssistantMessage> messages) {
        String historyDivider = "---------- history (" + messages.size() + " messages) ----------";
        addMessageView(createLabel(historyDivider, HISTORY_DIVIDER_COLOR), Gravity.CENTER_HORIZONTAL);
        for (AiAssistantMessage message : messages) {
            renderMessage(message);
            addResponseFeedbackRowWhenRateable(message);
        }
        addMessageView(createLabel("---------- end of history ----------", HISTORY_DIVIDER_COLOR), Gravity.CENTER_HORIZONTAL);
    }

    private void addResponseFeedbackRowWhenRateable(@NonNull AiAssistantMessage message) {
        if (!isRateableAssistantAnswer(message)) {
            return;
        }
        TextView feedbackStatus = createLabel(describeStoredFeedback(message.getFeedback()), RESPONSE_FEEDBACK_STATUS_COLOR);
        EditText commentInput = createResponseFeedbackCommentInput();
        LinearLayout feedbackRow = new LinearLayout(getContext());
        feedbackRow.setOrientation(HORIZONTAL);
        feedbackRow.setGravity(Gravity.CENTER_VERTICAL);
        feedbackRow.addView(createVoteButton(message, AiAssistantFeedbackVote.POSITIVE, commentInput, feedbackStatus));
        feedbackRow.addView(createVoteButton(message, AiAssistantFeedbackVote.NEGATIVE, commentInput, feedbackStatus));
        feedbackRow.addView(commentInput);
        addMessageView(feedbackRow, Gravity.START);
        addMessageView(feedbackStatus, Gravity.START);
    }

    @NonNull
    private EditText createResponseFeedbackCommentInput() {
        EditText commentInput = new EditText(getContext());
        commentInput.setHint(RESPONSE_FEEDBACK_COMMENT_HINT);
        commentInput.setEms(RESPONSE_FEEDBACK_COMMENT_INPUT_WIDTH_EMS);
        return commentInput;
    }

    @NonNull
    private Button createVoteButton(@NonNull AiAssistantMessage ratedMessage, @NonNull AiAssistantFeedbackVote vote,
                                    @NonNull EditText commentInput, @NonNull TextView feedbackStatus) {
        Button voteButton = new Button(getContext());
        voteButton.setText(vote == AiAssistantFeedbackVote.POSITIVE ? POSITIVE_VOTE_BUTTON_TEXT : NEGATIVE_VOTE_BUTTON_TEXT);
        voteButton.setOnClickListener(view -> sendResponseFeedback(ratedMessage, vote, readCommentOrNull(commentInput), feedbackStatus));
        return voteButton;
    }

    private void sendResponseFeedback(@NonNull AiAssistantMessage ratedMessage, @NonNull AiAssistantFeedbackVote vote,
                                      @Nullable String comment, @NonNull TextView feedbackStatus) {
        if (!isChatBound()) {
            return;
        }
        String feedbackDescription = "sendResponseFeedback seqNo=" + ratedMessage.getSeqNo() + " vote=" + vote
                + " comment=" + (comment == null ? "none" : comment.length() + " chars");
        IApiCall<?> responseFeedbackCall = chat.sendResponseFeedback(ratedMessage, vote, comment);
        appendLog(feedbackDescription + " -> sending");
        feedbackStatus.setText("rating: sending " + vote);
        pendingResponseFeedbackCalls.add(responseFeedbackCall);
        responseFeedbackCall.execute(
                () -> {
                    pendingResponseFeedbackCalls.remove(responseFeedbackCall);
                    feedbackStatus.setText("rating: sent " + vote + " (getFeedback() shows it after Get history)");
                    appendLog(feedbackDescription + " -> ok");
                },
                apiError -> {
                    pendingResponseFeedbackCalls.remove(responseFeedbackCall);
                    feedbackStatus.setText("rating: err " + apiError.getMessage());
                    appendLog(feedbackDescription + " -> err " + describeApiError(apiError));
                });
    }

    private void addHumanBubble(@NonNull String messageText) {
        addMessageView(createBubble(messageText, HUMAN_BUBBLE_COLOR), Gravity.END);
    }

    private void renderHumanMessageOfTurn(@NonNull AiAssistantMessage humanMessage) {
        String messageId = humanMessage.getMessageId();
        if (isHumanMessageAlreadyDrawn(messageId)) {
            appendLog("HUMAN messageId=" + messageId + " already drawn: not drawn again");
            return;
        }
        if (messageId != null) {
            drawnHumanMessageIds.add(messageId);
        }
        addHumanBubble(describeHumanMessageText(humanMessage));
    }

    private boolean isHumanMessageAlreadyDrawn(@Nullable String messageId) {
        return messageId != null && drawnHumanMessageIds.contains(messageId);
    }

    private void renderPartialPreview(@NonNull AiAssistantMessage partialMessage) {
        String messageId = partialMessage.getMessageId();
        if (messageId == null) {
            return;
        }
        String previewText = describePartialPreviewText(partialMessage.getElements());
        int previewCount = countPartialPreview(messageId);
        logTurnEvent("onPartialMessageReceive", previewText.length() + " chars (preview #" + previewCount + ") "
                + describePartialFlags(partialMessage));
        rememberPreviewInteractiveElements(partialMessage.getElements());
        TextView previewBubble = partialPreviewBubblesByMessageId.get(messageId);
        if (previewBubble == null) {
            previewBubble = createBubble("", PARTIAL_PREVIEW_BUBBLE_COLOR);
            partialPreviewBubblesByMessageId.put(messageId, previewBubble);
            addMessageView(previewBubble, Gravity.START);
        }
        previewBubble.setText(previewText + PARTIAL_PREVIEW_SUFFIX);
        messagesScroll.post(() -> messagesScroll.fullScroll(View.FOCUS_DOWN));
    }

    private int countPartialPreview(@NonNull String messageId) {
        Integer previousCount = partialPreviewCountsByMessageId.get(messageId);
        int previewCount = previousCount == null ? 1 : previousCount + 1;
        partialPreviewCountsByMessageId.put(messageId, previewCount);
        return previewCount;
    }

    private void removePartialPreview(@NonNull String messageId) {
        TextView previewBubble = takePartialPreviewBubble(messageId);
        if (previewBubble != null) {
            messagesContainer.removeView(previewBubble);
        }
    }

    @Nullable
    private TextView takePartialPreviewBubble(@Nullable String messageId) {
        if (messageId == null) {
            return null;
        }
        partialPreviewCountsByMessageId.remove(messageId);
        return partialPreviewBubblesByMessageId.remove(messageId);
    }

    private void replacePartialPreviewWithFinalMessage(@NonNull AiAssistantMessage finalMessage) {
        TextView previewBubble = takePartialPreviewBubble(finalMessage.getMessageId());
        int previewPosition = previewBubble == null ? -1 : messagesContainer.indexOfChild(previewBubble);
        int messageViewCountBeforeRender = messagesContainer.getChildCount();
        renderMessage(finalMessage);
        if (previewPosition < 0) {
            return;
        }
        moveRenderedMessageViewsAfterPreview(messageViewCountBeforeRender, previewPosition);
        messagesContainer.removeView(previewBubble);
    }

    private void moveRenderedMessageViewsAfterPreview(int firstRenderedViewIndex, int previewPosition) {
        int renderedViewCount = messagesContainer.getChildCount() - firstRenderedViewIndex;
        for (int i = 0; i < renderedViewCount; i++) {
            View renderedView = messagesContainer.getChildAt(firstRenderedViewIndex + i);
            messagesContainer.removeViewAt(firstRenderedViewIndex + i);
            messagesContainer.addView(renderedView, previewPosition + 1 + i, renderedView.getLayoutParams());
        }
    }

    private void clearPartialPreviewBubbles() {
        partialPreviewBubblesByMessageId.clear();
        partialPreviewCountsByMessageId.clear();
    }

    private void rememberPreviewInteractiveElements(@NonNull List<AiAssistantElement> previewElements) {
        for (AiAssistantElement previewElement : previewElements) {
            if (previewElement instanceof AiAssistantButtonElement) {
                lastPreviewButton = (AiAssistantButtonElement) previewElement;
                break;
            }
        }
        for (AiAssistantElement previewElement : previewElements) {
            if (rememberFirstPreviewProductOrLink(previewElement)) {
                return;
            }
        }
    }

    private boolean rememberFirstPreviewProductOrLink(@NonNull AiAssistantElement previewElement) {
        if (previewElement instanceof AiAssistantCarouselElement) {
            List<AiAssistantProduct> previewProducts = ((AiAssistantCarouselElement) previewElement).getProducts();
            if (!previewProducts.isEmpty()) {
                lastPreviewProduct = previewProducts.get(0);
                lastPreviewProductLink = null;
                return true;
            }
        }
        if (previewElement instanceof AiAssistantBubbleTextElement) {
            List<AiAssistantProductLink> previewLinks = ((AiAssistantBubbleTextElement) previewElement).getProductLinks();
            if (!previewLinks.isEmpty()) {
                lastPreviewProductLink = previewLinks.get(0);
                lastPreviewProduct = null;
                return true;
            }
        }
        return false;
    }

    private void clearPreviewInteractiveElements() {
        lastPreviewButton = null;
        lastPreviewProduct = null;
        lastPreviewProductLink = null;
    }

    private void addAssistantTextBubble(@NonNull AiAssistantElement element, @NonNull String text) {
        addMessageView(createBubble(element.getType() + ": " + text, ASSISTANT_BUBBLE_COLOR), Gravity.START);
    }

    private void addBubbleTextElement(@NonNull AiAssistantBubbleTextElement bubbleTextElement) {
        addAssistantTextBubble(bubbleTextElement, bubbleTextElement.getText());
        for (AiAssistantProductLink productLink : bubbleTextElement.getProductLinks()) {
            TextView linkRow = createLabel("link: " + productLink.getItemId() + " " + productLink.getUrl(), PRODUCT_LINK_COLOR);
            linkRow.setOnClickListener(view -> handleProductClick(productLink));
            addMessageView(linkRow, Gravity.START);
        }
    }

    private void addCarousel(@NonNull AiAssistantCarouselElement carouselElement) {
        LinearLayout cardsRow = new LinearLayout(getContext());
        cardsRow.setOrientation(HORIZONTAL);
        for (AiAssistantProduct product : carouselElement.getProducts()) {
            cardsRow.addView(createProductCard(product));
        }
        if (carouselElement.getProducts().isEmpty()) {
            cardsRow.addView(createLabel("carousel with 0 products", UNKNOWN_ELEMENT_COLOR));
        }
        HorizontalScrollView carouselScroll = new HorizontalScrollView(getContext());
        carouselScroll.addView(cardsRow);
        addMessageView(carouselScroll, Gravity.START);
    }

    @NonNull
    private View createProductCard(@NonNull AiAssistantProduct product) {
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(VERTICAL);
        card.setBackgroundColor(PRODUCT_CARD_COLOR);
        card.setPadding(BUBBLE_PADDING_PX, BUBBLE_PADDING_PX, BUBBLE_PADDING_PX, BUBBLE_PADDING_PX);
        LayoutParams cardLayoutParams = new LayoutParams(PRODUCT_CARD_WIDTH_PX, LayoutParams.WRAP_CONTENT);
        cardLayoutParams.setMarginEnd(ELEMENT_MARGIN_PX);
        card.setLayoutParams(cardLayoutParams);
        card.addView(createLabel(product.getTitle() == null ? "(no title)" : product.getTitle(), Color.BLACK));
        card.addView(createLabel(describePrice(product), Color.DKGRAY));
        card.addView(createLabel("itemId " + product.getItemId(), Color.DKGRAY));
        card.setOnClickListener(view -> handleProductClick(product));
        return card;
    }

    private void addButtonChip(@NonNull AiAssistantButtonElement buttonElement) {
        Button chip = new Button(getContext());
        chip.setAllCaps(false);
        chip.setText(buttonElement.getText() + " [" + buttonElement.getAction().getType() + "]");
        chip.setEnabled(!buttonElement.isDisabled());
        chip.setOnClickListener(view -> handleButtonTap(buttonElement));
        addMessageView(chip, Gravity.START);
    }

    @NonNull
    private TextView createBubble(@NonNull String text, int backgroundColor) {
        TextView bubble = createLabel(text, Color.BLACK);
        bubble.setBackgroundColor(backgroundColor);
        bubble.setPadding(BUBBLE_PADDING_PX, BUBBLE_PADDING_PX, BUBBLE_PADDING_PX, BUBBLE_PADDING_PX);
        return bubble;
    }

    @NonNull
    private TextView createLabel(@NonNull String text, int textColor) {
        TextView label = new TextView(getContext());
        label.setText(text);
        label.setTextColor(textColor);
        label.setTextSize(13);
        return label;
    }

    private void addMessageView(@NonNull View messageView, int horizontalGravity) {
        LayoutParams messageLayoutParams = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        messageLayoutParams.gravity = horizontalGravity;
        messageLayoutParams.topMargin = ELEMENT_MARGIN_PX;
        messagesContainer.addView(messageView, messageLayoutParams);
        messagesScroll.post(() -> messagesScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void renderHeader() {
        String threadId = chat == null || chat.getThreadId() == null ? "-" : chat.getThreadId();
        String instance = chat == null ? "-" : describeInstance(chat);
        String currentState = chat == null ? "-" : chat.getState().name();
        String currentTitle = chat == null || chat.getTitle() == null ? "-" : chat.getTitle();
        String currentAdditionalContext = chat == null ? "-" : String.valueOf(chat.getAdditionalContext());
        String listenerOwnership = isListenerOwnedByThisPane ? "" : " (listener in another pane)";
        headerText.setText("threadId " + threadId
                                   + "\ninstance " + instance + " | getState() " + currentState
                                   + " (onStateChange " + (chatState == null ? "-" : chatState.name()) + ")"
                                   + listenerOwnership + " | last turn " + lastTurnOutcome
                                   + "\ngetTitle() " + currentTitle
                                   + " (onTitleChange " + (conversationTitle == null ? "-" : conversationTitle) + ")"
                                   + "\ngetAdditionalContext() " + currentAdditionalContext
                                   + "\ntool " + (currentToolStatus == null ? "-" : currentToolStatus));
    }

    private static boolean isRateableAssistantAnswer(@NonNull AiAssistantMessage message) {
        return message.isAiMessage() && !message.isPartial() && message.getSeqNo() != null;
    }

    @NonNull
    private static String describeStoredFeedback(@Nullable AiAssistantFeedback storedFeedback) {
        if (storedFeedback == null) {
            return NOT_RATED_STATUS;
        }
        String storedComment = storedFeedback.getComment() == null ? "" : " comment=\"" + storedFeedback.getComment() + "\"";
        return "rating: stored " + storedFeedback.getVote() + storedComment;
    }

    @Nullable
    private static String readCommentOrNull(@NonNull EditText commentInput) {
        String comment = commentInput.getText() == null ? "" : commentInput.getText().toString();
        return comment.isEmpty() ? null : comment;
    }

    @NonNull
    private static String describeHumanMessageText(@NonNull AiAssistantMessage humanMessage) {
        if (humanMessage.getElements().isEmpty()) {
            return humanMessage.getHumanText() == null ? "" : humanMessage.getHumanText();
        }
        AiAssistantElement firstHumanElement = humanMessage.getElements().get(0);
        String firstHumanElementText = readTextOrNull(firstHumanElement);
        if (firstHumanElementText != null) {
            return firstHumanElementText;
        }
        if (firstHumanElement instanceof AiAssistantButtonElement) {
            return ((AiAssistantButtonElement) firstHumanElement).getText();
        }
        return "shopper " + firstHumanElement.getTypeName() + ": " + firstHumanElement.getRawJson();
    }

    @NonNull
    private static String describeProduct(@NonNull AiAssistantProduct product) {
        return (product.getTitle() == null ? "" : product.getTitle()) + " (" + product.getItemId() + ")";
    }

    @NonNull
    private static String describePrice(@NonNull AiAssistantProduct product) {
        if (product.getPrice() == null) {
            return "no price";
        }
        String currency = product.getCurrency() == null ? "" : " " + product.getCurrency();
        String salePrice = product.getSalePrice() == null ? "" : String.format(Locale.US, " (sale %.2f)", product.getSalePrice());
        return String.format(Locale.US, "%.2f", product.getPrice()) + currency + salePrice;
    }

    @NonNull
    private static String describeMessage(@NonNull AiAssistantMessage message) {
        return message.getType() + " messageId=" + message.getMessageId() + " seqNo=" + message.getSeqNo()
                + " elements=" + describeElementTypes(message.getElements())
                + " isPartial=" + message.isPartial()
                + (message.getHumanText() == null ? "" : " text=\"" + message.getHumanText() + "\"")
                + " rawJsonKeys=" + new TreeSet<>(message.getRawJson().keySet());
    }

    @NonNull
    private static String describePublicSettings(@NonNull AiAssistantPublicSettings publicSettings) {
        return "assistantVisible=" + publicSettings.isAssistantVisible()
                + " responseFeedbackEnabled=" + publicSettings.isResponseFeedbackEnabled()
                + " cartEnabled=" + publicSettings.isCartEnabled()
                + " raw=" + publicSettings.getRawJson();
    }

    @NonNull
    private static String describePartialFlags(@NonNull AiAssistantMessage partialMessage) {
        List<String> elementFlags = new ArrayList<>();
        for (AiAssistantElement element : partialMessage.getElements()) {
            elementFlags.add(element.getTypeName() + ":" + element.isPartial() + describeProductPartialFlags(element));
        }
        return "isPartial=" + partialMessage.isPartial() + " elements=" + elementFlags;
    }

    @NonNull
    private static String describeProductPartialFlags(@NonNull AiAssistantElement element) {
        List<Boolean> productFlags = new ArrayList<>();
        if (element instanceof AiAssistantCarouselElement) {
            for (AiAssistantProduct product : ((AiAssistantCarouselElement) element).getProducts()) {
                productFlags.add(product.isPartial());
            }
        } else if (element instanceof AiAssistantBubbleTextElement) {
            for (AiAssistantProductLink productLink : ((AiAssistantBubbleTextElement) element).getProductLinks()) {
                productFlags.add(productLink.isPartial());
            }
        }
        return productFlags.isEmpty() ? "" : " products=" + productFlags;
    }

    @NonNull
    private static String describePartialPreviewText(@NonNull List<AiAssistantElement> previewElements) {
        StringBuilder previewText = new StringBuilder();
        for (AiAssistantElement previewElement : previewElements) {
            String previewElementText = readTextOrNull(previewElement);
            if (previewElementText != null) {
                previewText.append(previewElementText);
            } else {
                previewText.append("[").append(previewElement.getTypeName()).append("]");
            }
        }
        return previewText.toString();
    }

    @Nullable
    private static String readTextOrNull(@NonNull AiAssistantElement element) {
        if (element instanceof AiAssistantTextElement) {
            return ((AiAssistantTextElement) element).getText();
        }
        if (element instanceof AiAssistantBubbleTextElement) {
            return ((AiAssistantBubbleTextElement) element).getText();
        }
        return null;
    }

    @NonNull
    private static String describeElementTypes(@NonNull List<AiAssistantElement> elements) {
        List<String> elementTypes = new ArrayList<>();
        for (AiAssistantElement element : elements) {
            elementTypes.add(element.getTypeName());
        }
        return elementTypes.toString();
    }

    @NonNull
    private static String describeToolStatus(@NonNull AiAssistantToolStatus toolStatus) {
        return toolStatus.getType().getApiName() + " name=" + toolStatus.getDisplayName() + " callId=" + toolStatus.getToolCallId()
                + " args=" + toolStatus.getArguments();
    }

    @NonNull
    private static String describeChatError(@NonNull AiAssistantChatError chatError) {
        return chatError.getType() + " endedTurn=" + chatError.hasEndedTurn() + " http=" + chatError.getHttpStatus() + " code=" + chatError.getErrorCode()
                + " retryAfterSeconds=" + chatError.getRetryAfterSeconds() + " message=" + chatError.getMessage();
    }

    private static boolean isOnMainThread() {
        return Looper.myLooper() == Looper.getMainLooper();
    }

    private final class PaneChatListener implements AiAssistantChatListener {

        @Override
        public void onMessageReceive(@NonNull AiAssistantMessage message) {
            logTurnEvent("onMessageReceive", describeMessage(message));
            if (message.isHumanMessage()) {
                renderHumanMessageOfTurn(message);
            } else {
                replacePartialPreviewWithFinalMessage(message);
            }
        }

        @Override
        public void onPartialMessageReceive(@NonNull AiAssistantMessage partialMessage) {
            renderPartialPreview(partialMessage);
        }

        @Override
        public void onPartialMessagesRetract(@NonNull List<String> messageIds) {
            logTurnEvent("onPartialMessagesRetract", "messageIds=" + messageIds);
            for (String messageId : messageIds) {
                removePartialPreview(messageId);
            }
        }

        @Override
        public void onStateChange(@NonNull AiAssistantChatState state) {
            logTurnEvent("onStateChange", state.name());
            showChatState(state);
        }

        @Override
        public void onTurnComplete(@NonNull AiAssistantTurn turn) {
            logTurnEvent("onTurnComplete", "messages=" + turn.getMessages().size() + " seqNo=" + turn.getSeqNo());
            finishTrackedTurn("completed");
            for (AiAssistantMessage turnMessage : turn.getMessages()) {
                addResponseFeedbackRowWhenRateable(turnMessage);
            }
        }

        @Override
        public void onError(@NonNull AiAssistantChatError error) {
            logTurnEvent("onError", describeChatError(error));
            if (error.hasEndedTurn()) {
                finishTrackedTurn("failed: " + error.getType());
            } else {
                renderHeader();
            }
            if (error.getType() == AiAssistantChatErrorType.CHAT_INVALIDATED) {
                showChatInvalidated();
                notifyChatInvalidatedCallback();
            }
        }

        @Override
        public void onTitleChange(@NonNull String title) {
            logTurnEvent("onTitleChange", title);
            conversationTitle = title;
            renderHeader();
        }

        @Override
        public void onToolStatusChange(@NonNull AiAssistantToolStatus toolStatus) {
            logTurnEvent("onToolStatusChange", describeToolStatus(toolStatus));
            currentToolStatus = toolStatus.getType().getApiName() + " " + toolStatus.getDisplayName();
            renderHeader();
        }

        @Override
        public void onThreadIdAssign(@NonNull String threadId) {
            logTurnEvent("onThreadIdAssign", threadId);
            renderHeader();
            if (threadIdAssignedCallback != null) {
                threadIdAssignedCallback.accept(threadId);
            }
        }

        @Override
        public void onCustomAction(@NonNull String name, @NonNull Map<String, Object> parameters) {
            appendLog("onCustomAction name=" + name + " parameters=" + parameters);
        }

        @Override
        public void onCommand(@NonNull Map<String, Object> command) {
            appendLog("onCommand " + command);
        }
    }
}
