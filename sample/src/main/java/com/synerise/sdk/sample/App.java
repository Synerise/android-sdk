package com.synerise.sdk.sample;

import android.content.Intent;

import androidx.multidex.MultiDexApplication;
import androidx.core.app.NotificationManagerCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import android.text.TextUtils;
import android.util.Log;

import com.facebook.drawee.backends.pipeline.Fresco;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;
import com.synerise.sdk.client.Client;
import com.synerise.sdk.content.Content;
import com.synerise.sdk.content.model.document.Document;
import com.synerise.sdk.core.Synerise;
import com.synerise.sdk.core.listeners.DataActionListener;
import com.synerise.sdk.core.listeners.OnLocationUpdateListener;
import com.synerise.sdk.core.listeners.OnRegisterForPushListener;
import com.synerise.sdk.core.listeners.SyneriseListener;
import com.synerise.sdk.core.net.IApiCall;
import com.synerise.sdk.core.net.IDataApiCall;
import com.synerise.sdk.core.types.SyneriseApiUrls;
import com.synerise.sdk.core.types.enums.HostApplicationType;
import com.synerise.sdk.core.types.enums.MessagingServiceType;
import com.synerise.sdk.core.types.enums.PushRegistrationOrigin;
import com.synerise.sdk.core.types.enums.TrackMode;
import com.synerise.sdk.error.ApiError;
import com.synerise.sdk.event.Tracker;
import com.synerise.sdk.event.TrackerParams;
import com.synerise.sdk.event.model.CustomEvent;
import com.synerise.sdk.injector.Injector;
import com.synerise.sdk.injector.callback.SyneriseSource;
import com.synerise.sdk.injector.callback.OnInjectorListener;
import com.synerise.sdk.injector.callback.OnNotificationListener;
import com.synerise.sdk.injector.callback.model.NotificationInfo;
import com.synerise.sdk.injector.inapp.InAppMessageData;
import com.synerise.sdk.injector.inapp.OnInAppListener;
import com.synerise.sdk.injector.ui.handler.InjectorActionHandler;
import com.synerise.sdk.sample.anrtest.AnrTestHarness;
import com.synerise.sdk.sample.dagger.AppComponent;
import com.synerise.sdk.sample.dagger.ConfigModule;
import com.synerise.sdk.sample.dagger.DaggerAppComponent;
import com.synerise.sdk.sample.dagger.MainModule;
import com.synerise.sdk.sample.persistence.AccountManager;
import com.synerise.sdk.sample.service.LocationService;
import com.synerise.sdk.sample.util.FirebaseIdChangeBroadcastReceiver;

import javax.inject.Inject;

import static com.synerise.sdk.sample.service.MyFirebaseMessagingService.CHANNEL_HIGH_PRIORITY_ID;
import static com.synerise.sdk.sample.service.MyFirebaseMessagingService.CHANNEL_HIGH_PRIORITY_NAME;
import static com.synerise.sdk.sample.service.MyFirebaseMessagingService.CHANNEL_ID;
import static com.synerise.sdk.sample.service.MyFirebaseMessagingService.CHANNEL_NAME;

import java.util.HashMap;

