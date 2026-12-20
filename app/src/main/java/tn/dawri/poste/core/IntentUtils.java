package tn.dawri.poste.core;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

/**
 * Implicit intents for dialing, SMS, external map (geo:), and sharing tickets/branches.
 */
public final class IntentUtils {
    private IntentUtils() {}

    public static void dialPhone(Context context, String phone) {
        if (phone == null || phone.trim().isEmpty()) {
            return;
        }
        safeStart(context, new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone.trim())));
    }

    public static void sendSms(Context context, String phone, String message) {
        if (phone == null || phone.trim().isEmpty()) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + phone.trim()));
        intent.putExtra("sms_body", message != null ? message : "");
        safeStart(context, intent);
    }

    public static void openMap(Context context, double lat, double lng, String label) {
        String encodedLabel = Uri.encode(label != null ? label : "Post Office");
        Uri uri = Uri.parse("geo:" + lat + "," + lng + "?q=" + lat + "," + lng + "(" + encodedLabel + ")");
        safeStart(context, new Intent(Intent.ACTION_VIEW, uri));
    }

    public static void shareText(Context context, String subject, String body) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, subject);
        intent.putExtra(Intent.EXTRA_TEXT, body);
        safeStart(context, Intent.createChooser(intent, subject));
    }

    private static void safeStart(Context context, Intent intent) {
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException ignored) {
            Toast.makeText(context, "No compatible app installed on this device.", Toast.LENGTH_SHORT).show();
        }
    }
}
