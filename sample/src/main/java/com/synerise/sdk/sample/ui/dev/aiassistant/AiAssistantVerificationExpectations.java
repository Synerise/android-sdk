package com.synerise.sdk.sample.ui.dev.aiassistant;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.synerise.sdk.ai.assistant.chat.AiAssistantChatState;
import com.synerise.sdk.ai.assistant.chat.error.AiAssistantChatErrorType;
import com.synerise.sdk.ai.assistant.model.AiAssistantMessage;
import com.synerise.sdk.ai.assistant.model.AiAssistantMessageType;
import com.synerise.sdk.ai.assistant.model.element.AiAssistantBubbleTextElement;
import com.synerise.sdk.ai.assistant.model.element.AiAssistantButtonElement;
import com.synerise.sdk.ai.assistant.model.element.AiAssistantCarouselElement;
import com.synerise.sdk.ai.assistant.model.element.AiAssistantElement;
import com.synerise.sdk.ai.assistant.model.element.AiAssistantTextElement;
import com.synerise.sdk.ai.assistant.model.product.AiAssistantProduct;
import com.synerise.sdk.ai.assistant.model.product.AiAssistantProductLink;
import com.synerise.sdk.sample.ui.dev.aiassistant.AiAssistantVerificationRun.ChatEventKind;
import com.synerise.sdk.sample.ui.dev.aiassistant.AiAssistantVerificationRun.RecordedChatEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class AiAssistantVerificationExpectations {

    private static final List<String> HUMAN_AND_AI_MESSAGE_TYPES =
            Arrays.asList(AiAssistantMessageType.HUMAN.getApiName(), AiAssistantMessageType.AI.getApiName());
    private static final int NOT_FOUND = -1;
    private static final String LOCAL_HUMAN_MESSAGE_ID_PREFIX = "local-";
    private static final int LOCAL_HUMAN_MESSAGE_INDEX = 1;
    private static final int HUMAN_MESSAGES_PER_TURN_WITH_TEXT = 1;

    private AiAssistantVerificationExpectations() {
    }

    static boolean hasTurnEnded(@NonNull List<RecordedChatEvent> events) {
        int terminalIndex = indexOfTurnTerminal(events);
        return terminalIndex != NOT_FOUND && indexOfKindAfter(events, ChatEventKind.STATE_CHANGED, terminalIndex) != NOT_FOUND;
    }

    static boolean hasServerContentOfTurn(@NonNull List<RecordedChatEvent> events) {
        for (int index = 0; index < events.size(); index++) {
            if (events.get(index).isFirstContentOfTurn() && !isLocalHumanMessage(events.get(index))) {
                return true;
            }
        }
        return false;
    }

    static boolean containsState(@NonNull List<RecordedChatEvent> events, @NonNull AiAssistantChatState state) {
        for (RecordedChatEvent event : events) {
            if (event.isStateChangeTo(state)) {
                return true;
            }
        }
        return false;
    }

    static boolean containsError(@NonNull List<RecordedChatEvent> events, @NonNull AiAssistantChatErrorType errorType) {
        return indexOfError(events, errorType) != NOT_FOUND;
    }

    static int countKind(@NonNull List<RecordedChatEvent> events, @NonNull ChatEventKind kind) {
        int count = 0;
        for (RecordedChatEvent event : events) {
            if (event.kind == kind) {
                count++;
            }
        }
        return count;
    }

    @Nullable
    static String verifyCompletedWelcomeTurn(@NonNull List<RecordedChatEvent> events) {
        String actualSequence = AiAssistantVerificationRun.describeSequence(events);
        if (events.isEmpty() || !events.get(0).isStateChangeTo(AiAssistantChatState.RESPONDING)) {
            return unmet("first callback onStateChange(RESPONDING)", actualSequence);
        }
        if (indexOfKindAfter(events, ChatEventKind.THREAD_ID_ASSIGNED, NOT_FOUND) == NOT_FOUND) {
            return unmet("onThreadIdAssign in the welcome turn", actualSequence);
        }
        if (indexOfMessageOfType(events, AiAssistantMessageType.HUMAN.getApiName()) != NOT_FOUND) {
            return unmet("no HUMAN message in a welcome turn without text", actualSequence);
        }
        return verifyTurnCompletedThenReady(events, actualSequence);
    }

    @Nullable
    static String verifyCompletedMessageTurn(@NonNull List<RecordedChatEvent> events) {
        String actualSequence = AiAssistantVerificationRun.describeSequence(events);
        if (events.isEmpty() || !events.get(0).isStateChangeTo(AiAssistantChatState.RESPONDING)) {
            return unmet("first callback onStateChange(RESPONDING)", actualSequence);
        }
        String humanMessagesProblem = verifyOneLocalHumanMessageRightAfterResponding(events, actualSequence);
        if (humanMessagesProblem != null) {
            return humanMessagesProblem;
        }
        if (indexOfMessageOfType(events, AiAssistantMessageType.AI.getApiName()) == NOT_FOUND) {
            return unmet("at least one AI onMessageReceive", actualSequence);
        }
        String completionProblem = verifyTurnCompletedThenReady(events, actualSequence);
        if (completionProblem != null) {
            return completionProblem;
        }
        RecordedChatEvent completedTurn = events.get(events.size() - 2);
        if (!HUMAN_AND_AI_MESSAGE_TYPES.equals(completedTurn.turnMessageTypes)) {
            return unmet("onTurnComplete with 2 messages " + HUMAN_AND_AI_MESSAGE_TYPES, "messages " + completedTurn.turnMessageTypes);
        }
        return verifyPartialMessagesResolved(events);
    }

    @Nullable
    static String verifyPartialMessagesResolved(@NonNull List<RecordedChatEvent> events) {
        for (int index = 0; index < events.size(); index++) {
            RecordedChatEvent event = events.get(index);
            if (event.kind != ChatEventKind.PARTIAL_MESSAGE_RECEIVED) {
                continue;
            }
            if (event.messageId == null) {
                return unmet("every partial message has a messageId", "partial #" + index + " without messageId");
            }
            if (!isPartialMessageResolvedAfter(events, event.messageId, index)) {
                return unmet("every partial messageId matches a later final message or a retract",
                        "unmatched partial at callback #" + index);
            }
        }
        return null;
    }

    @Nullable
    static String verifyTurnStillRunning(@NonNull List<RecordedChatEvent> events) {
        return indexOfTurnTerminal(events) == NOT_FOUND
                ? null
                : unmet("turn still running when interrupted", AiAssistantVerificationRun.describeSequence(events));
    }

    @Nullable
    static String verifyInterruptedTurnEnd(@NonNull List<RecordedChatEvent> events, @NonNull AiAssistantChatErrorType errorType,
                                           @NonNull AiAssistantChatState finalState) {
        String expected = "[RETRACT*, ERROR(" + errorType + ", ended=true), STATE(" + finalState + ")] and nothing after";
        String actualSequence = AiAssistantVerificationRun.describeSequence(events);
        int retractCount = 0;
        while (retractCount < events.size() && events.get(retractCount).kind == ChatEventKind.PARTIAL_MESSAGE_RETRACTED) {
            retractCount++;
        }
        if (events.size() != retractCount + 2) {
            return unmet(expected, actualSequence);
        }
        RecordedChatEvent errorEvent = events.get(retractCount);
        boolean isExpectedError = errorEvent.isErrorOfType(errorType) && errorEvent.hasEndedTurn;
        boolean isExpectedState = events.get(retractCount + 1).isStateChangeTo(finalState);
        return isExpectedError && isExpectedState ? null : unmet(expected, actualSequence);
    }

    @Nullable
    static String verifyInvalidatedWhileIdle(@NonNull List<RecordedChatEvent> events) {
        String actualSequence = AiAssistantVerificationRun.describeSequence(events);
        boolean isExpectedSequence = events.size() == 2
                && events.get(0).isErrorOfType(AiAssistantChatErrorType.CHAT_INVALIDATED)
                && !events.get(0).hasEndedTurn
                && events.get(1).isStateChangeTo(AiAssistantChatState.INVALIDATED);
        return isExpectedSequence
                ? null
                : unmet("[ERROR(CHAT_INVALIDATED, ended=false), STATE(INVALIDATED)]", actualSequence);
    }

    @Nullable
    static String verifyRejectedWithoutStateChange(@NonNull List<RecordedChatEvent> events,
                                                   @NonNull AiAssistantChatErrorType errorType,
                                                   @Nullable AiAssistantChatState stateAllowedFromRunningTurn) {
        String actualSequence = AiAssistantVerificationRun.describeSequence(events);
        int errorIndex = indexOfError(events, errorType);
        if (errorIndex == NOT_FOUND || events.get(errorIndex).hasEndedTurn) {
            return unmet("onError(" + errorType + ", hasEndedTurn=false)", actualSequence);
        }
        for (RecordedChatEvent event : events) {
            boolean isStateChange = event.kind == ChatEventKind.STATE_CHANGED;
            if (isStateChange && event.state != stateAllowedFromRunningTurn) {
                return unmet("no state change caused by the rejected request", actualSequence);
            }
        }
        return null;
    }

    @Nullable
    static String verifyTurnCompleted(@NonNull List<RecordedChatEvent> events) {
        return indexOfKindAfter(events, ChatEventKind.TURN_COMPLETED, NOT_FOUND) != NOT_FOUND
                ? null
                : unmet("the running turn completes", AiAssistantVerificationRun.describeSequence(events));
    }

    @Nullable
    static String verifyHumanMessageWithText(@NonNull List<AiAssistantMessage> messages, @NonNull String expectedText) {
        for (AiAssistantMessage message : messages) {
            if (message.isHumanMessage() && expectedText.equals(humanTextOf(message))) {
                return null;
            }
        }
        return unmet("a HUMAN message with text \"" + expectedText + "\"", describeHumanTexts(messages));
    }

    @Nullable
    static String verifyPartialPreviewsSettled(@NonNull List<AiAssistantMessage> partialMessages,
                                               @NonNull List<AiAssistantMessage> finalMessages) {
        for (AiAssistantMessage partialMessage : partialMessages) {
            if (!isPartialWithPartialElements(partialMessage)) {
                return unmet("every preview isPartial()==true with partial elements",
                        "a preview with isPartial()==false (messageId " + partialMessage.getMessageId() + ")");
            }
        }
        for (AiAssistantMessage finalMessage : finalMessages) {
            if (finalMessage.isPartial()) {
                return unmet("every onMessageReceive isPartial()==false", "a final message with isPartial()==true");
            }
        }
        return hasFinalMessageSettlingPreview(partialMessages, finalMessages)
                ? null
                : unmet("a final onMessageReceive with the messageId of a preview", "no preview settled by a final message");
    }

    @Nullable
    static AiAssistantButtonElement findFirstButton(@NonNull List<AiAssistantMessage> messages) {
        for (AiAssistantMessage message : messages) {
            for (AiAssistantElement element : message.getElements()) {
                if (element instanceof AiAssistantButtonElement) {
                    return (AiAssistantButtonElement) element;
                }
            }
        }
        return null;
    }

    @Nullable
    static AiAssistantProduct findFirstCarouselProduct(@NonNull List<AiAssistantMessage> messages) {
        for (AiAssistantMessage message : messages) {
            for (AiAssistantElement element : message.getElements()) {
                boolean isCarouselWithProducts = element instanceof AiAssistantCarouselElement
                        && !((AiAssistantCarouselElement) element).getProducts().isEmpty();
                if (isCarouselWithProducts) {
                    return ((AiAssistantCarouselElement) element).getProducts().get(0);
                }
            }
        }
        return null;
    }

    @Nullable
    static AiAssistantProductLink findFirstBubbleTextProductLink(@NonNull List<AiAssistantMessage> messages) {
        for (AiAssistantMessage message : messages) {
            for (AiAssistantElement element : message.getElements()) {
                boolean isBubbleTextWithLinks = element instanceof AiAssistantBubbleTextElement
                        && !((AiAssistantBubbleTextElement) element).getProductLinks().isEmpty();
                if (isBubbleTextWithLinks) {
                    return ((AiAssistantBubbleTextElement) element).getProductLinks().get(0);
                }
            }
        }
        return null;
    }

    @Nullable
    private static String verifyOneLocalHumanMessageRightAfterResponding(@NonNull List<RecordedChatEvent> events,
                                                                        @NonNull String actualSequence) {
        boolean isLocalHumanMessageRightAfterResponding = events.size() > LOCAL_HUMAN_MESSAGE_INDEX
                && isLocalHumanMessage(events.get(LOCAL_HUMAN_MESSAGE_INDEX));
        if (!isLocalHumanMessageRightAfterResponding) {
            return unmet("onMessageReceive(HUMAN) with a messageId starting \"" + LOCAL_HUMAN_MESSAGE_ID_PREFIX
                    + "\" right after onStateChange(RESPONDING)", actualSequence);
        }
        return countHumanMessages(events) == HUMAN_MESSAGES_PER_TURN_WITH_TEXT
                ? null
                : unmet("exactly one HUMAN onMessageReceive in the turn, the server's copy not delivered", actualSequence);
    }

    private static int countHumanMessages(@NonNull List<RecordedChatEvent> events) {
        int humanMessageCount = 0;
        for (RecordedChatEvent event : events) {
            if (isHumanMessage(event)) {
                humanMessageCount++;
            }
        }
        return humanMessageCount;
    }

    private static boolean isLocalHumanMessage(@NonNull RecordedChatEvent event) {
        return isHumanMessage(event) && event.messageId != null && event.messageId.startsWith(LOCAL_HUMAN_MESSAGE_ID_PREFIX);
    }

    private static boolean isHumanMessage(@NonNull RecordedChatEvent event) {
        return event.kind == ChatEventKind.MESSAGE_RECEIVED && AiAssistantMessageType.HUMAN.getApiName().equals(event.messageType);
    }

    private static boolean isPartialWithPartialElements(@NonNull AiAssistantMessage partialMessage) {
        if (!partialMessage.isPartial()) {
            return false;
        }
        for (AiAssistantElement element : partialMessage.getElements()) {
            if (!element.isPartial()) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasFinalMessageSettlingPreview(@NonNull List<AiAssistantMessage> partialMessages,
                                                          @NonNull List<AiAssistantMessage> finalMessages) {
        Set<String> previewMessageIds = new HashSet<>();
        for (AiAssistantMessage partialMessage : partialMessages) {
            previewMessageIds.add(partialMessage.getMessageId());
        }
        for (AiAssistantMessage finalMessage : finalMessages) {
            if (finalMessage.getMessageId() != null && previewMessageIds.contains(finalMessage.getMessageId())) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static String humanTextOf(@NonNull AiAssistantMessage humanMessage) {
        if (humanMessage.getHumanText() != null) {
            return humanMessage.getHumanText();
        }
        for (AiAssistantElement element : humanMessage.getElements()) {
            if (element instanceof AiAssistantTextElement) {
                return ((AiAssistantTextElement) element).getText();
            }
            if (element instanceof AiAssistantBubbleTextElement) {
                return ((AiAssistantBubbleTextElement) element).getText();
            }
        }
        return null;
    }

    @NonNull
    private static String describeHumanTexts(@NonNull List<AiAssistantMessage> messages) {
        List<String> humanTexts = new ArrayList<>();
        for (AiAssistantMessage message : messages) {
            if (message.isHumanMessage()) {
                humanTexts.add(String.valueOf(humanTextOf(message)));
            }
        }
        return "HUMAN texts " + humanTexts;
    }

    @Nullable
    private static String verifyTurnCompletedThenReady(@NonNull List<RecordedChatEvent> events, @NonNull String actualSequence) {
        int lastIndex = events.size() - 1;
        boolean isCompletedThenReady = events.size() >= 2
                && events.get(lastIndex).isStateChangeTo(AiAssistantChatState.READY)
                && events.get(lastIndex - 1).kind == ChatEventKind.TURN_COMPLETED
                && countKind(events, ChatEventKind.TURN_COMPLETED) == 1
                && countKind(events, ChatEventKind.ERROR) == 0;
        return isCompletedThenReady ? null : unmet("onTurnComplete then onStateChange(READY) as the last callbacks", actualSequence);
    }

    private static boolean isPartialMessageResolvedAfter(@NonNull List<RecordedChatEvent> events, @NonNull String messageId,
                                                         int partialIndex) {
        Set<ChatEventKind> resolvingKinds = new HashSet<>(Arrays.asList(ChatEventKind.MESSAGE_RECEIVED,
                ChatEventKind.PARTIAL_MESSAGE_RETRACTED));
        for (int index = partialIndex + 1; index < events.size(); index++) {
            RecordedChatEvent event = events.get(index);
            if (resolvingKinds.contains(event.kind) && messageId.equals(event.messageId)) {
                return true;
            }
        }
        return false;
    }

    private static int indexOfTurnTerminal(@NonNull List<RecordedChatEvent> events) {
        for (int index = 0; index < events.size(); index++) {
            if (events.get(index).isTurnTerminal()) {
                return index;
            }
        }
        return NOT_FOUND;
    }

    private static int indexOfKindAfter(@NonNull List<RecordedChatEvent> events, @NonNull ChatEventKind kind, int afterIndex) {
        for (int index = afterIndex + 1; index < events.size(); index++) {
            if (events.get(index).kind == kind) {
                return index;
            }
        }
        return NOT_FOUND;
    }

    private static int indexOfMessageOfType(@NonNull List<RecordedChatEvent> events, @NonNull String messageType) {
        for (int index = 0; index < events.size(); index++) {
            RecordedChatEvent event = events.get(index);
            if (event.kind == ChatEventKind.MESSAGE_RECEIVED && messageType.equals(event.messageType)) {
                return index;
            }
        }
        return NOT_FOUND;
    }

    private static int indexOfError(@NonNull List<RecordedChatEvent> events, @NonNull AiAssistantChatErrorType errorType) {
        for (int index = 0; index < events.size(); index++) {
            if (events.get(index).isErrorOfType(errorType)) {
                return index;
            }
        }
        return NOT_FOUND;
    }

    @NonNull
    private static String unmet(@NonNull String expected, @NonNull String actual) {
        return "expected " + expected + ", actual " + actual;
    }
}
