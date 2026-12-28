package com.synerise.sdk.sample.ui.dev.aiassistant;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.synerise.sdk.ai.assistant.AiAssistant;
import com.synerise.sdk.ai.assistant.chat.AiAssistantChat;
import com.synerise.sdk.ai.assistant.chat.AiAssistantChatOptions;
import com.synerise.sdk.ai.assistant.chat.AiAssistantChatState;
import com.synerise.sdk.ai.assistant.chat.error.AiAssistantChatErrorType;
import com.synerise.sdk.ai.assistant.model.AiAssistantMessage;
import com.synerise.sdk.ai.assistant.model.AiAssistantPublicSettings;
import com.synerise.sdk.ai.assistant.model.element.AiAssistantButtonElement;
import com.synerise.sdk.ai.assistant.model.product.AiAssistantProduct;
import com.synerise.sdk.ai.assistant.model.product.AiAssistantProductBuilder;
import com.synerise.sdk.ai.assistant.model.product.AiAssistantProductLink;
import com.synerise.sdk.client.Client;
import com.synerise.sdk.core.Synerise;
import com.synerise.sdk.core.net.IDataApiCall;
import com.synerise.sdk.core.types.enums.ClientSignOutMode;
import com.synerise.sdk.sample.ui.dev.aiassistant.AiAssistantVerificationRun.ChainedStep;
import com.synerise.sdk.sample.ui.dev.aiassistant.AiAssistantVerificationRun.ChatEventKind;
import com.synerise.sdk.sample.ui.dev.aiassistant.AiAssistantVerificationRun.RecordedChatEvent;
import com.synerise.sdk.sample.ui.dev.aiassistant.AiAssistantVerificationRun.Status;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

final class AiAssistantVerificationScenarios {

    enum Scenario {
        T1("Start + welcome + one message"),
        T2("Chat records + resume"),
        T3("Additional context + public settings"),
        T4("Cancel a running turn"),
        T5("Rejected requests"),
        T6("Welcome with text"),
        T7("Public settings from memory"),
        T8("Resume last chat by assistant"),
        T9("Product click reports"),
        T10("Partial previews"),
        T11("Rejected second message + cancel ends turn"),
        D1("Do Not Track on with an idle chat"),
        D2("Do Not Track on during a running turn"),
        D3("Account A + Do Not Track + sign in A again"),
        C1("Account A -> B -> A"),
        C2("Sign out keeps the chat, new uuid invalidates it");

        final String title;

        Scenario(@NonNull String title) {
            this.title = title;
        }
    }

    interface ScenarioStatusListener {
        void onScenarioStatusChanged(@NonNull Scenario scenario, @NonNull Status status);

        void onLogLine(@NonNull String line);
    }

    interface TestAccountCredentialsProvider {
        @Nullable
        TestAccountCredentials getAccountA();

        @Nullable
        TestAccountCredentials getAccountB();
    }

    interface TestAssistantIdsProvider {
        @Nullable
        String getAssistantIdA();

        @Nullable
        String getAssistantIdB();
    }

    static final class TestAccountCredentials {
        final String login;
        final String password;

        TestAccountCredentials(@NonNull String login, @NonNull String password) {
            this.login = login;
            this.password = password;
        }
    }

    static final List<Scenario> RUN_ALL_ORDER = Collections.unmodifiableList(Arrays.asList(
            Scenario.T1, Scenario.T2, Scenario.T3, Scenario.T4, Scenario.T5,
            Scenario.T6, Scenario.T7, Scenario.T8, Scenario.T9, Scenario.T10, Scenario.T11,
            Scenario.C2, Scenario.D2, Scenario.D1, Scenario.D3, Scenario.C1));

    private static final long BETWEEN_SCENARIOS_DELAY_MILLIS = 500L;
    private static final boolean SIGN_OUT_FROM_ALL_DEVICES = false;
    private static final String FIRST_MESSAGE_TEXT = "black running shoes";
    private static final String CONTEXT_MESSAGE_TEXT = "tell me more about this product";
    private static final String CANCELLED_MESSAGE_TEXT = "show me waterproof hiking boots";
    private static final String REJECTED_SECOND_MESSAGE_TEXT = "and in red";
    private static final String FOLLOW_UP_MESSAGE_TEXT = "show me cheaper ones";
    private static final String PAGE_CONTEXT_KEY = "page_context";
    private static final String PAGE_TYPE_KEY = "pageType";
    private static final String PAGE_TYPE_PRODUCT = "product";
    private static final String ITEM_ID_KEY = "itemId";
    private static final String VERIFICATION_ITEM_ID = "verification-item-1";
    private static final String VERIFICATION_SOURCE_KEY = "verification_source";
    private static final String VERIFICATION_SOURCE_VALUE = "additional_context_scenario";
    private static final String UNKNOWN_THREAD_ID_PREFIX = "unknown-";
    private static final String ACCOUNT_A_LABEL = "A";
    private static final String ACCOUNT_B_LABEL = "B";
    private static final String NO_THREAD_ID_YET_MESSAGE = "The chat has no thread id yet";
    private static final String FIRST_PUBLIC_SETTINGS_CALL = "getPublicSettings() first call";
    private static final String SECOND_PUBLIC_SETTINGS_CALL = "getPublicSettings() second call";

    private final ScenarioStatusListener statusListener;
    private final TestAccountCredentialsProvider credentialsProvider;
    private final TestAssistantIdsProvider assistantIdsProvider;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Deque<Scenario> queuedScenarios = new ArrayDeque<>();
    private final Map<Status, Integer> runAllStatusCounts = new EnumMap<>(Status.class);
    @Nullable private AiAssistantVerificationRun currentRun;
    @Nullable private AiAssistantChat verifiedChat;
    private boolean isRunAllActive;

    AiAssistantVerificationScenarios(@NonNull ScenarioStatusListener statusListener,
                                     @NonNull TestAccountCredentialsProvider credentialsProvider,
                                     @NonNull TestAssistantIdsProvider assistantIdsProvider) {
        this.statusListener = statusListener;
        this.credentialsProvider = credentialsProvider;
        this.assistantIdsProvider = assistantIdsProvider;
    }

    boolean isRunning() {
        return currentRun != null || !queuedScenarios.isEmpty();
    }

    void runAll() {
        if (isRunning()) {
            statusListener.onLogLine("busy: a scenario is still running");
            return;
        }
        isRunAllActive = true;
        runAllStatusCounts.clear();
        queuedScenarios.addAll(RUN_ALL_ORDER);
        startNextQueuedScenario();
    }

    void runSingle(@NonNull Scenario scenario) {
        if (isRunning()) {
            statusListener.onLogLine("busy: a scenario is still running");
            return;
        }
        isRunAllActive = false;
        startScenario(scenario);
    }

    void release() {
        isRunAllActive = false;
        queuedScenarios.clear();
        mainHandler.removeCallbacksAndMessages(null);
        if (currentRun != null) {
            currentRun.abort();
        }
    }