public class App extends MultiDexApplication
        implements
        OnRegisterForPushListener,
        OnLocationUpdateListener,
        SyneriseListener {

    private static final String TAG = App.class.getSimpleName();

    private AppComponent component;

    @Inject
    AccountManager accountManager;

    private AnrTestHarness anrTestHarness;

    @Override
    public void onCreate() {
        super.onCreate();

        FirebaseApp.initializeApp(getApplicationContext());

        component = DaggerAppComponent
                .builder()
                .mainModule(new MainModule(this))
                .configModule(new ConfigModule())
                .build();

        initSynerise();

        Fresco.initialize(this);
    }

    private void initSynerise() {
        component.inject(this);

        NotificationManagerCompat.from(getApplicationContext()).areNotificationsEnabled();
        anrTestHarness = new AnrTestHarness(this);
        String syneriseClientApiKey = anrTestHarness.resolveApiKey(accountManager.getClientProfileApiKey());
        String appId = getString(R.string.app_name);

        Synerise.settings.tracker.autoTracking.trackMode = TrackMode.FINE;
        Synerise.settings.tracker.setMinimumBatchSize(11);
        Synerise.settings.tracker.setMaximumBatchSize(99);
        Synerise.settings.tracker.setAutoFlushTimeout(4999);
        Synerise.settings.injector.automatic = true;
        Synerise.settings.sdk.shouldDestroySessionOnApiKeyChange = true;
        Synerise.settings.notifications.setEncryption(true);
        Synerise.settings.inAppMessaging.renderingTimeout = 5000;
        anrTestHarness.applyBeforeBuild();

        anrTestHarness.markBuildStarted();
        Synerise.Builder.with(this, syneriseClientApiKey, appId)
                .mesaggingServiceType(MessagingServiceType.GMS)
                .syneriseDebugMode(true)
                .crashHandlingEnabled(true)
                .pushRegistrationRequired(this)
                .locationUpdateRequired(this)
                .initializationListener(this)
                .notificationDefaultChannelId(CHANNEL_ID)
                .notificationDefaultChannelName(CHANNEL_NAME)
                .notificationHighPriorityChannelId(CHANNEL_HIGH_PRIORITY_ID)
                .notificationHighPriorityChannelName(CHANNEL_HIGH_PRIORITY_NAME)
                .baseUrl(SyneriseApiUrls.SYNERISE_AZ_API_URL)
                .hostApplicationType(HostApplicationType.NATIVE)
                .setRequestValidationSalt("your salt here")
                .initialDoNotTrack(anrTestHarness.doNotTrackOverride())
                .build();
        anrTestHarness.runAfterBuild();

        Synerise.settings.inAppMessaging.setContentBaseUrl("https://api.snrapi.com");
        InjectorActionHandler.setOnInjectorListener(new OnInjectorListener() {
            @Override
            public void onOpenUrl(SyneriseSource source, String url) {
                if (source == SyneriseSource.AI_ASSISTANT) {
                    OnInjectorListener.super.onOpenUrl(source, url);
                }
            }

            @Override
            public void onDeepLink(SyneriseSource source, String deepLink) {
                if (source == SyneriseSource.AI_ASSISTANT) {
                    OnInjectorListener.super.onDeepLink(source, deepLink);
                }
            }
        });
    }

    public AppComponent getComponent() {
        return component;
    }

    @Override
    public void onLocationUpdateRequired() {
        // Retrieving location is on application side.
        // AppearedInLocation event should be send.
        LocationService.startLocation(this);
    }

    @Override
    public void onRegisterForPushRequired() {
        // your logic here
        FirebaseMessaging.getInstance().getToken().addOnSuccessListener(token -> {
            if (!TextUtils.isEmpty(token)) {
                Log.d(TAG, "Retrieve token successful");
                IApiCall<?> call = Client.registerForPush(token, true);
                call.execute(() -> Log.d(TAG, "Register for push succeeded"),
                        apiError -> Log.w(TAG, "Register for push failed: " + apiError.getMessage()
                                + ", background retry scheduled: " + apiError.isBackgroundRetryScheduled()));

                Intent intent = FirebaseIdChangeBroadcastReceiver.createFirebaseIdChangedIntent();
                LocalBroadcastManager.getInstance(App.this).sendBroadcast(intent);
            } else {
                Log.w(TAG, "token should not be null...");
            }
        });
    }

    @Override
    public void onRegisterForPushRequired(PushRegistrationOrigin origin) {
        anrTestHarness.onRegisterForPushRequired(origin);
        OnRegisterForPushListener.super.onRegisterForPushRequired(origin);
        CustomEvent event = new CustomEvent("workManager.test", "label", new TrackerParams.Builder().add("keyTest", origin.toString()).build());
        Tracker.send(event);
    }

    @Override
    public void onInitializationCompleted() {
        // your action here
        Injector.setOnNotificationListener(new OnNotificationListener() {
            @Override
            public void onNotificationReceived(NotificationInfo notificationInfo) {
                Log.i(TAG, "on push received: " + notificationInfo.getCampaignHashId() + " title: " + notificationInfo.getCampaignTitle() + "payload: " + notificationInfo.getPayload());
            }

            @Override
            public void onNotificationClicked(NotificationInfo notificationInfo) {
                Log.i(TAG, "on push clicked: " + notificationInfo.getCampaignHashId() + " title: " + notificationInfo.getCampaignTitle() + "payload: " + notificationInfo.getPayload());

            }

            @Override
            public void onNotificationDismissed(NotificationInfo notificationInfo) {
                Log.i(TAG, "on push dismissed: " + notificationInfo.getCampaignHashId() + " title: " + notificationInfo.getCampaignTitle() + "payload: " + notificationInfo.getPayload());
            }

            @Override
            public void onActionButtonClicked(NotificationInfo notificationInfo, String actionButton) {
                Log.i(TAG, "on action button clicked: " + notificationInfo.getCampaignHashId() + " title: " + notificationInfo.getCampaignTitle() + " action button: " + actionButton + "payload: " + notificationInfo.getPayload());
            }
        });

        Injector.setOnInAppListener(new OnInAppListener() {
            @Override
            public boolean shouldShow(InAppMessageData inAppMessageData) {
                return true;
            }

            @Override
            public void onShown(InAppMessageData inAppMessageData) {

            }

            @Override
            public void onDismissed(InAppMessageData inAppMessageData) {
            }

            @Override
            public void onHandledOpenUrl(InAppMessageData inAppMessageData) {

            }

            @Override
            public void onHandledOpenDeepLink(InAppMessageData inAppMessageData) {

            }

            @Override
            public HashMap<String, Object> onContextFromAppRequired(InAppMessageData inAppMessageData) {
                return null;
            }

            @Override
            public void onCustomAction(String identifier, HashMap<String, Object> params, InAppMessageData inAppMessageData) {

            }
            // InApp context / customMethod demo callbacks live in InAppContextActivity
            // (Developer tools → InApps → InApp Context From App).
        });
    }

    @Override
    public void onInitializationFailed() {

    }
}