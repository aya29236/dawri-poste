package tn.dawri.poste.ui.common;

import android.content.Context;
import android.content.res.ColorStateList;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import tn.dawri.poste.R;
import tn.dawri.poste.domain.model.ServiceStatus;

/**
 * Ensures every service status always displays Icon + Label + Color (never color alone).
 */
public final class StatusBadgeHelper {
    private StatusBadgeHelper() {}

    public static void bind(LinearLayout container, ImageView icon, TextView label, ServiceStatus status) {
        Context ctx = container.getContext();
        int iconRes;
        int labelRes;
        int fgColorRes;
        int bgColorRes;

        if (status == null) {
            status = ServiceStatus.UNCONFIRMED;
        }
        switch (status) {
            case AVAILABLE:
                iconRes = R.drawable.ic_status_available;
                labelRes = R.string.status_available;
                fgColorRes = R.color.status_available;
                bgColorRes = R.color.status_available_bg;
                break;
            case LIMITED:
                iconRes = R.drawable.ic_status_limited;
                labelRes = R.string.status_limited;
                fgColorRes = R.color.status_limited;
                bgColorRes = R.color.status_limited_bg;
                break;
            case UNAVAILABLE:
                iconRes = R.drawable.ic_status_unavailable;
                labelRes = R.string.status_unavailable;
                fgColorRes = R.color.status_unavailable;
                bgColorRes = R.color.status_unavailable_bg;
                break;
            default:
                iconRes = R.drawable.ic_status_unconfirmed;
                labelRes = R.string.status_unconfirmed;
                fgColorRes = R.color.status_unconfirmed;
                bgColorRes = R.color.status_unconfirmed_bg;
                break;
        }

        icon.setImageResource(iconRes);
        icon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(ctx, fgColorRes)));
        label.setText(labelRes);
        label.setTextColor(ContextCompat.getColor(ctx, fgColorRes));
        container.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(ctx, bgColorRes)));
    }
}