    private void startNextQueuedScenario() {
        Scenario nextScenario = queuedScenarios.poll();
        if (nextScenario == null) {
            finishRunAll();
            return;
        }
        startScenario(nextScenario);
    }

    private void finishRunAll() {
        isRunAllActive = false;
        String summary = "RUN ALL done: PASS " + countOf(Status.PASS) + ", FAIL " + countOf(Status.FAIL) + ", SKIP " + countOf(Status.SKIP);
        Log.i(AiAssistantVerificationRun.LOG_TAG, summary);
        statusListener.onLogLine(summary);
    }

    private int countOf(@NonNull Status status) {
        Integer count = runAllStatusCounts.get(status);
        return count == null ? 0 : count;
    }

    private void startScenario(@NonNull Scenario scenario) {
        statusListener.onScenarioStatusChanged(scenario, Status.RUNNING);
        Synerise.settings.sdk.setDoNotTrack(false);
        AiAssistantVerificationRun run = new AiAssistantVerificationRun(scenario.name(), createRunProgressListener(scenario));
        currentRun = run;
        run.log("start: " + scenario.title);
        run.runSafely(() -> dispatchScenario(scenario, run));
    }

    @NonNull
    private AiAssistantVerificationRun.ProgressListener createRunProgressListener(@NonNull Scenario scenario) {
        return new AiAssistantVerificationRun.ProgressListener() {
            @Override
            public void onLogLine(@NonNull String line) {
                statusListener.onLogLine(line);
            }

            @Override
            public void onScenarioFinished(@NonNull String scenarioId, @NonNull Status status, @NonNull String reason) {
                onScenarioRunFinished(scenario, status);
            }
        };
    }

    private void onScenarioRunFinished(@NonNull Scenario scenario, @NonNull Status status) {
        currentRun = null;
        runAllStatusCounts.put(status, countOf(status) + 1);
        statusListener.onScenarioStatusChanged(scenario, status);
        if (isRunAllActive) {
            mainHandler.postDelayed(this::startNextQueuedScenario, BETWEEN_SCENARIOS_DELAY_MILLIS);
        }
    }

    private void dispatchScenario(@NonNull Scenario scenario, @NonNull AiAssistantVerificationRun run) {
        switch (scenario) {
            case T1:
                runStartWelcomeAndMessage(run);
                break;
            case T2:
                runChatRecordsAndResume(run);
                break;
            case T3:
                runAdditionalContextAndPublicSettings(run);
                break;
            case T4:
                runCancelRunningTurn(run);
                break;
            case T5:
                runRejectedRequests(run);
                break;
            case T6:
            case T7:
            case T8:
            case T9:
            case T10:
            case T11:
                dispatchChatApiScenario(scenario, run);
                break;
            case D1:
                runDoNotTrackWithIdleChat(run);
                break;
            case D2:
                runDoNotTrackDuringRunningTurn(run);
                break;
            case D3:
                runAccountDoNotTrackAndSignInAgain(run);
                break;
            case C1:
                runAccountSwitchAndBack(run);
                break;
            default:
                runSignOutKeepsChatAndNewUuidInvalidatesIt(run);
                break;
        }
    }

    private void dispatchChatApiScenario(@NonNull Scenario scenario, @NonNull AiAssistantVerificationRun run) {
        switch (scenario) {
            case T6:
                runWelcomeWithText(run);
                break;
            case T7:
                runPublicSettingsFromMemory(run);
                break;
            case T8:
                runResumeLastChatByAssistant(run);
                break;
            case T9:
                runProductClickReports(run);
                break;
            case T10:
                runPartialPreviews(run);
                break;
            default:
                runRejectedSecondMessageThenCancel(run);
                break;
        }
    }

    private void runStartWelcomeAndMessage(@NonNull AiAssistantVerificationRun run) {
        verifiedChat = null;
        startChatAndCompleteWelcome(run, chat -> completeMessageTurn(run, chat, FIRST_MESSAGE_TEXT,
                () -> run.pass("welcome and message turns in the expected order")));
    }

    private void runChatRecordsAndResume(@NonNull AiAssistantVerificationRun run) {
        obtainUsableChatWithThreadId(run, chat -> {
            String threadId = chat.getThreadId();
            AiAssistantChatErrorType chatNotFoundError = AiAssistantChatErrorType.CHAT_NOT_FOUND;
            run.runSteps(Arrays.<ChainedStep>asList(
                    next -> expectResumeLastChatReturnsThread(run, threadId, next),
                    next -> expectResumeChatReturnsLiveInstance(run, chat, next),
                    next -> expectCallFailsWith(run, "resumeChat(unknown thread id, null)",
                            AiAssistant.resumeChat(UNKNOWN_THREAD_ID_PREFIX + UUID.randomUUID(), null), chatNotFoundError, next),
                    next -> expectCallFailsWith(run, "resumeChat(empty thread id, null)", AiAssistant.resumeChat("", null),
                            chatNotFoundError, next)),
                    () -> run.pass("resume returned the expected chats and CHAT_NOT_FOUND for unknown threads"));
        });
    }

    private void runAdditionalContextAndPublicSettings(@NonNull AiAssistantVerificationRun run) {
        obtainUsableChatWithThreadId(run, chat -> {
            chat.setAdditionalContext(createProductPageContext());
            run.log("setAdditionalContext(page_context of a product page)");
            if (!isPageContextKeptAfterAddingVerificationValue(run, chat)) {
                String lostPageContextFailure = "getAdditionalContext/setAdditionalContext lost page_context: "
                        + chat.getAdditionalContext();
                chat.setAdditionalContext(null);
                run.fail(lostPageContextFailure);
                return;
            }
            completeMessageTurn(run, chat, CONTEXT_MESSAGE_TEXT, () -> run.awaitData("getPublicSettings()", chat.getPublicSettings(),
                    publicSettings -> {
                        chat.setAdditionalContext(null);
                        run.pass("assistantVisible=" + publicSettings.isAssistantVisible()
                                + " responseFeedbackEnabled=" + publicSettings.isResponseFeedbackEnabled()
                                + " cartEnabled=" + publicSettings.isCartEnabled());
                    },
                    apiError -> run.fail("getPublicSettings() expected success, actual "
                            + AiAssistantVerificationRun.describeApiError(apiError))));
        });
    }

    private static boolean isPageContextKeptAfterAddingVerificationValue(@NonNull AiAssistantVerificationRun run,
                                                                         @NonNull AiAssistantChat chat) {
        Map<String, Object> additionalContextValues = chat.getAdditionalContext();
        additionalContextValues.put(VERIFICATION_SOURCE_KEY, VERIFICATION_SOURCE_VALUE);
        chat.setAdditionalContext(additionalContextValues);
        Map<String, Object> storedAdditionalContextValues = chat.getAdditionalContext();
        run.log("getAdditionalContext() after put(" + VERIFICATION_SOURCE_KEY + ") -> " + storedAdditionalContextValues);
        return storedAdditionalContextValues.containsKey(PAGE_CONTEXT_KEY)
                && storedAdditionalContextValues.containsKey(VERIFICATION_SOURCE_KEY);
    }

