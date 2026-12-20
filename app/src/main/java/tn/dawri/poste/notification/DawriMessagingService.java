package tn.dawri.poste.notification;

import android.util.Log;

import androidx.annotation.NonNull;

import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.core.AppContainer;

public class DawriMessagingService extends FirebaseMessagingService {
    private static final String TAG = "DawriMessagingService";

    @Override
    public void onNewToken(@NonNull String token) {
        super.onNewToken(token);
        registerTokenIfSignedIn(this, token);
    }

    public static void registerTokenIfSignedIn(android.content.Context context, String token) {
        if (token == null || token.length() < 10) {
            return;
        }
        try {
            AppContainer container = ((DawriPosteApp) context.getApplicationContext()).getContainer();
            String uid = container.authSource().getCurrentUid();
            FirebaseFirestore fs = container.firestore();
            if (uid == null || fs == null) {
                return;
            }
            fs.collection("users").document(uid)
                    .update("fcmTokens", FieldValue.arrayUnion(token), "updatedAt", FieldValue.serverTimestamp())
                    .addOnFailureListener(e -> Log.w(TAG, "FCM token save deferred: " + e.getMessage()));
        } catch (Exception e) {
            Log.w(TAG, "Unable to register FCM token: " + e.getMessage());
        }
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage message) {
        super.onMessageReceived(message);
        String title = message.getNotification() != null && message.getNotification().getTitle() != null
                ? message.getNotification().getTitle()
                : message.getData().getOrDefault("title", "DAWRI POSTE");
        String body = message.getNotification() != null && message.getNotification().getBody() != null
                ? message.getNotification().getBody()
                : message.getData().getOrDefault("body", "");
        String type = message.getData().getOrDefault("type", "QUEUE");
        String channel = "SERVICE".equals(type)
                ? NotificationHelper.CHANNEL_SERVICE
                : NotificationHelper.CHANNEL_QUEUE;

        NotificationHelper.showNotification(this, channel, (int) (System.currentTimeMillis() & 0x7FFFFFFF), title, body);
    }
}
