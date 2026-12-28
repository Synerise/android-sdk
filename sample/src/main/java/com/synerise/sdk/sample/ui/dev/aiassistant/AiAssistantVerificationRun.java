package com.synerise.sdk.sample.ui.dev.aiassistant;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.synerise.sdk.ai.assistant.chat.AiAssistantChat;
import com.synerise.sdk.ai.assistant.chat.AiAssistantChatListener;
import com.synerise.sdk.ai.assistant.chat.AiAssistantChatState;
import com.synerise.sdk.ai.assistant.chat.error.AiAssistantChatError;
import com.synerise.sdk.ai.assistant.chat.error.AiAssistantChatErrorType;
import com.synerise.sdk.ai.assistant.model.AiAssistantMessage;
import com.synerise.sdk.ai.assistant.model.AiAssistantMessageType;
import com.synerise.sdk.ai.assistant.model.AiAssistantTurn;
import com.synerise.sdk.ai.assistant.model.element.AiAssistantElement;
import com.synerise.sdk.core.Synerise;
import com.synerise.sdk.core.listeners.DataActionListener;
import com.synerise.sdk.core.net.IApiCall;
import com.synerise.sdk.core.net.IDataApiCall;
import com.synerise.sdk.error.ApiError;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class AiAssistantVerificationRun {

    static final String LOG_TAG = "AiAssistantVerification";
    static final long TURN_TIMEOUT_MILLIS = 60_000L;
    static final long NON_TURN_TIMEOUT_MILLIS = 15_000L;
    static final long NOTHING_AFTER_QUIET_PERIOD_MILLIS = 2_000L;
    static final int MAX_LOGGED_TEXT_LENGTH = 40;

    enum Status {
        NOT_RUN, RUNNING, PASS, FAIL, SKIP
    }

    enum ChatEventKind {
        STATE_CHANGED, MESSAGE_RECEIVED, PARTIAL_MESSAGE_RECEIVED, PARTIAL_MESSAGE_RETRACTED, TURN_COMPLETED, ERROR,
        THREAD_ID_ASSIGNED
    }

    interface EventCondition {
        boolean isMet(@NonNull List<RecordedChatEvent> eventsSinceMark);
    }

    interface ChainedStep {
        void run(@NonNull Runnable next);
    }

    interface ProgressListener {
        void onLogLine(@NonNull String line);

        void onScenarioFinished(@NonNull String scenarioId, @NonNull Status status, @NonNull String reason);
    }

    static final class RecordedChatEvent {
        final ChatEventKind kind;
        @Nullable final AiAssistantChatState state;
        @Nullable final String messageType;
        @Nullable final String messageId;
        @NonNull final String elementTypes;
        @Nullable final AiAssistantChatErrorType errorType;
        final boolean hasEndedTurn;
        @NonNull final List<String> turnMessageTypes;
        @Nullable final Integer turnSeqNo;

        private RecordedChatEvent(@NonNull ChatEventKind kind, @Nullable AiAssistantChatState state, @Nullable String messageType,
                                  @Nullable String messageId, @NonNull String elementTypes, @Nullable AiAssistantChatErrorType errorType,
                                  boolean hasEndedTurn, @NonNull List<String> turnMessageTypes, @Nullable Integer turnSeqNo) {
            this.kind = kind;
            this.state = state;
            this.messageType = messageType;
            this.messageId = messageId;
            this.elementTypes = elementTypes;
            this.errorType = errorType;
            this.hasEndedTurn = hasEndedTurn;
            this.turnMessageTypes = turnMessageTypes;
            this.turnSeqNo = turnSeqNo;
        }

        boolean isStateChangeTo(@NonNull AiAssistantChatState expectedState) {
            return kind == ChatEventKind.STATE_CHANGED && state == expectedState;
        }

        boolean isErrorOfType(@NonNull AiAssistantChatErrorType expectedErrorType) {
            return kind == ChatEventKind.ERROR && errorType == expectedErrorType;
        }

        boolean isTurnTerminal() {
            return kind == ChatEventKind.TURN_COMPLETED || (kind == ChatEventKind.ERROR && hasEndedTurn);
        }

        boolean isFirstContentOfTurn() {
            return kind == ChatEventKind.MESSAGE_RECEIVED || kind == ChatEventKind.PARTIAL_MESSAGE_RECEIVED;
        }

        @NonNull
        String describeShort() {
            switch (kind) {
                case STATE_CHANGED:
                    return "STATE(" + state + ")";
                case MESSAGE_RECEIVED:
                    return isHumanMessageType() ? "MESSAGE(HUMAN " + messageId + ")" : "MESSAGE(" + messageType + ")";
                case PARTIAL_MESSAGE_RECEIVED:
                    return "PARTIAL";
                case PARTIAL_MESSAGE_RETRACTED:
                    return "RETRACT";
                case TURN_COMPLETED:
                    return "COMPLETED" + turnMessageTypes;
                case ERROR:
                    return "ERROR(" + errorType + ", ended=" + hasEndedTurn + ")";
                default:
                    return "THREAD_ID";
            }
        }

        private boolean isHumanMessageType() {
            return AiAssistantMessageType.HUMAN.getApiName().equals(messageType);
        }
    }

    private final String scenarioId;
    private final ProgressListener progressListener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final long startMillis = SystemClock.elapsedRealtime();
    private final List<RecordedChatEvent> recordedEvents = new ArrayList<>();
    private final Set<AiAssistantChat> listenedChats = new LinkedHashSet<>();
    private final List<IDataApiCall<?>> pendingDataCalls = new ArrayList<>();
    private final List<IApiCall<?>> pendingActionCalls = new ArrayList<>();
    private final List<AiAssistantMessage> receivedMessages = new ArrayList<>();
    private final List<AiAssistantMessage> receivedPartialMessages = new ArrayList<>();
    private final AiAssistantChatListener recordingChatListener = createRecordingChatListener();
    private boolean isFinished;
    @Nullable private EventCondition pendingCondition;
    @Nullable private Runnable pendingConditionOnMet;
    private int pendingConditionMark;
    @Nullable private Runnable pendingTimeout;

    AiAssistantVerificationRun(@NonNull String scenarioId, @NonNull ProgressListener progressListener) {
        this.scenarioId = scenarioId;
        this.progressListener = progressListener;
    }

    boolean isFinished() {
        return isFinished;
    }

    void listenTo(@NonNull AiAssistantChat chat) {
        listenedChats.add(chat);
        chat.setListener(recordingChatListener);
    }

    int markEvents() {
        return recordedEvents.size();
    }

    @NonNull
    List<RecordedChatEvent> eventsSince(int mark) {
        return Collections.unmodifiableList(new ArrayList<>(recordedEvents.subList(mark, recordedEvents.size())));
    }

    int getPartialMessageCount() {
        return receivedPartialMessages.size();
    }

    int getReceivedMessageCount() {
        return receivedMessages.size();
    }

    @NonNull
    List<AiAssistantMessage> partialMessagesSince(int partialMessageMark) {
        return Collections.unmodifiableList(new ArrayList<>(
                receivedPartialMessages.subList(partialMessageMark, receivedPartialMessages.size())));
    }

    @NonNull
    List<AiAssistantMessage> receivedMessagesSince(int receivedMessageMark) {
        return Collections.unmodifiableList(new ArrayList<>(receivedMessages.subList(receivedMessageMark, receivedMessages.size())));
    }

    void awaitEvents(@NonNull String expectation, int mark, long timeoutMillis, @NonNull EventCondition condition,
                     @NonNull Runnable onMet) {
        if (isFinished) {
            return;
        }
        pendingCondition = condition;
        pendingConditionOnMet = onMet;
        pendingConditionMark = mark;
        scheduleTimeout(() -> fail("timeout: waited " + timeoutMillis + " ms for " + expectation + ", actual: "
                + describeSequence(eventsSince(mark))), timeoutMillis);
        mainHandler.post(this::evaluatePendingCondition);
    }

    void awaitQuietPeriod(@NonNull Runnable then) {
        if (isFinished) {
            return;
        }
        mainHandler.postDelayed(() -> runSafely(then), NOTHING_AFTER_QUIET_PERIOD_MILLIS);
    }

    <T> void awaitData(@NonNull String callName, @NonNull IDataApiCall<T> call, @NonNull DataActionListener<T> onSuccess,
                       @NonNull DataActionListener<ApiError> onFailure) {
        if (isFinished) {
            return;
        }
        log(callName + " -> sending");
        pendingDataCalls.add(call);
        scheduleCallTimeout(callName);
        call.execute(
                data -> deliverIfRunning(() -> onSuccess.onDataAction(data)),
                apiError -> deliverIfRunning(() -> onFailure.onDataAction(apiError)));
    }

    void awaitAction(@NonNull String callName, @NonNull IApiCall<?> call, @NonNull Runnable onSuccess) {
        awaitAction(callName, call, onSuccess,
                apiError -> fail(callName + " expected success, actual " + describeApiError(apiError)));
    }

    void awaitAction(@NonNull String callName, @NonNull IApiCall<?> call, @NonNull Runnable onSuccess,
                     @NonNull DataActionListener<ApiError> onFailure) {
        if (isFinished) {
            return;
        }
        log(callName + " -> sending");
        pendingActionCalls.add(call);
        scheduleCallTimeout(callName);
        call.execute(
                () -> deliverIfRunning(onSuccess),
                apiError -> deliverIfRunning(() -> onFailure.onDataAction(apiError)));
    }

    void runSteps(@NonNull List<ChainedStep> steps, @NonNull Runnable onAllDone) {
        runStepAt(steps, 0, onAllDone);
    }

    void runSafely(@NonNull Runnable step) {
        if (isFinished) {
            return;
        }
        try {
            step.run();
        } catch (RuntimeException exception) {
            fail("exception " + exception.getClass().getSimpleName() + ": " + truncateForLog(exception.getMessage()));
        }
    }

    boolean failIfUnmet(@Nullable String unmetExpectation) {
        if (unmetExpectation == null) {
            return false;
        }
        fail(unmetExpectation);
        return true;
    }

    void log(@NonNull String event) {
        String line = "+" + (SystemClock.elapsedRealtime() - startMillis) + " " + scenarioId + " " + event;
        Log.i(LOG_TAG, line);
        progressListener.onLogLine(line);
    }

    void warn(@NonNull String warning) {
        log("WARN " + warning);
    }

    void pass(@NonNull String reason) {
        finish(Status.PASS, reason);
    }

    void fail(@NonNull String reason) {
        finish(Status.FAIL, reason);
    }

    void skip(@NonNull String reason) {
        finish(Status.SKIP, reason);
    }

    void abort() {
        finish(Status.FAIL, "aborted: screen closed");
    }

    @NonNull
    static String describeSequence(@NonNull List<RecordedChatEvent> events) {
        if (events.isEmpty()) {
            return "[no callbacks]";
        }
        StringBuilder sequence = new StringBuilder("[");
        int index = 0;
        while (index < events.size()) {
            int runLength = countPartialRun(events, index);
            appendSequenceItem(sequence, runLength > 0 ? "PARTIAL x" + runLength : events.get(index).describeShort());
            index += Math.max(runLength, 1);
        }
        return sequence.append("]").toString();
    }

    @NonNull
    static String describeApiError(@NonNull ApiError apiError) {
        return "ApiError(" + apiError.getReason() + ", http " + apiError.getHttpCode() + ", " + truncateForLog(apiError.getMessage()) + ")";
    }

    static boolean isApiErrorOfChatErrorType(@NonNull ApiError apiError, @NonNull AiAssistantChatErrorType errorType) {
        return hasApiErrorText(apiError, errorType.name());
    }

    static boolean hasApiErrorText(@NonNull ApiError apiError, @NonNull String fragment) {
        Throwable cause = apiError.getThrowable();
        String causeMessage = cause == null ? null : cause.getMessage();
        return containsText(apiError.getMessage(), fragment) || containsText(causeMessage, fragment);
    }

    @NonNull
    static String truncateForLog(@Nullable String text) {
        if (text == null) {
            return "null";
        }
        return text.length() <= MAX_LOGGED_TEXT_LENGTH ? text : text.substring(0, MAX_LOGGED_TEXT_LENGTH) + "...";
    }

    private static boolean containsText(@Nullable String text, @NonNull String fragment) {
        return text != null && text.contains(fragment);
    }

    private static int countPartialRun(@NonNull List<RecordedChatEvent> events, int fromIndex) {
        int runLength = 0;
        while (fromIndex + runLength < events.size()
                && events.get(fromIndex + runLength).kind == ChatEventKind.PARTIAL_MESSAGE_RECEIVED) {
            runLength++;
        }
        return runLength;
    }

    private static void appendSequenceItem(@NonNull StringBuilder sequence, @NonNull String item) {
        if (sequence.length() > 1) {
            sequence.append(", ");
        }
        sequence.append(item);
    }

    private void runStepAt(@NonNull List<ChainedStep> steps, int stepIndex, @NonNull Runnable onAllDone) {
        if (stepIndex >= steps.size()) {
            runSafely(onAllDone);
            return;
        }
        runSafely(() -> steps.get(stepIndex).run(() -> runStepAt(steps, stepIndex + 1, onAllDone)));
    }

    private void deliverIfRunning(@NonNull Runnable delivery) {
        if (isFinished) {
            return;
        }
        cancelPendingTimeout();
        runSafely(delivery);
    }

    private void scheduleCallTimeout(@NonNull String callName) {
        scheduleTimeout(() -> fail("timeout: " + callName + " delivered nothing within " + NON_TURN_TIMEOUT_MILLIS + " ms"),
                NON_TURN_TIMEOUT_MILLIS);
    }

    private void scheduleTimeout(@NonNull Runnable onTimeout, long timeoutMillis) {
        cancelPendingTimeout();
        pendingTimeout = onTimeout;
        mainHandler.postDelayed(pendingTimeout, timeoutMillis);
    }

    private void cancelPendingTimeout() {
        if (pendingTimeout != null) {
            mainHandler.removeCallbacks(pendingTimeout);
            pendingTimeout = null;
        }
    }

    private void evaluatePendingCondition() {
        if (isFinished || pendingCondition == null || !pendingCondition.isMet(eventsSince(pendingConditionMark))) {
            return;
        }
        Runnable onMet = pendingConditionOnMet;
        pendingCondition = null;
        pendingConditionOnMet = null;
        cancelPendingTimeout();
        if (onMet != null) {
            runSafely(onMet);
        }
    }

    private void record(@NonNull RecordedChatEvent event, @NonNull String loggedDescription) {
        if (isFinished) {
            return;
        }
        recordedEvents.add(event);
        log(loggedDescription);
        mainHandler.post(this::evaluatePendingCondition);
    }

    private void finish(@NonNull Status status, @NonNull String reason) {
        if (isFinished) {
            return;
        }
        isFinished = true;
        cancelPendingTimeout();
        mainHandler.removeCallbacksAndMessages(null);
        cancelPendingCalls();
        restoreBaseline();
        String finalLine = scenarioId + " " + status + " " + reason;
        Log.i(LOG_TAG, finalLine);
        progressListener.onLogLine(finalLine);
        progressListener.onScenarioFinished(scenarioId, status, reason);
    }

    private void cancelPendingCalls() {
        for (IDataApiCall<?> dataCall : pendingDataCalls) {
            dataCall.cancel();
        }
        for (IApiCall<?> actionCall : pendingActionCalls) {
            actionCall.cancel();
        }
        pendingDataCalls.clear();
        pendingActionCalls.clear();
    }

    private void restoreBaseline() {
        for (AiAssistantChat chat : listenedChats) {
            chat.setListener(null);
            chat.cancelTurn();
        }
        listenedChats.clear();
        Synerise.settings.sdk.setDoNotTrack(false);
    }

    @NonNull
    private AiAssistantChatListener createRecordingChatListener() {
        return new AiAssistantChatListener() {
            @Override
            public void onMessageReceive(@NonNull AiAssistantMessage message) {
                recordMessage(ChatEventKind.MESSAGE_RECEIVED, message);
            }

            @Override
            public void onPartialMessageReceive(@NonNull AiAssistantMessage partialMessage) {
                recordMessage(ChatEventKind.PARTIAL_MESSAGE_RECEIVED, partialMessage);
            }

            @Override
            public void onPartialMessagesRetract(@NonNull List<String> messageIds) {
                recordRetractedPartialMessages(messageIds);
            }

            @Override
            public void onTurnComplete(@NonNull AiAssistantTurn turn) {
                recordTurnCompleted(turn);
            }

            @Override
            public void onError(@NonNull AiAssistantChatError error) {
                record(createEvent(ChatEventKind.ERROR, null, null, null, "", error.getType(), error.hasEndedTurn(),
                        Collections.<String>emptyList(), null),
                        "onError(" + error.getType() + ", hasEndedTurn=" + error.hasEndedTurn() + ")");
            }

            @Override
            public void onStateChange(@NonNull AiAssistantChatState state) {
                record(createEvent(ChatEventKind.STATE_CHANGED, state, null, null, "", null, false,
                        Collections.<String>emptyList(), null), "onStateChange(" + state + ")");
            }

            @Override
            public void onThreadIdAssign(@NonNull String threadId) {
                record(createEvent(ChatEventKind.THREAD_ID_ASSIGNED, null, null, null, "", null, false,
                        Collections.<String>emptyList(), null), "onThreadIdAssign");
            }
        };
    }

    private void recordMessage(@NonNull ChatEventKind kind, @NonNull AiAssistantMessage message) {
        if (isFinished) {
            return;
        }
        boolean isPartialPreview = kind == ChatEventKind.PARTIAL_MESSAGE_RECEIVED;
        (isPartialPreview ? receivedPartialMessages : receivedMessages).add(message);
        String elementTypes = describeElementTypes(message.getElements());
        RecordedChatEvent event = createEvent(kind, null, message.getType().getApiName(), message.getMessageId(), elementTypes, null, false,
                Collections.<String>emptyList(), null);
        String loggedDescription = isPartialPreview
                ? "onPartialMessageReceive #" + receivedPartialMessages.size() + " isPartial=" + message.isPartial()
                : String.format(Locale.US, "onMessageReceive(%s, elements=%s, messageId=%s, isPartial=%s)", message.getType(),
                        elementTypes, message.getMessageId() == null ? "absent" : "present", message.isPartial());
        record(event, loggedDescription);
    }

    private void recordRetractedPartialMessages(@NonNull List<String> messageIds) {
        for (int position = 0; position < messageIds.size(); position++) {
            RecordedChatEvent event = createEvent(ChatEventKind.PARTIAL_MESSAGE_RETRACTED, null, null, messageIds.get(position), "", null,
                    false, Collections.<String>emptyList(), null);
            record(event, "onPartialMessagesRetract preview " + (position + 1) + " of " + messageIds.size());
        }
    }

    private void recordTurnCompleted(@NonNull AiAssistantTurn turn) {
        List<String> turnMessageTypes = new ArrayList<>();
        for (AiAssistantMessage message : turn.getMessages()) {
            turnMessageTypes.add(message.getType().getApiName());
        }
        RecordedChatEvent event = createEvent(ChatEventKind.TURN_COMPLETED, null, null, null, "", null, true,
                Collections.unmodifiableList(turnMessageTypes), turn.getSeqNo());
        record(event, "onTurnComplete(messages=" + turnMessageTypes.size() + " " + turnMessageTypes + ", seqNo=" + turn.getSeqNo() + ")");
    }

    @NonNull
    private static String describeElementTypes(@Nullable List<AiAssistantElement> elements) {
        if (elements == null) {
            return "[]";
        }
        List<String> elementTypes = new ArrayList<>();
        for (AiAssistantElement element : elements) {
            elementTypes.add(element.getTypeName());
        }
        return elementTypes.toString();
    }

    @NonNull
    private static RecordedChatEvent createEvent(@NonNull ChatEventKind kind, @Nullable AiAssistantChatState state,
                                                 @Nullable String messageType, @Nullable String messageId,
                                                 @NonNull String elementTypes, @Nullable AiAssistantChatErrorType errorType,
                                                 boolean hasEndedTurn, @NonNull List<String> turnMessageTypes,
                                                 @Nullable Integer turnSeqNo) {
        return new RecordedChatEvent(kind, state, messageType, messageId, elementTypes, errorType, hasEndedTurn,
                turnMessageTypes, turnSeqNo);
    }
}