    private void runCancelRunningTurn(@NonNull AiAssistantVerificationRun run) {
        obtainUsableChatWithThreadId(run, chat -> interruptRunningTurn(run, chat, CANCELLED_MESSAGE_TEXT, "cancelTurn()",
                chat::cancelTurn, AiAssistantChatErrorType.TURN_CANCELLED, AiAssistantChatState.READY,
                () -> run.pass("cancelled turn ended with TURN_CANCELLED then READY, nothing after")));
    }

    private void runDoNotTrackDuringRunningTurn(@NonNull AiAssistantVerificationRun run) {
        obtainUsableChatWithThreadId(run, chat -> interruptRunningTurn(run, chat, CANCELLED_MESSAGE_TEXT, "setDoNotTrack(true)",
                () -> Synerise.settings.sdk.setDoNotTrack(true), AiAssistantChatErrorType.CHAT_INVALIDATED,
                AiAssistantChatState.INVALIDATED, () -> {
                    verifiedChat = null;
                    run.pass("running turn ended with CHAT_INVALIDATED then INVALIDATED, nothing after");
                }));
    }

    private void runRejectedRequests(@NonNull AiAssistantVerificationRun run) {
        obtainUsableChatWithThreadId(run, chat -> {
            int turnMark = run.markEvents();
            run.log("sendMessage(\"" + AiAssistantVerificationRun.truncateForLog(FIRST_MESSAGE_TEXT) + "\") + second sendMessage at once");
            chat.sendMessage(FIRST_MESSAGE_TEXT);
            chat.sendMessage(REJECTED_SECOND_MESSAGE_TEXT);
            run.awaitEvents("onError(TURN_IN_PROGRESS)", turnMark, AiAssistantVerificationRun.NON_TURN_TIMEOUT_MILLIS,
                    events -> AiAssistantVerificationExpectations.containsError(events, AiAssistantChatErrorType.TURN_IN_PROGRESS),
                    () -> verifyTurnInProgressRejection(run, chat, turnMark));
        });
    }

    private void verifyTurnInProgressRejection(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat, int turnMark) {
        List<RecordedChatEvent> eventsUntilRejection = run.eventsSince(turnMark);
        if (run.failIfUnmet(AiAssistantVerificationExpectations.verifyRejectedWithoutStateChange(eventsUntilRejection,
                AiAssistantChatErrorType.TURN_IN_PROGRESS, AiAssistantChatState.RESPONDING))) {
            return;
        }
        if (run.failIfUnmet(chat.getState() == AiAssistantChatState.RESPONDING
                ? null : "expected state RESPONDING after the rejection, actual " + chat.getState())) {
            return;
        }
        awaitTurnEnd(run, "first turn", turnMark, () -> {
            if (run.failIfUnmet(AiAssistantVerificationExpectations.verifyTurnCompleted(run.eventsSince(turnMark)))) {
                return;
            }
            expectWelcomeRejectedOnResumedChat(run, chat);
        });
    }

    private void expectWelcomeRejectedOnResumedChat(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat) {
        run.awaitData("resumeChat(threadId, null)", AiAssistant.resumeChat(chat.getThreadId(), null), resumedChat -> {
            if (run.failIfUnmet(resumedChat == null ? "expected the resumed chat, actual null" : null)) {
                return;
            }
            run.listenTo(resumedChat);
            expectRequestRejectedWithoutStateChange(run, "requestWelcomeMessage(null) on the resumed chat",
                    () -> resumedChat.requestWelcomeMessage(null), AiAssistantChatErrorType.THREAD_ALREADY_STARTED,
                    () -> run.pass("TURN_IN_PROGRESS and THREAD_ALREADY_STARTED rejected without state change"));
        }, apiError -> run.fail("resumeChat expected the chat, actual " + AiAssistantVerificationRun.describeApiError(apiError)));
    }

    private void expectRequestRejectedWithoutStateChange(@NonNull AiAssistantVerificationRun run, @NonNull String requestDescription,
                                                         @NonNull Runnable request, @NonNull AiAssistantChatErrorType expectedErrorType,
                                                         @NonNull Runnable next) {
        int rejectionMark = run.markEvents();
        run.log(requestDescription);
        request.run();
        run.awaitEvents("onError(" + expectedErrorType + ")", rejectionMark, AiAssistantVerificationRun.NON_TURN_TIMEOUT_MILLIS,
                events -> AiAssistantVerificationExpectations.containsError(events, expectedErrorType),
                () -> run.awaitQuietPeriod(() -> {
                    if (run.failIfUnmet(AiAssistantVerificationExpectations.verifyRejectedWithoutStateChange(
                            run.eventsSince(rejectionMark), expectedErrorType, null))) {
                        return;
                    }
                    next.run();
                }));
    }

    private void runWelcomeWithText(@NonNull AiAssistantVerificationRun run) {
        startChatWithoutWelcome(run, null, chat -> {
            int turnMark = run.markEvents();
            int messageMark = run.getReceivedMessageCount();
            run.log("requestWelcomeMessage(\"" + AiAssistantVerificationRun.truncateForLog(FIRST_MESSAGE_TEXT) + "\")");
            chat.requestWelcomeMessage(FIRST_MESSAGE_TEXT);
            awaitTurnEnd(run, "welcome turn with text", turnMark, () -> {
                List<RecordedChatEvent> turnEvents = run.eventsSince(turnMark);
                if (run.failIfUnmet(AiAssistantVerificationExpectations.verifyCompletedMessageTurn(turnEvents))) {
                    return;
                }
                if (run.failIfUnmet(AiAssistantVerificationExpectations.countKind(turnEvents, ChatEventKind.THREAD_ID_ASSIGNED) == 1
                        ? null : "expected onThreadIdAssign in the welcome turn, actual " + AiAssistantVerificationRun.describeSequence(turnEvents))) {
                    return;
                }
                if (run.failIfUnmet(AiAssistantVerificationExpectations.verifyHumanMessageWithText(
                        run.receivedMessagesSince(messageMark), FIRST_MESSAGE_TEXT))) {
                    return;
                }
                expectRequestRejectedWithoutStateChange(run, "requestWelcomeMessage(null) on the same chat",
                        () -> chat.requestWelcomeMessage(null), AiAssistantChatErrorType.THREAD_ALREADY_STARTED,
                        () -> run.pass("welcome with text answered with the shopper's message + AI; second welcome rejected with "
                                + "THREAD_ALREADY_STARTED"));
            });
        });
    }

    private void runPublicSettingsFromMemory(@NonNull AiAssistantVerificationRun run) {
        startChatWithoutWelcome(run, null, chat -> requestPublicSettingsTimed(run, chat, FIRST_PUBLIC_SETTINGS_CALL,
                firstSettings -> requestPublicSettingsTimed(run, chat, SECOND_PUBLIC_SETTINGS_CALL, secondSettings -> {
                    if (run.failIfUnmet(arePublicSettingsEqual(firstSettings, secondSettings)
                            ? null
                            : "expected the same settings from both calls, actual " + describePublicSettings(firstSettings)
                                    + " then " + describePublicSettings(secondSettings))) {
                        return;
                    }
                    if (run.failIfUnmet(firstSettings == secondSettings
                            ? null : "expected the second call to deliver the same object from the chat's memory, actual a new object")) {
                        return;
                    }
                    run.pass("both calls delivered the same object from memory: " + describePublicSettings(secondSettings));
                })));
    }

    private void requestPublicSettingsTimed(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat,
                                            @NonNull String callName, @NonNull Consumer<AiAssistantPublicSettings> next) {
        long requestedAtMillis = SystemClock.elapsedRealtime();
        run.awaitData(callName, chat.getPublicSettings(), publicSettings -> {
            run.log(callName + " -> " + describePublicSettings(publicSettings) + " in "
                    + (SystemClock.elapsedRealtime() - requestedAtMillis) + " ms");
            next.accept(publicSettings);
        }, apiError -> run.fail(callName + " expected success, actual " + AiAssistantVerificationRun.describeApiError(apiError)));
    }

    private static boolean arePublicSettingsEqual(@NonNull AiAssistantPublicSettings firstSettings,
                                                  @NonNull AiAssistantPublicSettings secondSettings) {
        return firstSettings.isAssistantVisible() == secondSettings.isAssistantVisible()
                && firstSettings.isResponseFeedbackEnabled() == secondSettings.isResponseFeedbackEnabled()
                && firstSettings.isCartEnabled() == secondSettings.isCartEnabled()
                && Objects.equals(firstSettings.getRawJson(), secondSettings.getRawJson());
    }

    @NonNull
    private static String describePublicSettings(@NonNull AiAssistantPublicSettings publicSettings) {
        return "assistantVisible=" + publicSettings.isAssistantVisible()
                + " responseFeedbackEnabled=" + publicSettings.isResponseFeedbackEnabled()
                + " cartEnabled=" + publicSettings.isCartEnabled();
    }

    private void runResumeLastChatByAssistant(@NonNull AiAssistantVerificationRun run) {
        String assistantIdA = assistantIdsProvider.getAssistantIdA();
        String assistantIdB = assistantIdsProvider.getAssistantIdB();
        if (assistantIdA == null || assistantIdB == null) {
            run.skip("assistant id A and B not entered");
            return;
        }
        if (assistantIdA.equals(assistantIdB)) {
            run.skip("assistant id A and B must differ");
            return;
        }
        startChatWithOneMessage(run, assistantIdA, chatOfA -> startChatWithOneMessage(run, assistantIdB, chatOfB -> {
            String threadOfA = chatOfA.getThreadId();
            String threadOfB = chatOfB.getThreadId();
            run.runSteps(Arrays.<ChainedStep>asList(
                    next -> expectResumeLastChatOfAssistantReturnsThread(run, assistantIdA, threadOfA, next),
                    next -> expectResumeLastChatOfAssistantReturnsThread(run, assistantIdB, threadOfB, next),
                    next -> expectResumeLastChatOfAssistantReturnsThread(run, null, threadOfB, next)),
                    () -> run.pass("resumeLastChat returned the thread of A, of B, and of B without options"));
        }));
    }

    private void startChatWithOneMessage(@NonNull AiAssistantVerificationRun run, @NonNull String assistantId,
                                         @NonNull Consumer<AiAssistantChat> next) {
        startChatWithoutWelcome(run, assistantId, chat -> completeMessageTurn(run, chat, FIRST_MESSAGE_TEXT, () -> {
            if (run.failIfUnmet(chat.getThreadId() != null ? null : "expected a thread id after the first turn, actual none")) {
                return;
            }
            next.accept(chat);
        }));
    }

    private void expectResumeLastChatOfAssistantReturnsThread(@NonNull AiAssistantVerificationRun run, @Nullable String assistantId,
                                                              @NonNull String expectedThreadId, @NonNull Runnable next) {
        AiAssistantChatOptions options = assistantId == null ? null : createChatOptions(assistantId);
        String callName = "resumeLastChat(" + (assistantId == null ? "null" : "options " + describeAssistant(assistantId)) + ")";
        run.awaitData(callName, AiAssistant.resumeLastChat(options),
                lastChat -> checkResumedLastChatThread(run, callName, lastChat, expectedThreadId, next),
                apiError -> run.fail(callName + " expected success, actual " + AiAssistantVerificationRun.describeApiError(apiError)));
    }

    private static void checkResumedLastChatThread(@NonNull AiAssistantVerificationRun run, @NonNull String callName,
                                                   @Nullable AiAssistantChat lastChat, @NonNull String expectedThreadId,
                                                   @NonNull Runnable next) {
        String problem = lastChat == null
                ? callName + " expected the last chat, actual null"
                : expectedThreadId.equals(lastChat.getThreadId()) ? null : callName + " expected the thread of the chat, actual another thread";
        if (run.failIfUnmet(problem)) {
            return;
        }
        run.log(callName + " -> the thread of the expected chat");
        next.run();
    }

    private void runProductClickReports(@NonNull AiAssistantVerificationRun run) {
        obtainUsableChatWithThreadId(run, chat -> {
            int messageMark = run.getReceivedMessageCount();
            completeMessageTurn(run, chat, FIRST_MESSAGE_TEXT, () -> {
                List<AiAssistantMessage> turnMessages = run.receivedMessagesSince(messageMark);
                AiAssistantProduct carouselProduct = AiAssistantVerificationExpectations.findFirstCarouselProduct(turnMessages);
                AiAssistantProductLink productLink = AiAssistantVerificationExpectations.findFirstBubbleTextProductLink(turnMessages);
                run.runSteps(Arrays.<ChainedStep>asList(
                        next -> expectProductClickReported(run, chat, carouselProduct, next),
                        next -> expectProductLinkClickReported(run, chat, productLink, next),
                        next -> expectClickRejectedWithoutThreadId(run, carouselProduct, next)),
                        () -> run.pass("click on a chat without thread id failed without a request; "
                                + describeClickSubChecks(carouselProduct, productLink)));
            });
        });
    }

    @NonNull
    private static String describeClickSubChecks(@Nullable AiAssistantProduct carouselProduct,
                                                 @Nullable AiAssistantProductLink productLink) {
        String productClickResult = carouselProduct == null ? "reportProductClick SKIPPED (no CAROUSEL product)" : "reportProductClick accepted";
        String productLinkClickResult = productLink == null
                ? "reportProductClick(productLink) SKIPPED (no BUBBLE_TEXT link)" : "reportProductClick(productLink) accepted";
        return productClickResult + "; " + productLinkClickResult;
    }

    private static void expectProductClickReported(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat,
                                                   @Nullable AiAssistantProduct carouselProduct, @NonNull Runnable next) {
        if (carouselProduct == null) {
            run.log("no CAROUSEL product in the answer - reportProductClick sub-check skipped");
            next.run();
            return;
        }
        run.awaitAction("reportProductClick(" + carouselProduct.getItemId() + ")", chat.reportProductClick(carouselProduct), next);
    }

    private static void expectProductLinkClickReported(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat,
                                                       @Nullable AiAssistantProductLink productLink, @NonNull Runnable next) {
        if (productLink == null) {
            run.log("no BUBBLE_TEXT product link in the answer - reportProductClick(productLink) sub-check skipped");
            next.run();
            return;
        }
        run.awaitAction("reportProductClick(productLink " + productLink.getItemId() + ")", chat.reportProductClick(productLink), next);
    }

    private void expectClickRejectedWithoutThreadId(@NonNull AiAssistantVerificationRun run, @Nullable AiAssistantProduct earlierProduct,
                                                    @NonNull Runnable next) {
        AiAssistantProduct productToReport = earlierProduct != null ? earlierProduct : createVerificationProductWithoutSeqNo(run);
        startChatWithoutWelcome(run, null, chatWithoutThreadId -> {
            if (run.failIfUnmet(chatWithoutThreadId.getThreadId() == null ? null : "expected a new chat without thread id")) {
                return;
            }
            String callName = "reportProductClick on a chat without thread id";
            run.awaitAction(callName, chatWithoutThreadId.reportProductClick(productToReport),
                    () -> run.fail(callName + " expected failure, actual success"),
                    apiError -> {
                        if (run.failIfUnmet(AiAssistantVerificationRun.hasApiErrorText(apiError, NO_THREAD_ID_YET_MESSAGE)
                                ? null
                                : callName + " expected \"" + NO_THREAD_ID_YET_MESSAGE + "\", actual "
                                        + AiAssistantVerificationRun.describeApiError(apiError))) {
                            return;
                        }
                        run.log(callName + " -> failed with \"" + NO_THREAD_ID_YET_MESSAGE + "\" as expected");
                        next.run();
                    });
        });
    }

    @NonNull
    private static AiAssistantProduct createVerificationProductWithoutSeqNo(@NonNull AiAssistantVerificationRun run) {
        run.log("no product from the earlier chat - reporting a product built in the app");
        return new AiAssistantProductBuilder(VERIFICATION_ITEM_ID, null, Collections.<String, Object>emptyMap()).build();
    }

    private void runPartialPreviews(@NonNull AiAssistantVerificationRun run) {
        obtainUsableChatWithThreadId(run, chat -> {
            int partialMessageMark = run.getPartialMessageCount();
            int messageMark = run.getReceivedMessageCount();
            completeMessageTurn(run, chat, FIRST_MESSAGE_TEXT, () -> {
                List<AiAssistantMessage> previews = run.partialMessagesSince(partialMessageMark);
                if (previews.isEmpty()) {
                    run.skip("the backend sent no partial previews in this turn");
                    return;
                }
                if (run.failIfUnmet(AiAssistantVerificationExpectations.verifyPartialPreviewsSettled(previews,
                        run.receivedMessagesSince(messageMark)))) {
                    return;
                }
                run.log(previews.size() + " previews, all isPartial()==true, at least one settled by a final message, none left unsettled");
                AiAssistantButtonElement previewButton = AiAssistantVerificationExpectations.findFirstButton(previews);
                String buttonSubCheckResult = previewButton == null
                        ? "PARTIAL_ELEMENT SKIPPED (no BUTTON in the previews)" : "preview button rejected with PARTIAL_ELEMENT";
                expectPreviewButtonRejected(run, chat, previewButton,
                        () -> run.pass("previews partial, final messages not partial, nothing left unsettled; " + buttonSubCheckResult));
            });
        });
    }

    private void expectPreviewButtonRejected(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat,
                                             @Nullable AiAssistantButtonElement previewButton, @NonNull Runnable next) {
        if (previewButton == null) {
            run.log("no BUTTON in the previews - PARTIAL_ELEMENT sub-check skipped");
            next.run();
            return;
        }
        expectRequestRejectedWithoutStateChange(run,
                "sendButtonAction(preview button \"" + AiAssistantVerificationRun.truncateForLog(previewButton.getText()) + "\")",
                () -> chat.sendButtonAction(previewButton), AiAssistantChatErrorType.PARTIAL_ELEMENT, next);
    }

    private void runRejectedSecondMessageThenCancel(@NonNull AiAssistantVerificationRun run) {
        obtainUsableChatWithThreadId(run, chat -> {
            int turnMark = run.markEvents();
            run.log("sendMessage(\"" + AiAssistantVerificationRun.truncateForLog(CANCELLED_MESSAGE_TEXT) + "\") + second sendMessage at once");
            chat.sendMessage(CANCELLED_MESSAGE_TEXT);
            chat.sendMessage(REJECTED_SECOND_MESSAGE_TEXT);
            run.awaitEvents("onError(TURN_IN_PROGRESS)", turnMark, AiAssistantVerificationRun.NON_TURN_TIMEOUT_MILLIS,
                    events -> AiAssistantVerificationExpectations.containsError(events, AiAssistantChatErrorType.TURN_IN_PROGRESS),
                    () -> cancelTurnAfterRejection(run, chat, turnMark));
        });
    }

    private void cancelTurnAfterRejection(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat, int turnMark) {
        List<RecordedChatEvent> eventsUntilRejection = run.eventsSince(turnMark);
        if (run.failIfUnmet(AiAssistantVerificationExpectations.verifyRejectedWithoutStateChange(eventsUntilRejection,
                AiAssistantChatErrorType.TURN_IN_PROGRESS, AiAssistantChatState.RESPONDING))) {
            return;
        }
        if (run.failIfUnmet(AiAssistantVerificationExpectations.verifyTurnStillRunning(eventsUntilRejection))) {
            return;
        }
        int cancelMark = run.markEvents();
        run.log("cancelTurn()");
        chat.cancelTurn();
        awaitInterruptedTurnEnd(run, cancelMark, AiAssistantChatErrorType.TURN_CANCELLED, AiAssistantChatState.READY, () -> {
            if (run.failIfUnmet(chat.getState() == AiAssistantChatState.READY
                    ? null : "expected getState() READY after cancelTurn(), actual " + chat.getState())) {
                return;
            }
            run.pass("TURN_IN_PROGRESS(ended=false), then TURN_CANCELLED(ended=true) + READY, nothing after");
        });
    }

    private void runSignOutKeepsChatAndNewUuidInvalidatesIt(@NonNull AiAssistantVerificationRun run) {
        TestAccountCredentials accountA = credentialsProvider.getAccountA();
        if (accountA != null) {
            runBothSignOutModesWithChatOfAccountA(run, accountA);
            return;
        }
        obtainUsableChatWithThreadId(run, chat -> {
            if (Client.isSignedIn()) {
                expectSignOutKeepsChatUsable(run, chat, () -> expectNewAnonymousUuidInvalidatesChat(run, chat, () -> run.pass(
                        "SIGN_OUT kept the chat usable; the new anonymous uuid invalidated it, transcript cleared "
                                + "(SIGN_OUT_WITH_SESSION_DESTROY needs account A credentials)")));
                return;
            }
            expectNewAnonymousUuidInvalidatesChat(run, chat,
                    () -> run.pass("CHAT_INVALIDATED(ended=false) + INVALIDATED, transcript cleared"));
        });
    }

    private void runBothSignOutModesWithChatOfAccountA(@NonNull AiAssistantVerificationRun run,
                                                       @NonNull TestAccountCredentials accountA) {
        signIn(run, ACCOUNT_A_LABEL, accountA, () -> startChatAndCompleteWelcome(run, chat -> run.runSteps(Arrays.<ChainedStep>asList(
                next -> expectSignOutKeepsChatUsable(run, chat, next),
                next -> signIn(run, ACCOUNT_A_LABEL, accountA, next),
                next -> expectSignOutWithSessionDestroyInvalidatesChat(run, chat, next)),
                () -> run.pass("SIGN_OUT kept the chat usable; SIGN_OUT_WITH_SESSION_DESTROY invalidated it, transcript cleared"))));
    }

    private void expectSignOutKeepsChatUsable(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat,
                                              @NonNull Runnable next) {
        int signOutMark = run.markEvents();
        run.awaitAction("signOut(SIGN_OUT)", Client.signOut(ClientSignOutMode.SIGN_OUT, SIGN_OUT_FROM_ALL_DEVICES), () -> {
            if (run.failIfUnmet(chat.isInvalidated()
                    ? "expected the chat to stay usable after signOut(SIGN_OUT), actual state INVALIDATED" : null)) {
                return;
            }
            completeMessageTurn(run, chat, FOLLOW_UP_MESSAGE_TEXT, () -> {
                if (run.failIfUnmet(describeInvalidationOfUsableChat(run.eventsSince(signOutMark)))) {
                    return;
                }
                run.log("SIGN_OUT kept the uuid: chat stayed usable");
                next.run();
            });
        });
    }

    @Nullable
    private static String describeInvalidationOfUsableChat(@NonNull List<RecordedChatEvent> eventsSinceSignOut) {
        boolean isInvalidated =
                AiAssistantVerificationExpectations.containsError(eventsSinceSignOut, AiAssistantChatErrorType.CHAT_INVALIDATED)
                        || AiAssistantVerificationExpectations.containsState(eventsSinceSignOut, AiAssistantChatState.INVALIDATED);
        return isInvalidated
                ? "expected the chat to stay usable after signOut(SIGN_OUT), actual "
                        + AiAssistantVerificationRun.describeSequence(eventsSinceSignOut)
                : null;
    }

    private void expectSignOutWithSessionDestroyInvalidatesChat(@NonNull AiAssistantVerificationRun run,
                                                                @NonNull AiAssistantChat chat, @NonNull Runnable next) {
        int invalidationMark = run.markEvents();
        run.awaitAction("signOut(SIGN_OUT_WITH_SESSION_DESTROY)",
                Client.signOut(ClientSignOutMode.SIGN_OUT_WITH_SESSION_DESTROY, SIGN_OUT_FROM_ALL_DEVICES),
                () -> awaitIdleInvalidationWithClearedTranscript(run, chat, invalidationMark, next));
    }

    private void expectNewAnonymousUuidInvalidatesChat(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat,
                                                       @NonNull Runnable next) {
        int invalidationMark = run.markEvents();
        boolean isRegenerated = Client.regenerateUuid();
        if (run.failIfUnmet(isRegenerated ? null : "expected regenerateUuid() to create a new anonymous client, actual skipped")) {
            return;
        }
        run.log("regenerateUuid() -> new anonymous client");
        awaitIdleInvalidationWithClearedTranscript(run, chat, invalidationMark, next);
    }

    private void awaitIdleInvalidationWithClearedTranscript(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat,
                                                            int invalidationMark, @NonNull Runnable next) {
        awaitIdleInvalidation(run, invalidationMark, () -> {
            verifiedChat = null;
            int remainingMessageCount = chat.getMessages().size();
            if (run.failIfUnmet(remainingMessageCount == 0
                    ? null : "expected getMessages() empty, actual " + remainingMessageCount + " messages")) {
                return;
            }
            next.run();
        });
    }

    private void runDoNotTrackWithIdleChat(@NonNull AiAssistantVerificationRun run) {
        obtainUsableChatWithThreadId(run, chat -> {
            String threadId = chat.getThreadId();
            AiAssistantChatErrorType doNotTrackError = AiAssistantChatErrorType.DO_NOT_TRACK_ENABLED_CHAT_UNAVAILABLE;
            AiAssistantChatErrorType invalidatedError = AiAssistantChatErrorType.CHAT_INVALIDATED;
            run.runSteps(Arrays.<ChainedStep>asList(
                    next -> invalidateIdleChatWithDoNotTrack(run, next),
                    next -> expectSendRejectedAsInvalidated(run, chat, next),
                    next -> expectCallFailsWith(run, "getHistory()", chat.getHistory(), invalidatedError, next),
                    next -> expectCallFailsWith(run, "getPublicSettings()", chat.getPublicSettings(), invalidatedError, next),
                    next -> expectCallFailsWith(run, "AiAssistant.startChat()", AiAssistant.startChat(null), doNotTrackError, next),
                    next -> expectCallFailsWith(run, "AiAssistant.resumeChat()", AiAssistant.resumeChat(threadId, null), doNotTrackError, next),
                    next -> expectCallFailsWith(run, "AiAssistant.resumeLastChat()", AiAssistant.resumeLastChat(null), doNotTrackError, next),
                    next -> expectCallFailsWith(run, "AiAssistant.getConversations()", AiAssistant.getConversations(), doNotTrackError, next),
                    next -> disableDoNotTrackAndExpectStillInvalidated(run, chat, next),
                    next -> startChatAndCompleteWelcome(run, newChat -> next.run())),
                    () -> run.pass("DNT blocked every chat call and getConversations(); old chat stays INVALIDATED; a new chat works"));
        });
    }

    private void invalidateIdleChatWithDoNotTrack(@NonNull AiAssistantVerificationRun run, @NonNull Runnable next) {
        int invalidationMark = run.markEvents();
        run.log("setDoNotTrack(true)");
        Synerise.settings.sdk.setDoNotTrack(true);
        awaitIdleInvalidation(run, invalidationMark, next);
    }

    private void awaitIdleInvalidation(@NonNull AiAssistantVerificationRun run, int invalidationMark, @NonNull Runnable next) {
        run.awaitEvents("onError(CHAT_INVALIDATED) + onStateChange(INVALIDATED)", invalidationMark,
                AiAssistantVerificationRun.NON_TURN_TIMEOUT_MILLIS,
                events -> AiAssistantVerificationExpectations.containsState(events, AiAssistantChatState.INVALIDATED),
                () -> {
                    if (run.failIfUnmet(AiAssistantVerificationExpectations.verifyInvalidatedWhileIdle(run.eventsSince(invalidationMark)))) {
                        return;
                    }
                    next.run();
                });
    }

    private void expectSendRejectedAsInvalidated(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat,
                                                 @NonNull Runnable next) {
        int sendMark = run.markEvents();
        run.log("sendMessage() on the invalidated chat");
        chat.sendMessage(FOLLOW_UP_MESSAGE_TEXT);
        run.awaitEvents("onError(CHAT_INVALIDATED)", sendMark, AiAssistantVerificationRun.NON_TURN_TIMEOUT_MILLIS,
                events -> AiAssistantVerificationExpectations.containsError(events, AiAssistantChatErrorType.CHAT_INVALIDATED),
                () -> {
                    if (run.failIfUnmet(AiAssistantVerificationExpectations.verifyRejectedWithoutStateChange(run.eventsSince(sendMark),
                            AiAssistantChatErrorType.CHAT_INVALIDATED, null))) {
                        return;
                    }
                    next.run();
                });
    }

    private <T> void expectCallFailsWith(@NonNull AiAssistantVerificationRun run, @NonNull String callName,
                                         @NonNull IDataApiCall<T> call, @NonNull AiAssistantChatErrorType expectedErrorType,
                                         @NonNull Runnable next) {
        run.awaitData(callName, call,
                data -> run.fail(callName + " expected failure " + expectedErrorType + ", actual success"),
                apiError -> {
                    if (run.failIfUnmet(AiAssistantVerificationRun.isApiErrorOfChatErrorType(apiError, expectedErrorType)
                            ? null
                            : callName + " expected " + expectedErrorType + ", actual " + AiAssistantVerificationRun.describeApiError(apiError))) {
                        return;
                    }
                    run.log(callName + " -> failed with " + expectedErrorType + " as expected");
                    next.run();
                });
    }

    private void disableDoNotTrackAndExpectStillInvalidated(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat,
                                                            @NonNull Runnable next) {
        int reenableMark = run.markEvents();
        run.log("setDoNotTrack(false)");
        Synerise.settings.sdk.setDoNotTrack(false);
        run.awaitQuietPeriod(() -> {
            boolean hasBecomeReady = AiAssistantVerificationExpectations.containsState(run.eventsSince(reenableMark),
                    AiAssistantChatState.READY);
            if (run.failIfUnmet(!hasBecomeReady && chat.getState() == AiAssistantChatState.INVALIDATED
                    ? null
                    : "expected the old chat to stay INVALIDATED (DNT toggle replaces the client), actual " + chat.getState())) {
                return;
            }
            run.log("old chat still INVALIDATED after DNT off");
            next.run();
        });
    }

    private void runAccountDoNotTrackAndSignInAgain(@NonNull AiAssistantVerificationRun run) {
        TestAccountCredentials accountA = credentialsProvider.getAccountA();
        if (accountA == null) {
            run.skip("account A credentials not entered");
            return;
        }
        signIn(run, ACCOUNT_A_LABEL, accountA, () -> startChatAndCompleteWelcome(run, chat -> run.runSteps(Arrays.<ChainedStep>asList(
                next -> invalidateIdleChatWithDoNotTrack(run, next),
                next -> disableDoNotTrackAndExpectStillInvalidated(run, chat, next),
                next -> signInAndExpectState(run, ACCOUNT_A_LABEL, accountA, AiAssistantChatState.READY, next),
                next -> completeMessageTurn(run, chat, FOLLOW_UP_MESSAGE_TEXT, next)),
                () -> run.pass("chat of account A usable again after DNT off and signing in A"))));
    }

    private void runAccountSwitchAndBack(@NonNull AiAssistantVerificationRun run) {
        TestAccountCredentials accountA = credentialsProvider.getAccountA();
        TestAccountCredentials accountB = credentialsProvider.getAccountB();
        if (accountA == null || accountB == null) {
            run.skip("account A and B credentials not entered");
            return;
        }
        signIn(run, ACCOUNT_A_LABEL, accountA, () -> startChatAndCompleteWelcome(run, chat -> {
            String threadOfAccountA = chat.getThreadId();
            run.runSteps(Arrays.<ChainedStep>asList(
                    next -> signInAndExpectState(run, ACCOUNT_B_LABEL, accountB, AiAssistantChatState.INVALIDATED, next),
                    next -> expectCallFailsWith(run, "resumeChat(thread of account A while B is signed in, null)",
                            AiAssistant.resumeChat(threadOfAccountA, null), AiAssistantChatErrorType.CHAT_NOT_FOUND, next),
                    next -> signInAndExpectState(run, ACCOUNT_A_LABEL, accountA, AiAssistantChatState.READY, next),
                    next -> completeMessageTurn(run, chat, FOLLOW_UP_MESSAGE_TEXT, next),
                    next -> expectResumeLastChatReturnsThread(run, threadOfAccountA, next)),
                    () -> run.pass("A -> B invalidated, B cannot resume A's thread, back on A the chat works"));
        }));
    }

    private void signIn(@NonNull AiAssistantVerificationRun run, @NonNull String accountLabel,
                        @NonNull TestAccountCredentials credentials, @NonNull Runnable next) {
        run.awaitAction("signIn(account " + accountLabel + ")", Client.signIn(credentials.login, credentials.password), next);
    }

    private void signInAndExpectState(@NonNull AiAssistantVerificationRun run, @NonNull String accountLabel,
                                      @NonNull TestAccountCredentials credentials, @NonNull AiAssistantChatState expectedState,
                                      @NonNull Runnable next) {
        int signInMark = run.markEvents();
        signIn(run, accountLabel, credentials, () -> run.awaitEvents("onStateChange(" + expectedState + ")", signInMark,
                AiAssistantVerificationRun.NON_TURN_TIMEOUT_MILLIS,
                events -> AiAssistantVerificationExpectations.containsState(events, expectedState),
                () -> {
                    if (expectedState == AiAssistantChatState.INVALIDATED && run.failIfUnmet(
                            AiAssistantVerificationExpectations.verifyInvalidatedWhileIdle(run.eventsSince(signInMark)))) {
                        return;
                    }
                    next.run();
                }));
    }

    private void interruptRunningTurn(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat, @NonNull String text,
                                      @NonNull String interruptionName, @NonNull Runnable interruption,
                                      @NonNull AiAssistantChatErrorType expectedErrorType,
                                      @NonNull AiAssistantChatState expectedFinalState, @NonNull Runnable onVerified) {
        int turnMark = run.markEvents();
        run.log("sendMessage(\"" + AiAssistantVerificationRun.truncateForLog(text) + "\")");
        chat.sendMessage(text);
        run.awaitEvents("first server content (AI message or preview)", turnMark, AiAssistantVerificationRun.TURN_TIMEOUT_MILLIS,
                AiAssistantVerificationExpectations::hasServerContentOfTurn, () -> {
                    if (run.failIfUnmet(AiAssistantVerificationExpectations.verifyTurnStillRunning(run.eventsSince(turnMark)))) {
                        return;
                    }
                    int interruptionMark = run.markEvents();
                    run.log(interruptionName);
                    interruption.run();
                    awaitInterruptedTurnEnd(run, interruptionMark, expectedErrorType, expectedFinalState, onVerified);
                });
    }

    private void awaitInterruptedTurnEnd(@NonNull AiAssistantVerificationRun run, int interruptionMark,
                                         @NonNull AiAssistantChatErrorType expectedErrorType,
                                         @NonNull AiAssistantChatState expectedFinalState, @NonNull Runnable onVerified) {
        run.awaitEvents("onError(" + expectedErrorType + ") then onStateChange(" + expectedFinalState + ")", interruptionMark,
                AiAssistantVerificationRun.NON_TURN_TIMEOUT_MILLIS,
                events -> AiAssistantVerificationExpectations.containsState(events, expectedFinalState),
                () -> run.awaitQuietPeriod(() -> {
                    List<RecordedChatEvent> eventsSinceInterruption = run.eventsSince(interruptionMark);
                    if (run.failIfUnmet(AiAssistantVerificationExpectations.verifyInterruptedTurnEnd(eventsSinceInterruption,
                            expectedErrorType, expectedFinalState))) {
                        return;
                    }
                    run.log("retracts before the error: "
                            + AiAssistantVerificationExpectations.countKind(eventsSinceInterruption, ChatEventKind.PARTIAL_MESSAGE_RETRACTED));
                    onVerified.run();
                }));
    }

    private void expectResumeLastChatReturnsThread(@NonNull AiAssistantVerificationRun run, @NonNull String expectedThreadId,
                                                   @NonNull Runnable next) {
        String callName = "resumeLastChat(null)";
        run.awaitData(callName, AiAssistant.resumeLastChat(null),
                lastChat -> checkResumedLastChatThread(run, callName, lastChat, expectedThreadId, next),
                apiError -> run.fail(callName + " expected success, actual " + AiAssistantVerificationRun.describeApiError(apiError)));
    }

    private void expectResumeChatReturnsLiveInstance(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat liveChat,
                                                     @NonNull Runnable next) {
        run.awaitData("resumeChat(threadId, null)", AiAssistant.resumeChat(liveChat.getThreadId(), null), resumedChat -> {
            if (run.failIfUnmet(resumedChat == liveChat ? null : "resumeChat expected the same live instance, actual "
                    + (resumedChat == null ? "null" : "another instance"))) {
                return;
            }
            run.log("resumeChat -> same live instance");
            next.run();
        }, apiError -> run.fail("resumeChat expected success, actual " + AiAssistantVerificationRun.describeApiError(apiError)));
    }

    private void obtainUsableChatWithThreadId(@NonNull AiAssistantVerificationRun run, @NonNull Consumer<AiAssistantChat> next) {
        AiAssistantChat chat = verifiedChat;
        if (chat != null && chat.getThreadId() != null && chat.getState() == AiAssistantChatState.READY) {
            run.listenTo(chat);
            run.log("reusing the chat of an earlier scenario");
            next.accept(chat);
            return;
        }
        startChatAndCompleteWelcome(run, next);
    }

    private void startChatAndCompleteWelcome(@NonNull AiAssistantVerificationRun run, @NonNull Consumer<AiAssistantChat> next) {
        startChatWithoutWelcome(run, null, chat -> {
            verifiedChat = chat;
            completeWelcomeTurn(run, chat, () -> next.accept(chat));
        });
    }

    private void startChatWithoutWelcome(@NonNull AiAssistantVerificationRun run, @Nullable String assistantId,
                                         @NonNull Consumer<AiAssistantChat> next) {
        String callName = "startChat(options " + describeAssistant(assistantId) + ")";
        run.awaitData(callName, AiAssistant.startChat(createChatOptions(assistantId)), chat -> {
            if (run.failIfUnmet(chat == null ? "startChat expected a chat, actual null" : null)) {
                return;
            }
            run.listenTo(chat);
            next.accept(chat);
        }, apiError -> run.fail("startChat expected success, actual " + AiAssistantVerificationRun.describeApiError(apiError)));
    }

    @NonNull
    private static AiAssistantChatOptions createChatOptions(@Nullable String assistantId) {
        return new AiAssistantChatOptions(assistantId, null);
    }

    @NonNull
    private static String describeAssistant(@Nullable String assistantId) {
        return assistantId == null ? "without assistantId" : "assistantId=" + assistantId;
    }

    private void completeWelcomeTurn(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat, @NonNull Runnable next) {
        int welcomeMark = run.markEvents();
        run.log("requestWelcomeMessage(null)");
        chat.requestWelcomeMessage(null);
        awaitTurnEnd(run, "welcome turn", welcomeMark, () -> {
            if (run.failIfUnmet(AiAssistantVerificationExpectations.verifyCompletedWelcomeTurn(run.eventsSince(welcomeMark)))) {
                return;
            }
            run.log("welcome turn completed");
            next.run();
        });
    }

    private void completeMessageTurn(@NonNull AiAssistantVerificationRun run, @NonNull AiAssistantChat chat, @NonNull String text,
                                     @NonNull Runnable next) {
        int turnMark = run.markEvents();
        int partialCountBeforeTurn = run.getPartialMessageCount();
        run.log("sendMessage(\"" + AiAssistantVerificationRun.truncateForLog(text) + "\")");
        chat.sendMessage(text);
        awaitTurnEnd(run, "message turn", turnMark, () -> {
            if (run.failIfUnmet(AiAssistantVerificationExpectations.verifyCompletedMessageTurn(run.eventsSince(turnMark)))) {
                return;
            }
            reportPartialMessageCount(run, run.getPartialMessageCount() - partialCountBeforeTurn);
            next.run();
        });
    }

    private void awaitTurnEnd(@NonNull AiAssistantVerificationRun run, @NonNull String turnDescription, int turnMark,
                              @NonNull Runnable onEnded) {
        run.awaitEvents(turnDescription + " end (onTurnComplete/onError ended + onStateChange)", turnMark,
                AiAssistantVerificationRun.TURN_TIMEOUT_MILLIS, AiAssistantVerificationExpectations::hasTurnEnded, onEnded);
    }

    private static void reportPartialMessageCount(@NonNull AiAssistantVerificationRun run, int partialMessageCount) {
        run.log("deltas received: " + partialMessageCount + " partial callbacks");
        if (partialMessageCount == 0) {
            run.warn("no deltas on this workspace/route");
        }
    }

    @NonNull
    private static Map<String, Object> createProductPageContext() {
        Map<String, Object> pageContext = new HashMap<>();
        pageContext.put(PAGE_TYPE_KEY, PAGE_TYPE_PRODUCT);
        pageContext.put(ITEM_ID_KEY, VERIFICATION_ITEM_ID);
        return Collections.<String, Object>singletonMap(PAGE_CONTEXT_KEY, pageContext);
    }
}
